# Ponte em ESP32 (projeto, ainda sem firmware)

Uma placa pequena na porta USB do HX Stomp que faz o que o `desk bridge` faz num computador: leva os dois endpoints bulk do
aparelho por TCP/TLS ao app (o protocolo está em `core/.../Bridge.kt`). O app não muda.

## O que o USB do aparelho pede
- O HX Stomp liga a 480 Mb/s (high speed) no Mac, com pacotes bulk de 512 bytes. Medido em 23/12/2026.
- Por ser um aparelho USB 2.0, deve ao menos se apresentar a 12 Mb/s (full speed). **Não sabemos se o editor funciona assim.**
  Teste barato, antes de comprar placa: ligá-lo por um hub full speed e rodar `desk status`, `desk backup`.
- A porta do aparelho não fornece energia: a placa precisa de fonte própria e a porta host dela precisa de 5 V.

## Chips
| Chip | USB host | Rádio | Para nós |
|---|---|---|---|
| ESP32-S31 | high speed | Wi-Fi 6 e Bluetooth 5.4 no próprio chip | **Primeira escolha.** Datasheet ainda preliminar (out/2026); poucas lojas |
| ESP32-P4 + ESP32-C6 | high speed no P4 | no C6, ligado por SDIO | Alternativa. Há relatos de 30 a 36 Mb/s de Wi-Fi. Conferir no esquema da placa se a tomada USB-A é a high speed |
| ESP32-S3 | só full speed, 12 Mb/s | Wi-Fi 4 e Bluetooth LE | O mais barato e fácil de achar; só serve se o teste em full speed passar |
| ESP32, C3, C6 | não têm host USB | | Não servem |

## Wi-Fi ou Bluetooth
- **Wi-Fi é o caminho.** A edição são mensagens pequenas; um backup inteiro são poucos MB. O limite real é outro: o aparelho
  encerra a sessão se ficar 4 segundos sem notícia, então importa a estabilidade, não a velocidade.
- **Bluetooth** nesses chips é LE: serviria para configurar o Wi-Fi pelo app e talvez para editar; backup e IR ficariam lentos.

## A decidir ou medir
Full speed funciona? TLS no chip com o mesmo pareamento; Wi-Fi próprio da placa quando não há rede (palco); custo e caixa.
