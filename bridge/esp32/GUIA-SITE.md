# Dongle Wi-Fi com ESP32-S3: notas para a página do site

Rascunho. Só entra no site o que estiver em "Provado". Fotos do dono fora do repositório até ele escolher quais publicar.

## O que é
Uma placa pequena na USB do HX Stomp. O tablet, celular ou computador abre o HXpad pelo Wi-Fi, sem cabo até ele.
Não passa áudio e não instala firmware no HX Stomp.

## Provado em 31/12/2026
- Placa: YD-ESP32-23 (2022-V1.3), módulo ESP32-S3 N8R2, 8 MB de flash e 2 MB de PSRAM, duas tomadas USB-C (COM e USB).
- De fábrica, com a tomada USB ligada ao HX Stomp por um cabo USB-C para USB-B: o aparelho **não** foi reconhecido.
- Com os dois contatos **USB-OTG** do verso unidos com solda: reconhecido na hora em que ligou, pacotes de 64 bytes
  (full speed, 12 Mb/s), e respondeu ao começo de uma sessão do editor. Nada mais mudou entre os dois testes.

## Passos
1. Tirar os cabos. Unir com solda os dois contatos USB-OTG, no verso.
2. COM no computador (gravar o programa e alimentar a placa); USB no HX Stomp.
3. Gravar o programa e o código de pareamento.
4. Dar o Wi-Fi à placa pela página dela. 5. No HXpad: Conectar pela rede.

## Avisos
- Depois da solda, a tomada USB fornece 5 V: nunca ligá-la a computador ou carregador.
- O HX Stomp não alimenta a placa: ela precisa de energia própria (COM ou 5Vin).
- O pino 5Vin é só entrada de fábrica; o contato IN-OUT muda isso (lido em relatos, não testado aqui).
- Outras placas S3 podem ter outro jeito de levar 5 V à tomada: não provado.

## Falta provar
- Wi-Fi e HXpad de ponta a ponta; uso longo; queda e volta do Wi-Fi; desligar e ligar o HX Stomp.
- Versão sem cabo, com USB-B macho soldada (5 V, D- no GPIO19, D+ no GPIO20, GND); energia; caixa 3D.
