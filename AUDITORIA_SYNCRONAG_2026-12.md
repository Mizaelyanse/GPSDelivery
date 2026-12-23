# Auditoria SYNCRONAG — dezembro/2026

Escopo:
- **Segurança:** banco (regras de acesso), função do servidor, app Android, painel web e página do cliente.
- **Bugs de lógica:** sincronização, datas e fluxos.
- **Estrutura do código:** inclui o Android Lint, o verificador oficial do Google.
- **Visual:** 21 telas do app, nos modos claro e escuro e em tela pequena.

Gravidade: **Alta** = corrigir antes de clientes reais · **Média** = corrigir logo · **Baixa** = melhoria.

---

## O que está sólido (verificado)
- Um visitante sem login **não lê nenhuma das 14 tabelas**. Testado no servidor real.
- As fotos ficam num armazenamento **privado**, separado por empresa.
- A página de acompanhamento do cliente não vaza telefone, CPF, valores nem observações. O link falso mostra "não disponível". Todo dado exibido nela passa por tratamento contra injeção.
- No celular:
  - dados e fotos ficam criptografados (AES-256-GCM, com a chave no cofre do Android);
  - o login (sessão) também fica criptografado;
  - o backup do Android está desligado;
  - o print é bloqueado nas telas com dados de clientes.
- Ao sair da conta, a cópia local é apagada. Conta travada, bloqueada ou empresa suspensa perde o acesso aos dados na hora, mesmo com a sessão aberta.
- Todas as chamadas de internet do app rodam fora da tela principal, sem risco de travar a interface.
- O ADM não altera a empresa, o próprio perfil nem as permissões; quem garante isso é o banco.

---

## 1. Segurança

### Já conhecidos (resolver com o D-U-N-S e o Supabase Pro)
- **APK de teste distribuído:** é depurável e assinado com a chave de teste.
- **Chave de teste no repositório:** e o repositório é público.
- **Cadastro público do Supabase aberto:** permite criar contas sem empresa, spam na caixa de avisos da SYNCRONAG (item S4) e "reservar" e-mails de logins futuros.
- **Plano grátis:** sem backup automático, e o projeto pausa depois de 7 dias sem uso.
- **Sem verificação em 2 etapas e sem relatório de travamentos.**
- **Acesso de gerenciamento perdido:** o token salvo neste ambiente agora é de outro projeto ("Finanças digital"). Para aplicar mudanças no banco do SYNCRONAG daqui, é preciso salvar um token novo; a alternativa é colar o SQL no painel do Supabase.

### Alta
**S1 · Injeção de código no painel web (XSS) — confirmado em teste simulado**
- **O problema:** o número da OS e o identificador do cliente entram no HTML do painel sem tratamento.
- **Quem explora:** qualquer pessoa da empresa com login, por exemplo um técnico. Ela grava, pela API, uma OS ou um cliente com código escondido.
- **O efeito:** quando o ADM abre Andamento, Registros ou Clientes no computador, o código roda no navegador dele. Pode pegar a sessão do ADM e agir como administrador.
- **Correção:**
  - tratar todos os campos no painel;
  - forçar que o número seja numérico;
  - adicionar uma política de segurança de conteúdo (CSP);
  - no banco, um gatilho que mantém o número dentro da OS igual ao da coluna.

**S2 · O limite de tentativas de senha pode ser contornado**
- **O problema:** o login vira um e-mail previsível (`usuario@empresa.syncronag.app`). Com a chave pública, dá para tentar senhas direto na API de login do Supabase, sem passar pela função que conta os erros e trava a conta.
- **Agravante:** a senha mínima é de 6 caracteres. A força bruta só esbarra no limite por endereço de IP do Supabase.
- **Correção:**
  - e-mails internos aleatórios (ex.: `código@u.syncronag.app`), que ninguém consegue adivinhar;
  - senha mínima de 8;
  - no plano Pro, CAPTCHA ou ganchos de login.

### Média
**S3 · A "assinatura" permite travar um colega**
- **O problema:** a conferência de senha para assinar a OS aceita qualquer usuário da mesma empresa como alvo. Um técnico consegue errar a senha do ADM 6 vezes e travá-lo; o destrave depende do suporte.
- **Efeito colateral:** essas mesmas 6 tentativas servem para adivinhar a senha de um colega.
- **Correção:** contar as tentativas de quem está tentando, não de quem é o alvo.

**S4 · Aviso falso "da SYNCRONAG"**
- **Dentro da empresa:** qualquer usuário consegue criar aviso na categoria "Mensagens da SYNCRONAG" para o ADM. Isso abre espaço para golpe, como pedir a senha fingindo ser o suporte.
- **De fora da empresa:** qualquer conta logada, inclusive as criadas pelo cadastro público, consegue jogar avisos na caixa da SYNCRONAG.
- **Correção:** a regra do banco aceita essa categoria só do suporte.

**S5 · Regras de negócio garantidas só no app**
- **O problema:** pela API, um técnico consegue:
  - marcar uma OS como entregue;
  - pular a autorização do ADM para voltar etapa;
  - alterar o histórico ou a cobrança;
  - mudar a quantidade do estoque;
  - criar movimentações falsas.
- **O que já protege:** a auditoria registra quem fez.
- **Correção:** gatilhos no banco: o histórico só cresce; número e empresa não mudam; voltar etapa, cobrança e preço só pelo ADM.

**S6 · O painel web não tem CSP e guarda a sessão no navegador**
- **O problema:** sem a política de segurança de conteúdo, qualquer brecha de injeção vira roubo de sessão. Isso amplia o S1.
- **Correção:** mover o JavaScript para um arquivo separado e ativar a CSP.

### Baixa
| Item | Problema |
|---|---|
| **S7** | Mensagens de login diferentes revelam se a empresa existe ("Empresa não encontrada") e se o usuário existe ("Senha incorreta" contra "Usuário ou senha incorretos"). |
| **S8** | As funções `proxima_os` e `tem_permissao` podem ser chamadas por visitantes. Hoje não causam dano, mas o ideal é revogar. |
| **S9** | O PDF compartilhado fica no cache do celular sem criptografia (nome e telefone do cliente). O ideal é apagar depois do envio. |
| **S10** | As notificações mostram cliente e equipamento na tela bloqueada. |
| **S11** | A função do servidor devolve a mensagem de erro interna ("Erro no servidor: …"). |
| **S12** | O painel monta filtros da API com texto sem codificar. Hoje não tem impacto, mas a boa prática é codificar. |

---

## 2. Bugs

### Alta
**B1 · Sair da conta sem internet apaga alterações**
- **O problema:** se ainda há alterações na fila de envio (feitas offline), "Sair da conta" apaga tudo do celular, inclusive o que não subiu. Não aparece nenhum aviso.
- **Correção:** com pendências, impedir a saída e mostrar "N alterações ainda não enviadas".

**B2 · Um celular sobrescreve o que o outro fez**
- **O problema:** cada alteração reenvia a OS inteira. Exemplo:
  1. o técnico mexe numa OS com o celular sem internet;
  2. enquanto isso, o ADM registra um pagamento ou a finalização dessa OS;
  3. quando o técnico volta a ter internet, a versão dele apaga a do ADM, sem aviso.
- **Correção:** controle de versão: antes de gravar, comparar com a do servidor e juntar o histórico.

### Média
**B3 · Alteração recusada continua aparecendo no celular**
- **O problema:** se o servidor recusa uma alteração, ela sai da fila mas continua no celular, que mostra algo que não existe na nuvem por até 6 horas.
- **Agravante:** um erro de "sessão encerrada" também descarta a fila.

**B4 · A sincronização rápida pode pular alterações**
- **O problema:** alterações gravadas no mesmo instante da leitura anterior podem ficar de fora. Só aparecem na sincronização completa, que acontece a cada 6 horas.
- **Correção:** voltar o marcador alguns segundos a cada leitura.

**B5 · Painel: data errada depois das 21h**
- **O problema:** o painel grava a data de entrada em horário UTC. Depois das 21h (horário de Brasília), a OS aparece com a data do dia seguinte. O app usa a data local corretamente.

**B6 · Configurações mostram "Servidor: Modo de teste (só neste celular)"**
- **O problema:** o texto está fixo no código e aparece para todos os usuários do app real. A informação é falsa.

**B7 · "Trocar logo (modo de teste)" para o ADM**
- **O problema:** a logo fica só naquele celular, não sincroniza e não vai para os outros aparelhos. Mesmo assim, o texto diz que foi "cadastrada pelo suporte".

**B8 · Registrar OS exige internet**
- **O problema:** o número da OS vem do servidor. Numa oficina rural sem sinal, não dá para registrar. É preciso decidir entre número provisório e exigir sinal.

**B9 · Limite de login do Supabase pode bloquear clientes**
- **O problema:** todos os logins passam pela função do servidor, que usa um único endereço. O limite de logins por endereço do Supabase pode bloquear entradas quando houver muitos usuários.
- **O que fazer:** conferir em Auth → Rate Limits.

### Baixa
- **B10 · Notificação (Lint):** a função que mostra a notificação não confere a permissão por conta própria. Hoje quem chama confere, mas é frágil.

---

## 3. Estrutura do código
- **E1 · Desempenho com muitas OS.** O celular guarda todas as OS num único texto criptografado, no armazenamento simples do Android (SharedPreferences), mais uma cópia bruta das linhas do servidor. A tela inicial decodifica todas as OS duas vezes a cada atualização. Com milhares de OS, o app fica lento, gasta muita memória e pode travar. Recomendo migrar para um banco local (SQLite/Room criptografado) antes de clientes grandes.
- **E2 · Bibliotecas desatualizadas há cerca de 2 anos:**
  - Compose BOM: 2024.12 → 2026.12;
  - activity-compose: 1.9 → 1.13;
  - Gradle: 8.11 → 8.14.
- **E3 · Regras repetidas em três lugares:** app (Kotlin), painel (JavaScript) e banco. Exemplos: alertas, validações e cadastro automático de clientes. Há risco de uma versão divergir das outras. As regras críticas deveriam morar no banco.
- **E4 · Painel num único HTML:** são cerca de 1.300 linhas com o JavaScript embutido, o que dificulta manutenção e impede a CSP (S6).
- **E5 · Código do "modo de teste" dentro do app de produção:** dados de exemplo, senha e hash locais. Hoje está inativo, mas convém isolar.
- **Lint:** fora o B10, só avisos de estilo e versões.

---

## 4. Visual: o que ainda tem "cara de genérico"

**V1 · Tons lilás do padrão do Material.** Aparecem em:
- chips selecionados e abas;
- cartões do Financeiro e do Plugins;
- quadro da declaração de entrega;
- abas do Suporte.

É o principal sinal de "app feito no automático". Correção: completar a paleta do tema com o azul e os cinzas da marca.

**V2 · Plurais robóticos em cerca de 20 textos.** Exemplos: "1 técnico(s)", "5 novo(s)", "há 3 dia(s) útil(eis)", "1 registro(s)", "vez(es)". O certo é escrever no singular ou no plural conforme o número.

**V3 · Textos explicativos longos no topo das telas.** Aparecem em:
- Técnicos e unidades;
- Plugins;
- Regras;
- Auditoria;
- Notificações;
- Estoque vazio;
- o campo "Unidade (a sua; troque se o equipamento estiver em outra):".

Correção: uma linha, ou nenhuma.

**V4 · Símbolos de texto no lugar de ícones.** Exemplos: o "✓" gigante na tela de sucesso, "Técnico cadastrado ✓", o "⚠" nos títulos de avisos e o "●" no painel.

**V5 · Ícones com sentido errado:**
- Estoque usa um carrinho de compras;
- Plugins usa uma estrela;
- "Mais ações" da OS usa uma engrenagem, que sugere configurações; o padrão é "⋮".

**V6 · Tela pequena (celular de 320 dp).** "Pausar (aguardando)" quebra em 3 linhas e corta a palavra, e "Em trabalho" também quebra.

**V7 · Rótulo cortado.** Em Regras da oficina, o rótulo "Atraso acima de (dias úteis)" encavala na borda do campo.

**V8 · Início do ADM com todos os plugins.** Viram 9 faixas numa lista longa, e o aviso aparece duplicado: a faixa "5 avisos novos" e o item "Avisos · 5 novo(s)".

**V9 · Botão de cadeado no canto do Início.** Fica cortado e sem função clara, já que a privacidade também está em Configurações.

**V10 · Modo escuro.** O botão principal vira azul claro com texto escuro, diferente do modo claro.

**V11 · Abas de Registros cortadas.** "Andamento (32) | Registros (0) | Equipamentos" fica cortado na lateral.

**V12 · Alerta "Retorno à oficina".** É um bloco vermelho grande no topo da OS, quando poderia ser uma linha de destaque com "ver detalhes".

**V13 · Nomes inconsistentes:**
- "Registrar OS" no menu e "Registrar ordem de serviço" na tela;
- "OS nº 0032" e "OS 0032".

---

## Ordem sugerida de correção
1. **Agora, só código e sem custo:**
   - S1 e S6 (painel);
   - B1, B4, B5, B6, B7;
   - visual V1 a V13;
   - S9, S10, S11, B10;
   - atualizar as bibliotecas (E2).
2. **Agora, no banco** (precisa de um token novo ou do SQL colado no painel do Supabase): S3, S4, S5, S8 e o gatilho do S1.
3. **Junto com a mudança de e-mails internos:** S2 e S7.
4. **Antes de clientes grandes:** B2, B3 e E1 (banco local e controle de versão das OS).
5. **Com o D-U-N-S e o Supabase Pro:** os itens já conhecidos.
