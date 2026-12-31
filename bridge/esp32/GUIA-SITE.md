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

- HXpad no tablet abriu o preset 120 pelo Wi-Fi da casa, através da placa, e ficou estável pelo tempo observado (cerca de
  30 s); o tablet acompanhou uma troca de preset (120 para 119). Depois de a placa ser regravada e religada, o tablet voltou sozinho.
- Atraso do Wi-Fi até a placa: 15 ms em média, picos de até 180 ms, igual ao do tablet na mesma rede.
- Os dois QR codes da página e da etiqueta foram lidos por um leitor independente (o do macOS).

## Passos
1. Tirar os cabos. Unir com solda os dois contatos USB-OTG, no verso.
2. COM no computador (gravar o programa e alimentar a placa); USB no HX Stomp.
3. Gravar o programa e o código de pareamento.
4. Entrar na rede HXpad-Bridge-XXXX, abrir http://192.168.4.1 e escolher a rede, ou "Usar sem roteador".
5. No HXpad: Conectar pela rede, e ler o QR code 2 da etiqueta. Só na primeira vez.
6. Para mudar de rede depois: segurar o botão BOOT por 3 s; a rede HXpad-Bridge-XXXX volta.

## O que não passa por ela
Som (medir, gravar, Igualar volumes, Tone Builder) e instalar firmware: para isso, o cabo USB.

## Avisos
- Depois da solda, a tomada USB fornece 5 V: nunca ligá-la a computador ou carregador.
- O HX Stomp não alimenta a placa: ela precisa de energia própria (COM ou 5Vin).
- O pino 5Vin é só entrada de fábrica; o contato IN-OUT muda isso (lido em relatos, não testado aqui).
- Outras placas S3 podem ter outro jeito de levar 5 V à tomada: não provado.

## Falta provar
- O modo sem roteador (a placa como rede) com o HXpad; a página nova aberta na própria placa; os QR codes lidos por um tablet; uso longo; queda e volta do Wi-Fi; desligar e ligar o HX Stomp.
- Versão sem cabo, com USB-B macho soldada (5 V, D- no GPIO19, D+ no GPIO20, GND); energia; caixa 3D.
