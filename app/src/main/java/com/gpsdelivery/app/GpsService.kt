package com.gpsdelivery.app

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.location.GnssStatus
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.content.BroadcastReceiver
import android.content.IntentFilter
import java.util.Locale

// ===== Limites do alerta de GPS fraco (ajuste aqui) =====
/** Tempo máximo sem posição nova antes de alertar. */
const val ALERTA_SEM_POSICAO_MS = 8_000L
/** Tolerância para o PRIMEIRO sinal depois de ligar (pode demorar, principalmente em casa). */
const val ALERTA_PRIMEIRO_FIX_MS = 60_000L
/** Precisão (em metros) acima da qual avisamos "abaixo do normal" (só quando bem ruim). */
const val ALERTA_PRECISAO_M = 50f
/** Por quanto tempo seguido a precisão precisa ficar ruim para alertar. */
const val ALERTA_PRECISAO_MS = 15_000L
/** Mínimo de satélites em uso; abaixo disso o sinal é considerado ruim. */
const val ALERTA_MIN_SATELITES = 4
/** Por quanto tempo seguido os satélites precisam ficar abaixo do mínimo para alertar. */
const val ALERTA_SATELITES_MS = 10_000L
/** Intervalo mínimo entre dois alertas. */
const val ALERTA_INTERVALO_MIN_MS = 60_000L
/** De quanto em quanto tempo o serviço confere o sinal. */
const val VERIFICACAO_MS = 1_000L
/** De quanto em quanto tempo a lista da tela recebe uma linha (posição mais recente). */
const val LEITURA_MS = 250L

// ===== Status da notificação fixa (ajuste aqui) =====
/** De quanto em quanto tempo a notificação fixa é atualizada. */
const val STATUS_MS = 3_000L
/** Precisão máxima (m) e satélites mínimos para "GPS ótimo". */
const val STATUS_OTIMO_M = 5f
const val STATUS_OTIMO_SAT = 8
/** Precisão máxima (m) para "GPS bom". */
const val STATUS_BOM_M = 15f
/** Precisão máxima (m) para "GPS regular". Acima disso é "GPS fraco". */
const val STATUS_REGULAR_M = 30f

/** Nível do sinal, do melhor ao pior. */
enum class Qualidade(val texto: String) {
    OTIMO("GPS ótimo"), BOM("GPS bom"), REGULAR("GPS regular"), FRACO("GPS fraco")
}

/** Classifica o sinal pela precisão (m) e satélites em uso. */
fun qualidadeGps(acc: Float, used: Int): Qualidade = when {
    acc <= STATUS_OTIMO_M && used >= STATUS_OTIMO_SAT -> Qualidade.OTIMO
    acc <= STATUS_BOM_M -> Qualidade.BOM
    acc <= STATUS_REGULAR_M -> Qualidade.REGULAR
    else -> Qualidade.FRACO
}

/** Um satélite visto agora (para o mapa do céu). */
class Satelite(
    val azimute: Float,
    val elevacao: Float,
    val sinal: Float,
    val emUso: Boolean,
    val sistema: Int,
    val l5: Boolean
)

/** Uma leitura do GPS, guardada só na memória para a lista da tela. */
class Leitura(
    val timeMs: Long,
    val fix: Boolean,
    val lat: Double,
    val lon: Double,
    val accuracy: Float,
    val used: Int,
    val total: Int
)

object GpsState {
    /** Leituras dos últimos 2 minutos, só na memória e apagadas ao desligar. */
    const val MAX_LEITURAS = (120_000L / LEITURA_MS).toInt()
    val leituras = ArrayDeque<Leitura>()

    @Volatile var running = false
    @Volatile var lat = 0.0
    @Volatile var lon = 0.0
    @Volatile var accuracy = -1f
    @Volatile var used = 0
    @Volatile var total = 0
    @Volatile var lastFixMs = 0L
    /** Satélites vistos agora (só na memória). */
    @Volatile var satelites: List<Satelite> = emptyList()
    /** Algum satélite visto na frequência L5/E5a (GPS de duas frequências). */
    @Volatile var l5 = false

    fun reset() {
        running = false
        lat = 0.0
        lon = 0.0
        accuracy = -1f
        used = 0
        total = 0
        lastFixMs = 0L
        satelites = emptyList()
        l5 = false
        leituras.clear()
        turnoMs = 0L
        turnoBomMs = 0L
        turnoAlertas = 0
    }

    // ===== Resumo do turno (só na memória, apagado ao desligar) =====
    /** Tempo ligado neste turno. */
    @Volatile var turnoMs = 0L
    /** Tempo com posição nova e precisão até STATUS_REGULAR_M. */
    @Volatile var turnoBomMs = 0L
    /** Alertas de GPS fraco mostrados neste turno. */
    @Volatile var turnoAlertas = 0

    /**
     * Resumo do turno desligado pela notificação, para mostrar quando o app abrir.
     * Só na memória (tempo ligado, tempo bom, alertas); não é apagado pelo reset().
     */
    @Volatile var resumoPendente: Triple<Long, Long, Int>? = null

    /** Há quanto tempo (ms) chegou a última posição; -1 se nenhuma. */
    fun idadeFixMs(): Long =
        if (lastFixMs == 0L) -1L else System.currentTimeMillis() - lastFixMs

    /** Guarda a leitura atual; chamado pelo serviço, também em segundo plano. */
    fun registrar(fresh: Boolean) {
        leituras.addLast(
            Leitura(System.currentTimeMillis(), fresh, lat, lon, accuracy, used, total)
        )
        while (leituras.size > MAX_LEITURAS) leituras.removeFirst()
    }
}

class GpsService : Service(), LocationListener {

    private lateinit var lm: LocationManager
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())

    // Estado do alerta (tempos em SystemClock.elapsedRealtime)
    private var startedAt = 0L
    private var lastFixAt = 0L
    private var badAccuracySince = 0L
    private var lowSatsSince = 0L
    private var lastCheckAt = 0L
    private var lastWakeRenew = 0L
    private var alertShowing = false
    private var lastAlertAt = 0L
    private var lastStatusAt = 0L

    /** Avisa quando a economia de bateria é ligada ou desligada. */
    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            checkPowerSave()
        }
    }
    private var powerReceiverOn = false

    /** Anota a posição mais recente para a lista da tela, também em segundo plano. */
    private val recorder = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()
            GpsState.registrar(lastFixAt > 0 && now - lastFixAt <= ALERTA_SEM_POSICAO_MS)
            handler.postDelayed(this, LEITURA_MS)
        }
    }

    private val checker = object : Runnable {
        override fun run() {
            checkSignal()
            val now = SystemClock.elapsedRealtime()
            if (now - lastStatusAt >= STATUS_MS) {
                lastStatusAt = now
                updateStatus()
            }
            handler.postDelayed(this, VERIFICACAO_MS)
        }
    }

    private val gnss = object : GnssStatus.Callback() {
        override fun onSatelliteStatusChanged(status: GnssStatus) {
            var used = 0
            var l5 = false
            val lista = ArrayList<Satelite>(status.satelliteCount)
            for (i in 0 until status.satelliteCount) {
                if (status.usedInFix(i)) used++
                // L5 / E5a: cerca de 1176 MHz (segunda frequência, mais precisa na cidade)
                val sat5 = status.hasCarrierFrequencyHz(i) &&
                    status.getCarrierFrequencyHz(i) in 1_164e6f..1_189e6f
                if (sat5) l5 = true
                lista.add(
                    Satelite(
                        status.getAzimuthDegrees(i), status.getElevationDegrees(i),
                        status.getCn0DbHz(i), status.usedInFix(i),
                        status.getConstellationType(i), sat5
                    )
                )
            }
            GpsState.used = used
            GpsState.total = status.satelliteCount
            GpsState.satelites = lista
            GpsState.l5 = l5
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        lm = getSystemService(Context.LOCATION_SERVICE) as LocationManager
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DESLIGAR) {
            // Botão "Desligar" da notificação: desliga como o OFF do app
            if (GpsState.running) {
                GpsState.resumoPendente =
                    Triple(GpsState.turnoMs, GpsState.turnoBomMs, GpsState.turnoAlertas)
            }
            marcarLigado(this, false)
            AppsEscolhidos.limpar()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        try {
            startAsForeground()
            if (!GpsState.running) startUpdates()
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun startAsForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "GPS Delivery", NotificationManager.IMPORTANCE_LOW)
        )
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ALERT, "Alerta de GPS fraco", NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Avisa quando o GPS fica sem posição, impreciso, com poucos " +
                    "satélites ou com a economia de bateria ligada"
            }
        )
        val notification = buildStatus("Aguardando sinal...")
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(ID_STATUS, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION)
        } else {
            startForeground(ID_STATUS, notification)
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private fun startUpdates() {
        GpsState.reset()
        // 0 ms = o mais rápido que o GPS do celular conseguir (normalmente 1 por segundo)
        lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 0L, 0f, this)
        lm.registerGnssStatusCallback(gnss, Handler(Looper.getMainLooper()))
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gpsdelivery:wl").apply {
            // Sem contagem: cada renovação só estica o prazo (turnos de mais de 12 h)
            setReferenceCounted(false)
            acquire(WAKELOCK_MS)
        }
        lastWakeRenew = SystemClock.elapsedRealtime()
        GpsState.running = true
        marcarLigado(this, true)
        startedAt = SystemClock.elapsedRealtime()
        lastFixAt = 0L
        badAccuracySince = 0L
        lowSatsSince = 0L
        lastCheckAt = 0L
        alertShowing = false
        handler.removeCallbacks(checker)
        handler.postDelayed(checker, VERIFICACAO_MS)
        handler.removeCallbacks(recorder)
        handler.post(recorder)
        if (!powerReceiverOn) {
            registerReceiver(
                powerReceiver, IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
            )
            powerReceiverOn = true
        }
        checkPowerSave()
    }

    private fun checkPowerSave() {
        val nm = getSystemService(NotificationManager::class.java)
        val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (!pm.isPowerSaveMode) {
            nm.cancel(ID_BATTERY)
            return
        }
        val pi = PendingIntent.getActivity(
            this, 1, Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS),
            PendingIntent.FLAG_IMMUTABLE
        )
        val text = "A economia de bateria pode atrasar ou piorar a localização " +
            "nos apps de entrega e navegação. Toque para desativar."
        val n = Notification.Builder(this, CHANNEL_ALERT)
            .setContentTitle("Economia de bateria ligada")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try {
            nm.notify(ID_BATTERY, n)
        } catch (e: Exception) {
        }
    }

    private fun buildStatus(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return Notification.Builder(this, CHANNEL)
            .setContentTitle("GPS Delivery ativo")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentIntent(pi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .apply {
                // Atalhos: os 2 apps escolhidos e "Desligar"
                var req = 10
                for (pacote in listOfNotNull(AppsEscolhidos.corrida, AppsEscolhidos.navegacao)) {
                    val abrir = packageManager.getLaunchIntentForPackage(pacote) ?: continue
                    val nome = try {
                        packageManager.getApplicationLabel(
                            packageManager.getApplicationInfo(pacote, 0)
                        ).toString()
                    } catch (e: Exception) {
                        continue
                    }
                    val piApp = PendingIntent.getActivity(
                        this@GpsService, req++, abrir, PendingIntent.FLAG_IMMUTABLE
                    )
                    addAction(
                        Notification.Action.Builder(
                            Icon.createWithResource(this@GpsService, android.R.drawable.ic_menu_send),
                            nome, piApp
                        ).build()
                    )
                }
                val piStop = PendingIntent.getService(
                    this@GpsService, 20,
                    Intent(this@GpsService, GpsService::class.java).setAction(ACTION_DESLIGAR),
                    PendingIntent.FLAG_IMMUTABLE
                )
                addAction(
                    Notification.Action.Builder(
                        Icon.createWithResource(
                            this@GpsService, android.R.drawable.ic_menu_close_clear_cancel
                        ),
                        "Desligar", piStop
                    ).build()
                )
                // Mostra a notificação fixa na hora (o Android atrasa até 10 s)
                if (Build.VERSION.SDK_INT >= 31) {
                    setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
                }
            }
            .build()
    }

    private fun statusText(): String {
        val sats = "${GpsState.used} sat"
        val sinceFix = SystemClock.elapsedRealtime() - lastFixAt
        if (lastFixAt == 0L || sinceFix > ALERTA_SEM_POSICAO_MS) {
            return "Aguardando sinal · $sats"
        }
        val acc = GpsState.accuracy
        val label = qualidadeGps(acc, GpsState.used).texto
        return String.format(Locale.US, "%s · %s · ±%.0f m", label, sats, acc)
    }

    private fun updateStatus() {
        try {
            getSystemService(NotificationManager::class.java)
                .notify(ID_STATUS, buildStatus(statusText()))
        } catch (e: Exception) {
        }
    }

    private fun checkSignal() {
        val now = SystemClock.elapsedRealtime()

        // Mantém o celular acordado enquanto estiver ligado, mesmo após 12 h
        if (now - lastWakeRenew > WAKELOCK_RENOVA_MS) {
            wakeLock?.acquire(WAKELOCK_MS)
            lastWakeRenew = now
        }

        // Resumo do turno: tempo ligado e tempo com GPS bom
        GpsState.turnoMs = now - startedAt
        val dt = if (lastCheckAt == 0L) 0L else (now - lastCheckAt).coerceAtMost(5_000L)
        lastCheckAt = now
        if (lastFixAt > 0 && now - lastFixAt <= ALERTA_SEM_POSICAO_MS &&
            GpsState.accuracy <= STATUS_REGULAR_M
        ) {
            GpsState.turnoBomMs += dt
        }

        // Precisão ruim por tempo seguido
        val acc = GpsState.accuracy
        if (lastFixAt > 0 && acc > ALERTA_PRECISAO_M) {
            if (badAccuracySince == 0L) badAccuracySince = now
        } else {
            badAccuracySince = 0L
        }

        // Poucos satélites em uso por tempo seguido
        if (GpsState.used < ALERTA_MIN_SATELITES) {
            if (lowSatsSince == 0L) lowSatsSince = now
        } else {
            lowSatsSince = 0L
        }

        val sinceFix = now - (if (lastFixAt > 0) lastFixAt else startedAt)
        // Antes do primeiro sinal, espera mais e não julga precisão nem satélites
        val esperandoPrimeiro = lastFixAt == 0L
        val reason: Pair<String, String>? = when {
            esperandoPrimeiro && sinceFix <= ALERTA_PRIMEIRO_FIX_MS -> null
            esperandoPrimeiro ->
                "GPS sem sinal" to "Nenhuma posição há ${sinceFix / 1000} s desde que ligou. " +
                    "Se possível, vá para um local aberto."
            sinceFix > ALERTA_SEM_POSICAO_MS ->
                "GPS sem posição nova" to "Sem posição nova há ${sinceFix / 1000} s. " +
                    "Se possível, fique em local aberto."
            badAccuracySince > 0 && now - badAccuracySince > ALERTA_PRECISAO_MS ->
                "Precisão abaixo do normal" to String.format(
                    Locale.US,
                    "Precisão de ±%.0f m. A localização nos apps pode ficar imprecisa.", acc
                )
            lowSatsSince > 0 && now - lowSatsSince > ALERTA_SATELITES_MS ->
                "Poucos satélites" to "Só ${GpsState.used} satélites em uso. " +
                    "Se possível, fique em local aberto."
            else -> null
        }

        if (reason == null) {
            if (alertShowing) {
                getSystemService(NotificationManager::class.java).cancel(ID_ALERT)
                alertShowing = false
            }
        } else if (!alertShowing &&
            (lastAlertAt == 0L || now - lastAlertAt >= ALERTA_INTERVALO_MIN_MS)
        ) {
            showAlert(reason.first, reason.second)
            alertShowing = true
            lastAlertAt = now
            GpsState.turnoAlertas++
        }
    }

    private fun showAlert(title: String, text: String) {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = Notification.Builder(this, CHANNEL_ALERT)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentIntent(pi)
            .setCategory(Notification.CATEGORY_ALARM)
            .setAutoCancel(true)
            .build()
        try {
            getSystemService(NotificationManager::class.java).notify(ID_ALERT, n)
        } catch (e: Exception) {
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(checker)
        handler.removeCallbacks(recorder)
        try {
            if (powerReceiverOn) unregisterReceiver(powerReceiver)
            powerReceiverOn = false
            getSystemService(NotificationManager::class.java).cancel(ID_BATTERY)
            getSystemService(NotificationManager::class.java).cancel(ID_LOCAL)
        } catch (e: Exception) {
        }
        try {
            getSystemService(NotificationManager::class.java).cancel(ID_ALERT)
            lm.removeUpdates(this)
            lm.unregisterGnssStatusCallback(gnss)
            wakeLock?.let { if (it.isHeld) it.release() }
        } catch (e: Exception) {
        }
        GpsState.reset()
        super.onDestroy()
    }

    override fun onLocationChanged(location: Location) {
        GpsState.lat = location.latitude
        GpsState.lon = location.longitude
        GpsState.accuracy = location.accuracy
        GpsState.lastFixMs = System.currentTimeMillis()
        lastFixAt = SystemClock.elapsedRealtime()
    }

    @Deprecated("Necessário em Androids antigos")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    override fun onProviderEnabled(provider: String) {
        getSystemService(NotificationManager::class.java).cancel(ID_LOCAL)
    }

    override fun onProviderDisabled(provider: String) {
        val pi = PendingIntent.getActivity(
            this, 2, Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS),
            PendingIntent.FLAG_IMMUTABLE
        )
        val text = "Ligue a localização para o GPS voltar a funcionar. Toque para ligar."
        val n = Notification.Builder(this, CHANNEL_ALERT)
            .setContentTitle("Localização do celular desligada")
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setSmallIcon(android.R.drawable.stat_notify_error)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try {
            getSystemService(NotificationManager::class.java).notify(ID_LOCAL, n)
        } catch (e: Exception) {
        }
    }

    companion object {
        const val ACTION_DESLIGAR = "com.gpsdelivery.app.DESLIGAR"
        /** Prazo do WakeLock e de quanto em quanto tempo ele é renovado. */
        private const val WAKELOCK_MS = 12 * 60 * 60 * 1000L
        private const val WAKELOCK_RENOVA_MS = 30 * 60 * 1000L
        private const val PREFS = "gpsdelivery"
        private const val KEY_LIGADO = "gps_ligado"

        /**
         * Guarda se o GPS foi ligado (true) e só volta a false quando o usuário desliga.
         * Se o celular fechar o app, continua true e a tela avisa na próxima abertura.
         */
        fun marcarLigado(ctx: Context, ligado: Boolean) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_LIGADO, ligado).apply()
        }

        fun estavaLigado(ctx: Context): Boolean =
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_LIGADO, false)

        private const val CHANNEL = "gps_delivery"
        private const val CHANNEL_ALERT = "gps_alerta"
        private const val ID_STATUS = 1
        private const val ID_ALERT = 2
        private const val ID_BATTERY = 3
        private const val ID_LOCAL = 4
    }
}
