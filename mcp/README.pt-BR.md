# HXpad MCP

[English](README.md) · **Português (Brasil)**

[![npm](https://img.shields.io/npm/v/hxpad-mcp)](https://www.npmjs.com/package/hxpad-mcp)

Deixa assistentes de IA lerem e editarem o preset aberto do seu HX Stomp pelo [HXpad](https://github.com/julianoAffonso/hxpad):
"o que este preset faz?", "coloque um reverb plate depois do amp", "menos drive no snapshot 2", "o que está em cada
footswitch?". É um servidor [Model Context Protocol](https://modelcontextprotocol.io) que conversa com o HXpad aberto no
mesmo computador. As mudanças aparecem na tela do HXpad na hora, você as ouve, e elas entram no Desfazer do próprio app.

Funciona com o Claude Code, o Claude Desktop e qualquer assistente que rode servidores MCP locais (Cursor, VS Code com
Copilot, Windsurf, Gemini CLI, OpenAI Codex CLI…).

O HXpad é um projeto independente, sem vínculo, aprovação ou suporte da Line 6 ou da Yamaha Guitar Group. Line 6 e
HX Stomp são marcas deles, citadas aqui só para dizer com o que o HXpad funciona.

## Do que precisa

- [**HXpad para computadores**](https://hxpad.app.br/download/) (Mac, Windows ou Linux), numa versão que tenha
  **⋮ → Assistente de IA**, aberto. O app Android ainda não tem. [A ajuda traz os mesmos passos](https://hxpad.app.br/ajuda/#computer-assistant).
- [Node.js](https://nodejs.org) 20 ou mais novo.
- Um HX Stomp nesse computador, ou nenhum: a demonstração do HXpad ("Experimentar sem HX Stomp conectado") também
  responde, e avisa que é uma demonstração.

## O que dá para fazer

| Área | Ferramentas |
|---|---|
| Conexão | `hxpad_connect` (pede ao HXpad para o assistente entrar), `hxpad_status` |
| Leitura | `list_presets`, `get_preset` (blocos das duas linhas, valores como o aparelho escreve e seus limites, split e mixer, snapshots, footswitches, pedais, MIDI CC, DSP), `search_models`, `get_model` |
| Edição do preset aberto | `add_block`, `replace_block`, `remove_block`, `move_block`, `set_block_on`, `set_values`, `choose_snapshot`, `undo`, `redo` |
| Presets | `open_preset`, `save_preset` |

Há também **recursos** (`hxpad://preset`, `hxpad://presets`) e um **prompt** (`build_tone`).

## O que não dá

Os limites estão no app, não só neste pacote.

- As edições vão só para o preset aberto, e cada uma pode ser desfeita.
- Abrir outro preset com edições não salvas: o HXpad pergunta **a você** o que fazer com elas. Sem resposta, nada muda.
- **Salvar sempre pergunta a você** na tela do HXpad, com o número e o nome do preset.
- Nada de firmware, configurações globais, backup ou restauração, apagar ou reordenar presets (só o aberto ganha outro nome,
  quando você permite salvar), importar ou apagar IRs; e o código de pareamento do controle remoto nunca é entregue.
- Num firmware que o HXpad não conhece, nada é editado.
- O assistente **não ouve** o aparelho. Ele não tem como conferir se o som bate com uma música ou referência: isso é com
  os seus ouvidos.

## Instalar

O servidor está no npm como [`hxpad-mcp`](https://www.npmjs.com/package/hxpad-mcp). Você não o roda à mão: o assistente o
inicia com as configurações abaixo (o `npx` baixa na primeira vez). Rodado à mão, ele só fica esperando: Ctrl+C fecha.

**Claude Code**

```sh
claude mcp add hxpad -- npx -y hxpad-mcp
```

**Claude Desktop** — Settings → Developer → Edit config (`claude_desktop_config.json`):

```json
{ "mcpServers": { "hxpad": { "command": "npx", "args": ["-y", "hxpad-mcp"] } } }
```

**Cursor** (`~/.cursor/mcp.json`) e **Windsurf** (`~/.codeium/windsurf/mcp_config.json`): o mesmo bloco `mcpServers`.

**VS Code** (`.vscode/mcp.json` num projeto, ou o `mcp.json` do usuário):

```json
{ "servers": { "hxpad": { "type": "stdio", "command": "npx", "args": ["-y", "hxpad-mcp"] } } }
```

**Gemini CLI** (`~/.gemini/settings.json`): o mesmo bloco `mcpServers` do Claude Desktop.

**OpenAI Codex CLI** (`~/.codex/config.toml`):

```toml
[mcp_servers.hxpad]
command = "npx"
args = ["-y", "hxpad-mcp"]
```

O app do ChatGPT só se conecta a servidores remotos (pela internet), então não alcança o HXpad.

## Primeiro uso

1. No HXpad do computador: **⋮ → Assistente de IA → Permitir um assistente de IA**.
2. Peça ao assistente para se conectar ao HXpad. O HXpad mostra um pedido com um código.
3. Se o código for o mesmo que o assistente disse, toque em **Permitir**. A chave fica guardada neste computador
   (`~/.config/hxpad-mcp/config.json`, só você lê); da próxima vez entra sem perguntar.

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
- **"Already asking something"**: responda o que está na tela do HXpad. Depois de Negar, ele só aceita outro pedido após
  um minuto.

## Privacidade

A conexão não sai do seu computador. O assistente vê o que as ferramentas devolvem (nomes de presets, blocos e valores) e
envia isso ao provedor de IA como o resto da conversa.

## Desenvolvimento

```sh
git clone https://github.com/julianoAffonso/hxpad.git
cd hxpad/mcp
npm ci
npm test   # compila e roda os testes contra um app de mentira
cd .. && ./gradlew :desktop:test --tests '*AssistantEndToEndTest'   # o pacote compilado contra a demonstração do HXpad
```

As ferramentas estão em `src/server.ts`, as chamadas em `src/client.ts`. O lado do app, onde ficam os limites, está em
`shared/src/main/kotlin/br/app/hxpad/Assistant.kt` e `AssistantTools.kt`.

## Licença

[GPL-3.0-or-later](https://github.com/julianoAffonso/hxpad/blob/main/LICENSE), como o HXpad.
