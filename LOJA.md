# Textos e respostas para a Play Store

> Não cite marcas de outras empresas (iFood, Uber, 99, Keeta, Google Maps, Waze) na ficha da loja.
> Não prometa "GPS melhor", "sinal mais forte" ou "mais corridas".

## Ficha da loja

**Nome do app** (até 30 caracteres)
GPS Delivery

**Descrição curta** (até 80 caracteres)
Mantém o GPS ativo durante o turno e avisa quando o sinal fica fraco.

**Descrição completa**
O GPS Delivery foi feito para quem trabalha com entregas de moto ou bicicleta e precisa do GPS do celular sempre pronto.

Com um toque em ON, o app mantém o GPS do aparelho ativo e atualizado, inclusive com a tela bloqueada ou com outro app aberto. Assim, os aplicativos que você usa no turno encontram uma localização recente quando precisam.

O que você vê na tela, com dados reais do seu celular:
• Coordenadas ao vivo, com hora e precisão
• Satélites visíveis e em uso
• Qualidade do sinal: ótimo, bom, regular ou fraco
• Céu do GPS: mapa com cada satélite captado (GPS, GLONASS, Galileo e BeiDou) e se o celular recebe GPS de duas frequências (L5)
• Tempo ligado no turno

Feito para o dia a dia na rua:
• Desligue pela própria notificação, sem abrir o app
• Modo noturno automático, das 18h às 6h, para não ofuscar à noite
• Termômetro do celular, do verde ao vermelho, com aviso quando ele esquentar no sol
• Vibração ao ligar e desligar

Avisos que ajudam no dia a dia:
• Notificação quando o GPS fica sem posição, com precisão muito baixa ou com poucos satélites
• Aviso quando a economia de bateria, a localização desligada ou as notificações desativadas podem atrapalhar
• Aviso quando o próprio celular fecha o app no meio do turno, com atalho para corrigir a bateria
• Resumo do turno ao desligar: tempo ligado e quanto tempo o sinal ficou bom

Privacidade de verdade:
• Sem internet, sem login, sem anúncios
• Sua localização fica só na memória do celular e é apagada ao desligar
• Nada é enviado a servidores

Importante: o GPS Delivery não aumenta a potência do sinal de GPS e não garante mais corridas ou ganhos. Ele mantém o GPS ativo e mostra o que o seu celular está recebendo.

**Categoria:** Mapas e navegação
**Preço:** app pago, com pagamento único (definir o valor no Play Console; exige o perfil de pagamentos da conta)

**Contato do desenvolvedor (ficha da loja)**
- Nome do desenvolvedor: blvckbloc
- E-mail: blvckbloc@outlook.com
- Telefone/WhatsApp: +55 19 99517-1628
- Site: https://www.instagram.com/blvckbloc
- Política de privacidade: https://github.com/Mizaelyanse/GPSDelivery/blob/main/PRIVACIDADE.md
**Classificação indicativa:** Livre (responder o questionário sem conteúdo sensível)

## Segurança dos dados (Data safety)
- O app coleta ou compartilha algum dos tipos de dados exigidos? **Não.**
  - Motivo: a localização é processada só no aparelho e nunca sai dele (a Play Store só considera "coletado" o dado enviado para fora do aparelho).
- Os dados são criptografados em trânsito? **Não se aplica** (nada é transmitido).
- O usuário pode pedir a exclusão dos dados? **Não se aplica** (nada é guardado fora do aparelho; desligar o app apaga tudo).

## Declaração de serviço em primeiro plano (localização)
- Tipo: **Localização** (`location`).
- Descrição para o Google:
  "O usuário liga o app pelo botão ON. Um serviço em primeiro plano, com notificação fixa visível, mantém o GPS ativo e recebe atualizações de localização enquanto o usuário trabalha com outros apps abertos ou com a tela bloqueada. O serviço para quando o usuário toca em OFF. A localização é usada apenas para mostrar o status do GPS ao usuário e avisá-lo quando o sinal fica fraco."
- Vídeo: gravar a tela do celular tocando em ON, indo para outro app, mostrando a notificação fixa e voltando para tocar em OFF (30 a 60 s, enviar como link não listado do YouTube).

## Permissões que o app pede
- Localização precisa (durante o uso) — sem "o tempo todo".
- Notificações — status do GPS e alertas.
- Serviço em primeiro plano de localização e manter o celular acordado (WakeLock).

## Antes de enviar
> A cada versão nova enviada, atualize o texto `NOVIDADES` no fim do `MainActivity.kt` (ele aparece uma vez para quem atualizar).

1. ~~Contato e dados da empresa nos termos e na política~~ (feito).
2. ~~Política de privacidade em link público~~ (feito: link acima).
3. ~~Imagens da loja~~ (feito, pasta `loja/`):
   - Ícone 512×512: `app/src/main/res/drawable-nodpi/icone_play_store_512_laranja.png`
   - Destaque 1024×500: `loja/destaque_1024x500.png`
   - Prints do celular: `loja/print_1.png`, `print_2.png`, `print_3.png` — tela atual (mapa, dicas e resumo), feitos no celular virtual (mostra "sdk_gphone64" e 0 satélites). O ideal é refazer com prints do seu celular: tela ligada, Dicas e resumo do turno; eu remonto com `scripts/imagens_loja.py`.
4. ~~Criar os 4 secrets da chave no GitHub~~ (feito). Rodar "Versão da loja (AAB)" de novo logo antes de enviar, para o AAB ter a versão mais nova do app.
5. Pedir o número **D-U-N-S** da empresa (gratuito, Dun & Bradstreet; leva alguns dias).
6. Criar a conta de **empresa** no Play Console (US$ 25) com a Blvck Bloc Inova Simples (CNPJ 70.653.829/0001-79) e o perfil de pagamentos (necessário para app pago). Conta de empresa não precisa do teste fechado de 12 pessoas por 14 dias.
7. Gravar o vídeo da declaração de localização (ver acima).
8. Preencher a ficha da loja com estes textos, definir o preço, enviar o AAB e mandar para análise.
