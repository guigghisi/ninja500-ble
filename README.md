# Ninja 500 BLE

Página web para ler dados ao vivo do painel da Kawasaki Ninja 500 / Z500 pelo Bluetooth (protocolo do app Rideology), direto do celular.

- Abra a página publicada no **Chrome do Android** (no iPhone, use o navegador Bluefy).
- Desligue o Bluetooth do app Rideology antes, ligue a ignição e toque em **Conectar na moto**.
- Se o Android pedir senha, digite a que aparece no painel.

`kawasaki_ble_test.py` faz o mesmo no PC (`pip install bleak`).

Protocolo baseado em [Zen3515/homeassistant-kawasaki-rideology-ble](https://github.com/Zen3515/homeassistant-kawasaki-rideology-ble) (Apache-2.0), testado pelo autor numa Z500. Projeto não oficial, sem relação com a Kawasaki. Use parado; não mexa no celular pilotando.
