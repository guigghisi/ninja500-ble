"""
Teste de leitura BLE (Rideology) para Kawasaki Ninja 500 / Z500 (plataforma ER500/EX500).

Protocolo baseado no projeto open source (Apache-2.0):
  https://github.com/Zen3515/homeassistant-kawasaki-rideology-ble
testado pelo autor numa Z500 (ER500F). A Ninja 500 usa a mesma plataforma,
mas NAO ha confirmacao de que funcione igual.

Uso:
  pip install bleak
  python kawasaki_ble_test.py --scan                 # procura a moto
  python kawasaki_ble_test.py --address AA:BB:...    # conecta e mostra dados ao vivo
  python kawasaki_ble_test.py --address AA:BB:... --raw --log frames.csv

Antes: pareie a moto no Windows (Configuracoes > Bluetooth > Adicionar dispositivo),
digitando a senha que aparece no painel. Feche o app Rideology / desligue o
Bluetooth do celular, porque o painel costuma aceitar so uma conexao.
"""

from __future__ import annotations

import argparse
import asyncio
import csv
import sys
import time
from datetime import datetime

from bleak import BleakClient, BleakScanner
from bleak.exc import BleakError

SERVICE_UUID = "92faec07-c075-4b7c-a6c2-bbd1d1a150f5"
CONTROL_UUID = "acf1b15c-10f9-4942-a32d-f9e019b95402"
NOTIFY_UUIDS = [
    "3aabbb34-eac0-40f5-9d50-3a1ee6787136",
    "02fad1bd-358e-441c-b296-fe874af38a7e",
    "5e119eba-35a7-4463-a7af-7fa40a302350",
]

F_MODEL_INFO = 0x03
F_METER_INIT = 0x08
F_PHONE_MODEL = 0x0B
F_GEN_SETTING_CAP = 0x1A
F_GEN_SETTINGS = 0x1B
F_COMMON_SERVICE = 0x1D
F_SERVICE_INDICATOR = 0x1E
F_ACK = 0x20
F_MC_INFO_CONFIG = 0x40
F_MC_INFO = 0x41
F_EMC_INFO = 0x42
F_RIDING_LOG_EXT = 0x45
F_VEHICLE_SETTING_CONFIG = 0x47
F_VEHICLE_SETTINGS = 0x48
F_RIDING_LOG_MID = 0x4A

FRAME_NAMES = {
    0x03: "model_info", 0x08: "meter_init", 0x0B: "phone_model", 0x13: "keepalive",
    0x1A: "gen_setting_cap", 0x1B: "gen_settings", 0x1D: "common_service",
    0x1E: "service_indicator", 0x20: "ack", 0x30: "status_report",
    0x40: "mc_info_config", 0x41: "mc_info", 0x42: "emc_info", 0x45: "riding_log_ext",
    0x47: "vehicle_setting_config", 0x48: "vehicle_settings", 0x4A: "riding_log_mid",
    0x4B: "riding_log_high",
}

# Sequencia que o app oficial manda depois de conectar (config da Z500).
STARTUP_FRAMES = [
    F_MODEL_INFO, F_MC_INFO_CONFIG, F_GEN_SETTING_CAP, F_COMMON_SERVICE,
    F_VEHICLE_SETTING_CONFIG, F_PHONE_MODEL, F_MC_INFO, F_GEN_SETTINGS,
    F_VEHICLE_SETTINGS, F_SERVICE_INDICATOR, F_METER_INIT, F_RIDING_LOG_EXT,
    F_EMC_INFO,
]


# ---------------------------------------------------------------- frames enviados

def simple_frame(fid: int, tail: int = 0x00) -> bytes:
    return bytes([fid, 0x00, tail])


def service_indicator_frame() -> bytes:
    f = bytearray([0xFF] * 45)
    f[0], f[1], f[2] = F_SERVICE_INDICATOR, 0x2A, 0x01
    f[5:8] = b"\x05\x0c\x00"
    f[15:18] = b"\x05\x0d\x00"
    f[25:28] = b"\x05\x0e\x00"
    return bytes(f)


def vehicle_settings_frame() -> bytes:
    f = bytearray([0xFF] * 45)
    f[0], f[1], f[2] = F_VEHICLE_SETTINGS, 0x2A, 0x00
    f[5:8] = b"\x05\x09\x00"
    return bytes(f)


def general_settings_frame() -> bytes:
    f = bytearray([0xFF] * 15)
    f[0], f[1], f[2] = F_GEN_SETTINGS, 0x0C, 0x00
    f[5:8] = b"\x05\x0a\x00"
    return bytes(f)


def meter_init_frame() -> bytes:
    return bytes([0x08, 0x0C, 0x00, 0xFF, 0xFF, 0x0A, 0x08, 0x01,
                  0x78, 0x03, 0xE8, 0x00, 0xC8, 0x00, 0x64])


def phone_model_frame(model: str) -> bytes:
    d = bytearray(35)
    d[0], d[1], d[2], d[3], d[4] = F_PHONE_MODEL, 0x20, 0x00, 0xFF, 0xFF
    raw = model.encode("ascii", errors="ignore")
    for i in range(3):
        chunk = raw[i * 8:(i + 1) * 8]
        if not chunk:
            break
        base = 5 + i * 10
        d[base], d[base + 1] = 0x05, i + 1
        d[base + 2:base + 2 + len(chunk)] = chunk
    return bytes(d)


def build_startup_frame(fid: int) -> bytes:
    if fid == F_PHONE_MODEL:
        return phone_model_frame("PythonPC")
    if fid == F_GEN_SETTINGS:
        return general_settings_frame()
    if fid == F_VEHICLE_SETTINGS:
        return vehicle_settings_frame()
    if fid == F_SERVICE_INDICATOR:
        return service_indicator_frame()
    if fid == F_METER_INIT:
        return meter_init_frame()
    if fid == F_EMC_INFO:
        return simple_frame(F_EMC_INFO, tail=0x01)
    return simple_frame(fid)


def is_response_to(cmd: int, frame: bytes) -> bool:
    """A moto responde com o mesmo id ou com ACK 0x20 cujo byte 3 e o comando."""
    if not frame:
        return False
    is_ack = len(frame) > 3 and frame[0] == F_ACK
    if cmd == F_METER_INIT:
        return is_ack and frame[3] in (0x08, 0x13)
    if cmd in (F_RIDING_LOG_EXT, F_EMC_INFO):
        return is_ack and frame[3] == cmd
    if cmd == F_PHONE_MODEL:
        return frame[0] == F_ACK
    return frame[0] == cmd or (is_ack and frame[3] == cmd)


# ---------------------------------------------------------------- decodificacao

def parse_riding_log_mid(d: bytes) -> dict:
    """0x4A: dados ao vivo. Escalas da config Z500 (rpm=raw, wheel=raw1, throttle=mecha)."""
    out = {}
    if len(d) > 10:
        out["velocidade_kmh"] = ((d[9] & 0x01) << 8) | d[10]
    if len(d) > 12:
        out["rpm"] = ((d[11] & 0x7F) << 8) | d[12]
    if len(d) > 13:
        out["marcha"] = d[13] & 0x0F
    if len(d) > 14:
        out["acelerador_pct"] = round(d[14] * 0.3921568627, 1)
    return out


def parse_mc_info(d: bytes) -> dict:
    """0x41: na Z500 so a tensao da bateria vem preenchida."""
    out = {}
    if len(d) > 14:
        out["bateria_v"] = round(d[14] * 20.0 / 256.0, 2)
    return out


def parse_riding_log_ext(d: bytes) -> dict:
    """0x45: temperaturas (valor bruto - 40; 0xFF = indisponivel)."""
    out = {}
    if len(d) > 17 and d[17] != 0xFF:
        out["temp_agua_c"] = d[17] - 40
    if len(d) > 20 and d[20] != 0xFF:
        out["temp_ar_admissao_c"] = d[20] - 40
    return out


def parse_model_info(d: bytes) -> dict:
    """0x03: trechos ASCII no formato 0x02 <tag> <texto>."""
    parts = {}
    i = 5
    while i + 2 < len(d):
        if d[i] != 0x02:
            i += 1
            continue
        tag, end = d[i + 1], i + 2
        while end < len(d) and d[end] not in (0x02, 0xFF):
            end += 1
        txt = bytes(d[i + 2:end]).decode("ascii", "ignore").replace("\x00", "").strip()
        if txt:
            parts[tag] = txt
        i = end
    vin = "".join(parts.get(t, "") for t in (0x71, 0x72, 0x73))
    return {"modelo": parts.get(0x71), "vin": vin or None}


PARSERS = {
    F_RIDING_LOG_MID: parse_riding_log_mid,
    F_MC_INFO: parse_mc_info,
    F_RIDING_LOG_EXT: parse_riding_log_ext,
    F_MODEL_INFO: parse_model_info,
}


# ---------------------------------------------------------------- cliente

class KawiTester:
    def __init__(self, address: str, raw: bool, log_path: str | None):
        self.address = address
        self.raw = raw
        self.frames: list[bytes] = []
        self.state: dict = {}
        self.last_frame_t = 0.0
        self.count = 0
        self.log_file = open(log_path, "w", newline="") if log_path else None
        self.log = csv.writer(self.log_file) if self.log_file else None
        if self.log:
            self.log.writerow(["timestamp", "char_uuid", "frame_id", "hex"])

    def on_notify(self, sender, data: bytearray) -> None:
        payload = bytes(data)
        if not payload:
            return
        self.frames.append(payload)
        del self.frames[:-512]
        self.last_frame_t = time.monotonic()
        self.count += 1
        fid = payload[0]
        uuid = getattr(sender, "uuid", str(sender))
        if self.log:
            self.log.writerow([datetime.now().isoformat(), uuid, f"0x{fid:02X}", payload.hex()])
        if self.raw:
            print(f"\n<- 0x{fid:02X} {FRAME_NAMES.get(fid, '?'):<22} {payload.hex()}")
        parser = PARSERS.get(fid)
        if parser:
            parsed = parser(payload)
            if fid == F_MODEL_INFO:
                print(f"\nModelo/VIN: {parsed}")
            else:
                self.state.update(parsed)
                self.print_state()

    def print_state(self) -> None:
        s = self.state
        line = (
            f"RPM {s.get('rpm', '-'):>5} | "
            f"{s.get('velocidade_kmh', '-'):>3} km/h | "
            f"marcha {s.get('marcha', '-')} | "
            f"acel {s.get('acelerador_pct', '-'):>5}% | "
            f"agua {s.get('temp_agua_c', '-')}C | "
            f"ar {s.get('temp_ar_admissao_c', '-')}C | "
            f"bat {s.get('bateria_v', '-')}V | frames {self.count}"
        )
        end = "\n" if self.raw else ""
        print("\r" + line + "   ", end=end, flush=True)

    async def send(self, client: BleakClient, data: bytes) -> None:
        if self.raw:
            print(f"\n-> 0x{data[0]:02X} {FRAME_NAMES.get(data[0], '?'):<22} {data.hex()}")
        await client.write_gatt_char(CONTROL_UUID, data, response=True)

    async def wait_response(self, cmd: int, start: int, timeout: float = 3.0) -> bool:
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline:
            if any(is_response_to(cmd, f) for f in self.frames[start:]):
                return True
            await asyncio.sleep(0.05)
        return False

    async def startup(self, client: BleakClient) -> None:
        print("Enviando sequencia de inicializacao...")
        await asyncio.sleep(1.0)
        for fid in STARTUP_FRAMES:
            ok = False
            for attempt in range(1, 4):
                start = len(self.frames)
                await self.send(client, build_startup_frame(fid))
                if fid == F_EMC_INFO:  # a config Z500 nao espera resposta deste
                    ok = True
                    break
                ok = await self.wait_response(fid, start)
                if ok:
                    break
                print(f"\n  sem resposta para 0x{fid:02X} (tentativa {attempt}/3)")
                await asyncio.sleep(1.0)
            status = "ok" if ok else "SEM RESPOSTA (seguindo assim mesmo)"
            print(f"  0x{fid:02X} {FRAME_NAMES.get(fid, '?'):<22} {status}")
            await asyncio.sleep(0.2)
        print("Inicializacao concluida. Ligue a moto / de partida para ver dados.\n")

    async def run(self) -> None:
        print(f"Conectando em {self.address}...")
        async with BleakClient(self.address, timeout=20.0) as client:
            print("Conectado.")
            svc = client.services.get_service(SERVICE_UUID)
            if svc is None:
                print("Servico Rideology nao encontrado. Servicos disponiveis:")
                for s in client.services:
                    print("  ", s.uuid, s.description)
                return

            for uuid in NOTIFY_UUIDS:
                try:
                    await client.start_notify(uuid, self.on_notify)
                except BleakError as exc:
                    if "auth" in str(exc).lower() or "encrypt" in str(exc).lower():
                        print("Acesso negado: a moto precisa estar pareada.")
                        print("Pareie em Configuracoes > Bluetooth do Windows com a senha do painel.")
                        try:
                            await client.pair()
                            await client.start_notify(uuid, self.on_notify)
                        except Exception as exc2:  # noqa: BLE001
                            print(f"Falha ao parear pelo script: {exc2}")
                            return
                    else:
                        raise

            await self.startup(client)

            last_probe = 0.0
            while client.is_connected:
                await asyncio.sleep(1.0)
                now = time.monotonic()
                # Se a moto parar de mandar dados por 20 s, pede 0x41 de novo.
                if now - self.last_frame_t > 20 and now - last_probe > 20:
                    last_probe = now
                    try:
                        await self.send(client, simple_frame(F_MC_INFO))
                    except BleakError:
                        pass
            print("\nDesconectado.")

    def close(self) -> None:
        if self.log_file:
            self.log_file.close()


async def scan(timeout: float) -> None:
    print(f"Procurando dispositivos por {timeout:.0f}s...")
    found = await BleakScanner.discover(timeout=timeout, return_adv=True)
    any_kawi = False
    for dev, adv in found.values():
        name = dev.name or adv.local_name or ""
        has_svc = SERVICE_UUID in [u.lower() for u in adv.service_uuids]
        if name.lower().startswith("kawasaki") or has_svc:
            any_kawi = True
            print(f"  >>> {dev.address}  {name!r}  RSSI {adv.rssi}  servico_rideology={has_svc}")
    if not any_kawi:
        print("Nenhuma Kawasaki encontrada. Ligue a ignicao e chegue perto da moto.")
        print("Todos os dispositivos vistos:")
        for dev, adv in found.values():
            print(f"     {dev.address}  {dev.name or adv.local_name!r}  RSSI {adv.rssi}")


def main() -> None:
    ap = argparse.ArgumentParser(description="Teste BLE Rideology - Kawasaki Ninja 500 / Z500")
    ap.add_argument("--scan", action="store_true", help="procura a moto")
    ap.add_argument("--address", help="endereco Bluetooth da moto (do --scan)")
    ap.add_argument("--raw", action="store_true", help="mostra todos os frames em hex")
    ap.add_argument("--log", help="grava todos os frames recebidos num CSV")
    ap.add_argument("--timeout", type=float, default=10.0, help="tempo do scan (s)")
    args = ap.parse_args()

    if args.scan or not args.address:
        asyncio.run(scan(args.timeout))
        if not args.address:
            return

    tester = KawiTester(args.address, args.raw, args.log)
    try:
        asyncio.run(tester.run())
    except KeyboardInterrupt:
        print("\nEncerrado.")
    except BleakError as exc:
        print(f"\nErro BLE: {exc}")
        sys.exit(1)
    finally:
        tester.close()


if __name__ == "__main__":
    main()
