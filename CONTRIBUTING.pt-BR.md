# Como contribuir com o HXpad

[English](CONTRIBUTING.md) · **Português (Brasil)**

Kotlin e Compose. `core` é o protocolo USB do HX Stomp e o formato dos presets (Kotlin puro), `shared` são as telas e a sessão,
`app` o app Android, `desktop` a versão de computador, `bridge` o código do controle remoto (e a última versão do programa HXpad Bridge) e `desk` uma linha de comando que roda o
`core` contra um aparelho ligado ao computador. O `shared` é compilado pelo `app` e pelo `desktop`, e os testes dele também; o que
cada sistema faz do seu jeito fica num pacote `platform` com os mesmos nomes.
`./gradlew :app:assembleDebug` compila e `./gradlew :core:test :bridge:test :desktop:test` roda esses testes (Java 27; o código é
nível Java 17).
`./gradlew :app:testDebugUnitTest` desenha todas as telas e suas janelas nos tamanhos de um celular e de um tablet, cada um
em pé e deitado, sem aparelho e sem o HX Stomp, em `app/build/outputs/pictures`: olhe as imagens quando mudar uma tela, e
acrescente a sua ali quando criar uma.
As versões são publicadas pelo GitHub Actions: o app (**Release**) e a versão de computador (**Desktop packages**).
O **Bridge packages** ficou só para a última versão do HXpad Bridge. Todo mundo aqui segue o [Código de Conduta](CODE_OF_CONDUCT.pt-BR.md).
Achou uma falha de segurança? Veja a [política de segurança](SECURITY.pt-BR.md). Quer traduzir o app? Veja
[Traduzir o HXpad](docs/TRANSLATING.pt-BR.md).

## O que está coberto, e como ver
[docs/COVERAGE.md](docs/COVERAGE.md) (em inglês) lista cada capacidade do app com o código que a faz, os comandos que manda
ao aparelho, os testes que a conferem e se já rodou num aparelho de verdade. Atualize no mesmo pull request que acrescenta
ou muda uma capacidade.
- **Um aparelho de mentira** (`core/src/testFixtures/.../FakeUnit.kt`) fala o bastante do protocolo para a sessão e o
  view model de verdade rodarem num teste, de ponta a ponta: `SessionTest` no `core`, `HxViewModelTest` no `app`. Tudo o
  que grava um preset inteiro, salva, restaura ou grava uma Configuração global ganha o seu teste ali, com as respostas
  que um aparelho já deu: uma recusa, um preset aceito e descartado, um comando que o firmware não tem. Quebre o código
  de propósito uma vez e veja o teste falhar.
- **Cobertura de linhas**: `./gradlew :core:koverXmlReport :app:koverXmlReportDebug && tools/coverage.py` mostra, arquivo
  por arquivo, quantas linhas os testes rodaram (`--save ARQUIVO` e `--against ARQUIVO` comparam duas rodadas). Serve para
  achar código que fala com o aparelho e que nenhum teste roda, não é um número a aumentar.

## Pull requests
O trabalho do dia a dia fica na `dev`. Os pull requests vão para a `main`. Eles passam por estas verificações:
- **Check:** compilação, testes de unidade e lint, as novidades da versão (`tools/release_notes.py`) e as traduções
  (`tools/translations_check.py`). Um pull request que só muda documentos pula a compilação.
- **Privacy:** nada de link de sessão, credencial ou dado pessoal (`tools/privacy-check.sh`). Para rodar nos seus
  commits antes de saírem da sua máquina, uma vez por clone: `git config core.hooksPath .githooks`.

Cada commit que muda algo que a pessoa percebe termina com `Release-Note: English sentence · Frase em português`,
curta e com as palavras do músico; um que ninguém percebe termina com `Release-Note: none`. Mudança no app é tudo que
fica em `app/`, `core/` ou `shared/`. Quando um commit mais novo muda de novo algo que um anterior já descreveu no mesmo pull
request, ele leva `Release-Note-Replaces: <commit>`, e só a frase dele entra na versão. O Check lista todas as frases
do pull request, para ler contra o que ele faz no fim.

O Check também exige que a ajuda acompanhe o app: refaça-a (`tools/help_pages.py`) quando a pessoa for perceber a mudança, e
tire imagens novas (`tools/screenshots.sh`) quando uma tela mudar. Uma mudança que não precisa disso diz `Help: none` ou
`Screens: none` na mensagem de um commit.

## Num HX Stomp de verdade
Os testes rodam sem aparelho, e não substituem um: onde der, confira a sua mudança num HX Stomp de verdade e diga no
pull request o que você testou e em qual firmware (original ou HXtra, e a versão). Se você não tem um aparelho, diga.
- Teste num **preset vazio**, e só no **buffer de edição** dele: nunca salve no aparelho durante um teste. Descarte as
  edições no fim, como o `tools/smoke.sh` faz.
- `tools/unit-check.sh <preset vazio>` percorre, de um computador com o aparelho no USB, cada jeito de o app falar com
  o aparelho, pelo cabo e pelo controle remoto no próprio computador, lendo de volta cada passo, e compara o estado do aparelho
  antes e depois. Segue a mesma regra: o buffer de edição de um preset vazio, nada salvo. Um comando que o aparelho recusa
  encerra aquela parte: desligue e ligue o aparelho antes de continuar, e nunca reenvie o comando recusado com ajustes.
- O que só uma pessoa com o aparelho na mão confere está, em ordem, em
  [docs/DEVICE-CHECKLIST.pt-BR.md](docs/DEVICE-CHECKLIST.pt-BR.md).
- Presets, IRs, capturas e backups lidos do aparelho de alguém são dessa pessoa. Eles **nunca entram no repositório**,
  nem como dado de teste: um teste que precisa deles lê de uma pasta fora do repositório e é pulado quando a pasta não
  existe (`core/build.gradle.kts`, `hxpad.presets`).

## Hotfix
Um bug numa versão publicada que não pode esperar (uma atualização que não instala, um travamento no show) não espera
o trabalho da `dev`:
1. Crie a branch `hotfix/<nome>` a partir da `main` (a última versão) só com a correção e o teste dela. O commit leva
   um `Release-Note` que diz à pessoa o que fazer, se precisar (ele aparece na janela de atualização).
2. Abra um pull request para a `main`. As verificações obrigatórias são o **Check** e o **Privacy**.
3. Faça o merge e rode **Actions → Release** na `main` com "publish" marcado.
4. Traga a `main` de volta para a `dev`, onde a mesma correção também entra.

Uma versão publicada com um bug que trava as pessoas (por exemplo, atualizar pelo app) sai das Releases, com a tag, para
ninguém novo baixar, e uma issue fixada nas duas línguas explica quem foi afetado e como sair. A versão seguinte conta as
novidades a partir da anterior, e ninguém perde nenhuma mudança.

## Avisos no Telegram
Quem mantém o projeto pode receber uma mensagem no Telegram quando uma versão é publicada ou falha, quando uma
verificação falha num pull request ou na `main`, num alerta de segurança e quando outra pessoa abre ou comenta uma
issue, um pull request ou uma discussão (mais um resumo diário, só quando há novidade). O GitHub não dispara workflows
por alerta de segurança, então eles são conferidos pelas rodadas agendadas, três vezes por dia, e não na hora em que
acontecem. Para ligar num fork:
1. No Telegram, fale com o `@BotFather`, mande `/newbot` e copie o token. Mande uma mensagem qualquer ao bot novo.
2. Pegue o id do seu chat (por exemplo em `https://api.telegram.org/bot<token>/getUpdates`, em `message.chat.id`).
3. No repositório, Settings → Secrets and variables → Actions, crie os segredos `TELEGRAM_BOT_TOKEN` e
   `TELEGRAM_CHAT_ID`. Opcional: o segredo `SECURITY_ALERTS_TOKEN` (um token que lê os alertas do Dependabot).

Sem os segredos o workflow roda e não faz nada. Ele nunca baixa nem executa código de um pull request; títulos e
textos são só dados, enviados como texto simples.
