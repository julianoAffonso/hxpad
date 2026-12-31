HXpad Bridge: the program for the board, ready to write. No ESP-IDF needed.
HXpad Bridge: o programa da placa, pronto para gravar. Não precisa do ESP-IDF.

https://hxpad.app.br/esp32/

1. Python 3.8+ (https://www.python.org).
2. Unpack everything and open a terminal in this folder. / Descompacte tudo e abra um terminal nesta pasta.
3. pip install -r requirements.txt
4. Plug the board's COM socket into the computer. / Ligue a tomada COM da placa ao computador.
5. python flash.py

On Mac and Linux the commands may be python3 and pip3. / No Mac e no Linux os comandos podem ser python3 e pip3.

python flash.py --update    new program, same code and Wi-Fi / programa novo, mesmo código e Wi-Fi

After the solder on its back, the board's USB socket gives out 5 V: never plug it into a computer or a charger.
Depois da solda no verso, a tomada USB da placa fornece 5 V: nunca a ligue a computador ou carregador.

GPL-3.0-or-later (LICENSE.txt). Source / Código: https://github.com/julianoAffonso/hxpad/tree/main/bridge/esp32/firmware
