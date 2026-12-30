# HXpad MCP

[English](README.md) · **Português (Brasil)**

[![npm](https://img.shields.io/npm/v/hxpad-mcp)](https://www.npmjs.com/package/hxpad-mcp)

Deixa assistentes de IA usarem o seu HX Stomp por você, de montar um timbre a organizar presets, pelo [HXpad](https://github.com/julianoAffonso/hxpad):
"o que este preset faz?", "coloque um reverb plate depois do amp", "menos drive no snapshot 2", "quero o timbre de
guitarra do solo de Eruption". É um servidor [Model Context Protocol](https://modelcontextprotocol.io) que conversa com o HXpad aberto no
mesmo computador. As mudanças no preset aberto aparecem na tela do HXpad na hora, você as ouve, e quase todas entram no Desfazer do próprio app.

Funciona com o Claude Code, o Claude Desktop e qualquer assistente que rode servidores MCP locais (Cursor, VS Code com
Copilot, Windsurf, Gemini CLI, OpenAI Codex CLI…).

O HXpad é um projeto independente, sem vínculo, aprovação ou suporte da Line 6 ou da Yamaha Guitar Group. Line 6 e
HX Stomp são marcas deles, citadas aqui só para dizer com o que o HXpad funciona.

## Do que precisa

- [**HXpad para computadores**](https://hxpad.app.br/download/) (Mac, Windows ou Linux), numa versão que tenha
  **⋮ → Assistente de IA**, aberto. Use a mais nova: um HXpad antigo pergunta na própria tela e tem menos
  ferramentas. O app Android ainda não tem. [A ajuda traz os mesmos passos](https://hxpad.app.br/ajuda/#computer-assistant).
- Mais nada para o aplicativo do Claude no computador. Os outros assistentes precisam do [Node.js](https://nodejs.org) 20 ou mais novo.
- Um HX Stomp nesse computador, ou nenhum: a demonstração do HXpad ("Experimentar sem HX Stomp conectado") também
  responde, e avisa que é uma demonstração.

## O que dá para fazer

| Área | Ferramentas |
|---|---|
| Conexão | `hxpad_connect` (pede ao HXpad para o assistente entrar), `hxpad_status` |
| Leitura | `list_presets`, `get_preset` (blocos das duas linhas, valores como o aparelho escreve e seus limites, split e mixer, snapshots, footswitches, pedais, MIDI CC, DSP), `search_models`, `get_model` |
| Edição do preset aberto | `add_block`, `replace_block`, `remove_block`, `move_block`, `set_block_on`, `set_values`, `set_routing`, `set_snapshot_values`, `rename_snapshot`, `choose_snapshot`, `undo`, `redo` |
| Presets e posições | `open_preset`, `save_preset`, `find_empty_slots`, `list_irs` |
| Tocar | `set_tempo`, `set_footswitch`, `set_controller` (pedais, MIDI CC), `set_commands` (Command Center) |
| Mais no preset aberto | `edit_blocks` (copiar, cab, limpar), `edit_snapshot`, `set_paths` |
| Presets e IRs guardados | `read_preset`, `arrange_presets`, `arrange_irs` (renomear, copiar, mover, apagar) |
| O aparelho | `get_global_settings`, `set_global_settings`, `set_volume`, `app_control` |
| Arquivos | `export_file` (um preset, todos, um IR, um backup), `import_preset` |
| Uma gravação como referência | `read_reference` (um arquivo que você indica), `tone_guide` |
| Segurar um footswitch | `get_footswitch_holds`, `set_footswitch_hold` (o que acontece ao segurar FS1 a FS5, em todos os presets) |
| IRs e capturas do seu computador | `list_local_tones` (uma pasta que você informa), `import_file` (um que você indica) |
| TONE3000 | `tone3000_sign_in` (um link e um código para você entrar), `search_tones`, `get_tone`, `import_tone` |
| As suas respostas | `answer_question` (leva o seu sim ou não), `job_status`, `job_cancel` |
| Medição (Mac, Linux) | `measure_start`, `measure_status`, `measure_stop`: o HXpad toca um sinal de teste, ou uma gravação de você tocando, pelo aparelho e compara com a referência; o HXpad mostra um botão Parar |
| Você tocando (Mac, Linux) | `list_own_playing`, `record_own_playing`, `own_playing_status`: opcional; o HXpad grava 12 segundos da entrada limpa, e os botões só são girados por medição com ela |

As ferramentas de "Tocar" até "Uma gravação como referência" vêm do próprio app: um HXpad mais novo traz as dele, sem versão nova deste pacote.

`search_models` diz em que equipamento real cada modelo é baseado (ou "unknown") e se é mono ou estéreo, então "Marshall",
"Phase 90" ou "Echoplex" os encontram.

Há também **recursos** (`hxpad://preset`, `hxpad://presets`, `hxpad://guide`: como se monta um timbre) e um **prompt**
(`build_tone`).

O TONE3000 é usado com o seu próprio login no HXpad; o assistente nunca o vê: só repassa o link e o código com que
você entra. A busca por texto de lá é literal: procure pelo
equipamento, não pela música. Capturas NAM precisam de um firmware com slots NAM; no da Line 6, use um IR e os amps de fábrica.

## O que não dá

Os limites estão no app, não só neste pacote.

- O assistente edita o preset aberto sem perguntar; o Desfazer do app volta quase tudo (não o andamento, nem o padrão guardado de um modelo).
- **Nada é guardado no aparelho sem o seu sim, dado na conversa.** Todo salvamento, importação, mudança num preset ou IR guardado e
  mudança de uma configuração do aparelho volta como uma pergunta: o assistente diz o que vai ser feito, onde e o que se perde, e
  leva a sua resposta ao HXpad (`answer_question`). Um sim vale só para aquela pergunta, só vindo de um assistente deste computador, e só
  enquanto o preset e o aparelho estão como estavam. Sem resposta, nada é gravado.
- **Os assistentes do seu usuário neste computador dividem uma só permissão:** permitir um é permitir todos os que usam o hxpad-mcp.
- **O seu sim chega ao HXpad pelo assistente.** O HXpad não tem como ver quem o deu: permita só um programa em que você confia. A
  maioria dos assistentes também pode perguntar antes de cada chamada; deixe isso ligado para `answer_question` se quiser conferir de novo.
- **A cópia vem antes.** O que é substituído ou apagado ao salvar, importar, copiar por cima ou apagar (ao mover, só o que se perderia) é copiado antes para a pasta `replaced`
  dos dados do HXpad; sem a cópia, nada é gravado. Peça ao assistente para devolver uma (`list_kept_copies`, `restore_kept_copy`), o que
  ele pergunta como qualquer gravação. O HXpad guarda as últimas 500, feitas por você ou por ele (também em ⋮ → Cópias guardadas), e remover o programa não as apaga. A posição é lida de novo logo antes de gravar, e
  uma que não se consegue ler nunca é gravada. O Desfazer não traz de volta. Outros presets podem usar um IR que você substituir.
- Edições não salvas nunca são descartadas sem cópia: abrir outro preset, gravar por cima do aberto, restaurar ou mover as guarda antes nessa mesma pasta, e o assistente avisa.
- **Configurações globais, o volume e o que acontece ao segurar um footswitch** valem para todos os presets: a pergunta diz o valor de
  antes e o de depois, e o que mais isso afeta. Se mudou enquanto você era perguntado, é recusada. As funções de segurar
  precisam de um firmware customizado (HXtra).
- **Arquivos do seu computador:** ele traz um IR, uma captura ou um preset, ou mede uma gravação, pelo caminho que você der na
  conversa. Uma gravação dita só pelo nome é procurada em Downloads, Mesa, Música e Documentos. O que ele exporta é sempre um
  arquivo novo: nenhum é sobrescrito. Ele só vê a lista de uma pasta depois do seu sim, até o HXpad ser fechado, e só os nomes e
  tamanhos dos IRs, capturas e presets dela. A pasta e esses nomes vão para o serviço de IA que você usa. Nada no seu computador
  é alterado.
- Ele não instala firmware nem restaura um backup inteiro, e o código de pareamento do controle remoto nunca é entregue.
- Num firmware que o HXpad não conhece, nada é editado.
- O assistente **não ouve** o aparelho. A medição dá a ele números sobre a diferença para a sua gravação, o que pode aproximar o
  timbre; não diz que o som ficou igual: isso é com os seus ouvidos. Uma medição começa na hora,
  **com som**: o assistente avisa antes. O HXpad mostra um botão Parar, e depois dele a próxima é recusada até vocês falarem dela.
- Uma referência é lida de WAV ou AIFF e, no Mac, também de MP3, M4A, AAC e FLAC. O assistente recebe números e descrições dela; a
  gravação fica no seu computador.

## Instalar

### Aplicativo do Claude: um clique

No HXpad do computador: **⋮ → Assistente de IA → Instalar no Claude**. O Claude mostra a tela de instalação dele: confirme e
escreva **conecte ao HXpad**. Sem Node.js, sem terminal, sem editar arquivo. O botão também liga **Permitir um assistente de
IA**; na primeira vez, o HXpad ainda pede que você confira um código.

Ele instala este mesmo servidor como uma extensão do Claude Desktop (`.mcpb`) que vem dentro do HXpad. Uma extensão instalada
assim não se atualiza sozinha: quando o HXpad ou o assistente disser que está desatualizada, clique no mesmo botão e comece uma conversa nova. Se o botão não aparece,
o seu HXpad é antigo (ou foi montado por você sem a extensão): atualize-o, ou configure à mão como abaixo. No Linux, ainda não
foi confirmado se o Claude aceita a extensão.

### Outros assistentes

O servidor está no npm como [`hxpad-mcp`](https://www.npmjs.com/package/hxpad-mcp). Você não o roda à mão: o assistente o
inicia com as configurações abaixo (o `npx` baixa na primeira vez). Rodado à mão, ele só fica esperando: Ctrl+C fecha.
O `@latest` faz o `npx` procurar uma versão mais nova cada vez que o assistente o inicia, em vez de ficar com uma cópia que já tem.

**Claude Code** (o botão **Copiar comando do Claude Code** do HXpad põe isto na área de transferência)

```sh
claude mcp add --scope user hxpad -- npx -y hxpad-mcp@latest
```

**Claude Desktop, à mão** — Settings → Developer → Edit config (`claude_desktop_config.json`):

```json
{ "mcpServers": { "hxpad": { "command": "npx", "args": ["-y", "hxpad-mcp@latest"] } } }
```

**Cursor** (`~/.cursor/mcp.json`) e **Windsurf** (`~/.codeium/windsurf/mcp_config.json`): o mesmo bloco `mcpServers`.

**VS Code** (`.vscode/mcp.json` num projeto, ou o `mcp.json` do usuário):

```json
{ "servers": { "hxpad": { "type": "stdio", "command": "npx", "args": ["-y", "hxpad-mcp@latest"] } } }
```

**Gemini CLI** (`~/.gemini/settings.json`): o mesmo bloco `mcpServers` do Claude Desktop.

**OpenAI Codex CLI** (`~/.codex/config.toml`):

```toml
[mcp_servers.hxpad]
command = "npx"
args = ["-y", "hxpad-mcp@latest"]
```

O app do ChatGPT só se conecta a servidores remotos (pela internet), então não alcança o HXpad.

## Primeiro uso

1. No HXpad do computador: **⋮ → Assistente de IA → Permitir um assistente de IA** (o **Instalar no Claude** já liga).
2. Peça ao assistente para se conectar ao HXpad. O HXpad mostra um pedido com um código.
3. Se o código for o mesmo que o assistente disse, toque em **Permitir**. A chave fica guardada neste computador
   (`~/.config/hxpad-mcp/config.json`, só você lê); da próxima vez entra sem perguntar. Daí em diante você fica na conversa.

A chave do HXpad fica como você deixou. **Remover todos**, na mesma janela, tira o acesso de todos os assistentes.

### Ajustes

| Variável | Para quê |
|---|---|
| `HXPAD_URL` | O endereço do HXpad, sem procurar. Só aceita `http://127.0.0.1:porta`. |
| `HXPAD_CONFIG` | Outro lugar para a chave guardada. |

## Se não conectar

- **"HXpad wasn't found"**: abra o HXpad e ligue **⋮ → Assistente de IA**. Ele escuta em 127.0.0.1, portas 47831 a 47833.
- **O assistente roda num contêiner, máquina virtual, WSL ou por SSH**: ele tem o próprio 127.0.0.1 e não alcança o
  HXpad. Rode-o no mesmo computador.
- **Ele diz que está desatualizado, ou que não tem `answer_question`**: o hxpad-mcp é mais antigo que o HXpad. A janela **Assistente de IA** do HXpad também avisa.
  Aplicativo do Claude: clique de novo em **Instalar no Claude** e comece uma conversa nova. Configurado com `npx`: feche o programa do assistente e abra de novo;
  se continuar, escreva `hxpad-mcp@latest` onde a configuração dele diz `hxpad-mcp`.
- **"Already asking something"**: responda o que está na tela do HXpad. Depois de Negar, ele só aceita outro pedido após
  um minuto.

## Privacidade

A conexão não sai do seu computador. O assistente vê o que as ferramentas devolvem (nomes de presets, blocos e valores) e
envia isso ao provedor de IA como o resto da conversa. Para os timbres, quem fala com o TONE3000 é o próprio HXpad.

## Desenvolvimento

```sh
git clone https://github.com/julianoAffonso/hxpad.git
cd hxpad/mcp
npm ci
npm test   # compila e roda os testes contra um app de mentira
node mcpb.mjs   # embala o servidor como extensão do Claude Desktop, hxpad.mcpb
npm run test:mcpb   # monta, abre e pede as ferramentas ao servidor
cd .. && ./gradlew :desktop:test --tests '*AssistantEndToEndTest'   # o pacote compilado contra a demonstração do HXpad
```

As ferramentas estão em `src/server.ts`, as chamadas em `src/client.ts`. O lado do app, onde ficam os limites, está em
`shared/src/main/kotlin/br/app/hxpad/Assistant.kt` e `AssistantTools.kt`.

## Licença

[GPL-3.0-or-later](https://github.com/julianoAffonso/hxpad/blob/main/LICENSE), como o HXpad.
