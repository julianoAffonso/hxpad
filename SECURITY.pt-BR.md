# Política de segurança

[English](SECURITY.md) · **Português (Brasil)**

## Versões com correção

Só a última versão de cada programa em [GitHub Releases](https://github.com/julianoAffonso/hxpad/releases) recebe correções: o app Android e o HXpad para computadores. No pacote [`hxpad-mcp`](mcp/README.pt-BR.md), a última versão no npm. O HXpad Bridge acabou: passe para o Controle remoto do HXpad para computadores ([como](docs/BRIDGE.pt-BR.md)). Cada um avisa quando sai uma versão nova.

## Como reportar uma falha

Não abra uma issue pública para um problema de segurança.

Reporte em particular pelo GitHub: abra a [aba Security](https://github.com/julianoAffonso/hxpad/security) e escolha **Report a vulnerability**. Só o mantenedor vê o relato.

Conte o que encontrou, a versão do HXpad, o aparelho e a versão do sistema, o firmware do HX Stomp, e os passos para repetir. Uma prova de conceito ajuda, mas não acesse dados ou aparelhos de outras pessoas para fazer uma.

## O que acontece depois

- Você recebe uma resposta em até uma semana.
- Confirmada a falha, a correção sai numa versão nova, e as novidades da versão falam dela.
- Seu nome entra no aviso de segurança, a não ser que prefira ficar anônimo.

## O que vale

O app Android e o HXpad para computadores; o que eles enviam ao HX Stomp e leem dele pelo USB; o que leva isso por uma rede local (o Controle remoto da versão de computador, com ou sem janela, e o `desk bridge`: o pareamento, a cifragem, onde ele escuta); a conexão do assistente de IA (a porta do app em 127.0.0.1 e o pacote `hxpad-mcp`); os arquivos que eles abrem e gravam (presets, arquivos `.hlx`, IRs, capturas NAM e backups); o login e os downloads do TONE3000; a atualização deles pelo GitHub Releases; no Windows, o Preparar o Windows, que pede um administrador; os relatos automáticos de erro; e os workflows do GitHub deste repositório.

O que o HXpad faz na internet, para você avaliar: ele não tem conta própria nem rastreamento. Ele entra no TONE3000 pelo seu navegador (OAuth com PKCE) só quando você pede um timbre de lá, e guarda só os tokens. Ele lê a versão publicada nas Releases deste repositório e baixa as atualizações de lá. No Android, o próprio Android pede a sua confirmação em toda instalação. O programa de computador confere o SHA-256 do pacote antes de colocá-lo no lugar (a cópia do `.deb` só avisa da versão nova). Um erro sério é enviado a um tópico que o mantenedor acompanha, com o erro, o nome da tela e uma imagem pequena da janela do próprio HXpad, o aparelho ou o sistema do computador, a versão e o firmware do HX Stomp: nunca um preset, um IR ou uma configuração como arquivo. Na rede local o HXpad fala só com um computador que você pareou ou, com o Controle remoto ligado, com aparelhos que têm o seu código de pareamento: o que isso barra e o que não consegue barrar está em [docs/BRIDGE.pt-BR.md](docs/BRIDGE.pt-BR.md#quem-pode-o-quê). Com o assistente de IA ligado, a versão de computador também escuta em 127.0.0.1, para os programas que você deixar entrar na tela dela.

Fica de fora: problemas do próprio Android, macOS, Windows ou Linux, do software do fabricante do aparelho, do firmware do HX Stomp (o da Line 6 ou um modificado) ou do serviço do TONE3000.
