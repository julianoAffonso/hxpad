# Política de segurança

[English](SECURITY.md) · **Português (Brasil)**

## Versões com correção

Só a última versão em [GitHub Releases](https://github.com/julianoAffonso/hxpad/releases/latest) recebe correções. O app avisa quando sai uma versão nova.

## Como reportar uma falha

Não abra uma issue pública para um problema de segurança.

Reporte em particular pelo GitHub: abra a [aba Security](https://github.com/julianoAffonso/hxpad/security) e escolha **Report a vulnerability**. Só o mantenedor vê o relato.

Conte o que encontrou, a versão do app, o aparelho e a versão do Android, o firmware do HX Stomp, e os passos para repetir. Uma prova de conceito ajuda, mas não acesse dados ou aparelhos de outras pessoas para fazer uma.

## O que acontece depois

- Você recebe uma resposta em até uma semana.
- Confirmada a falha, a correção sai numa versão nova, e as novidades da versão falam dela.
- Seu nome entra no aviso de segurança, a não ser que prefira ficar anônimo.

## O que vale

O app Android; o que ele envia ao HX Stomp e lê dele pelo USB; a ponte que leva isso por uma rede local (`desk bridge`: o pareamento, a cifragem, onde ela escuta); os arquivos que ele abre e grava (presets, arquivos `.hlx`, IRs, capturas NAM e backups); o login e os downloads do TONE3000; a atualização do próprio app pelo GitHub Releases; os relatos automáticos de erro; e os workflows do GitHub deste repositório.

O que o app faz na internet, para você avaliar: ele não tem conta própria nem rastreamento. Ele entra no TONE3000 pelo seu navegador (OAuth com PKCE) só quando você pede um timbre de lá, e guarda só os tokens. Ele lê a versão publicada nas Releases deste repositório e baixa a atualização de lá; o Android pede a sua confirmação em toda instalação. A ponte também lê ali a própria versão publicada, uma vez por dia; quando você escolhe Atualizar, uma cópia instalada pelo `bridge.sh` baixa o pacote novo das mesmas Releases e confere o SHA-256. Um erro sério do app é enviado a um tópico que o mantenedor acompanha, com o erro, o nome da tela e uma imagem pequena da janela do próprio app, o aparelho, a versão do app e o firmware do HX Stomp: nunca um preset, um IR ou uma configuração. Na rede local ele fala só com uma ponte que você pareou, e só quando você pede: o que a ponte barra e o que não consegue barrar está em [docs/BRIDGE.pt-BR.md](docs/BRIDGE.pt-BR.md#quem-pode-o-quê).

Fica de fora: problemas do próprio Android, do software do fabricante do celular ou tablet, do firmware do HX Stomp (o da Line 6 ou um modificado) ou do serviço do TONE3000.
