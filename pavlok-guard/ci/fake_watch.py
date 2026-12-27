#!/usr/bin/env python3
"""A pretend Pavlok 3 and a pretend BTHome button, on the Android emulator's virtual Bluetooth (netsim).

The watch has the real one's beep control, pairs the way a watch without a screen does, and refuses beeps over
an unencrypted link. Commands arrive as lines appended to the file given as the first argument:

  reset     what holding the watch's button does: forget the phone's pairing keys and hang up
  drop      hang up, but keep the keys (walking out of range)
  off / on  stop / start being there at all
  press     send one encrypted button press
  replay    send the previous press again, byte for byte

Everything that happens is printed, one event per line.
"""
import asyncio
import sys
import time

from bumble.core import AdvertisingData
from bumble.device import Device
from bumble.gatt import Characteristic, CharacteristicValue, Service
from bumble.hci import Address
from bumble.keys import MemoryKeyStore
from bumble.pairing import PairingConfig, PairingDelegate
from bumble.transport import open_transport
from cryptography.hazmat.primitives.ciphers.aead import AESCCM

NAME = "Pavlok-3-TEST"
WATCH, BUTTON = "C0:DE:C0:DE:00:01", "C0:DE:C0:DE:00:02"
KEY = bytes.fromhex("231d39c1d7cc1ab1aee224cd096db932")
TRANSPORT = "android-netsim:name={}"


def say(*a):
    print(f"{time.time():.1f}", *a, flush=True)


class Watch:
    def __init__(self, source, sink):
        self.dev = Device.with_hci(NAME, Address(WATCH), source, sink)
        self.dev.keystore = MemoryKeyStore()
        self.dev.pairing_config_factory = lambda c: PairingConfig(
            sc=True, mitm=False, bonding=True, delegate=PairingDelegate(
                PairingDelegate.NO_OUTPUT_NO_INPUT,
                # No identity key: the emulator's radio then ignores a watch that shows its real address.
                PairingDelegate.KeyDistribution.DISTRIBUTE_ENCRYPTION_KEY,
                PairingDelegate.KeyDistribution.DISTRIBUTE_ENCRYPTION_KEY))
        beep = Characteristic("00001002-0000-1000-8000-00805f9b34fb", Characteristic.Properties.WRITE,
                              Characteristic.WRITEABLE | Characteristic.WRITE_REQUIRES_ENCRYPTION,
                              CharacteristicValue(write=self.beep))
        battery = Characteristic("2A19", Characteristic.Properties.READ, Characteristic.READABLE, bytes([87]))
        self.dev.add_services([Service("156e1000-a300-4fea-897b-86f698d74461", [beep]), Service("180F", [battery])])
        self.dev.on("connection", self.connected)
        self.conn = None
        self.on = True

    def beep(self, conn, value):
        say("BEEP", value.hex(), "count", value[0] & 0x7F, "encrypted", bool(conn and conn.is_encrypted))

    def connected(self, conn):
        self.conn = conn
        say("CONNECTED")
        conn.on("pairing", lambda keys: say("PAIRED"))
        conn.on("pairing_failure", lambda r: say("PAIRING-FAILED", r))
        conn.on("connection_encryption_change", lambda: say("ENCRYPTED", conn.is_encrypted))
        conn.on("disconnection", self.gone)

    def gone(self, reason):
        say("DISCONNECTED", reason)
        self.conn = None
        if self.on:
            asyncio.ensure_future(self.advertise())

    async def advertise(self):
        await asyncio.sleep(0.5)
        data = bytes(AdvertisingData([(AdvertisingData.FLAGS, b"\x06"),
                                      (AdvertisingData.COMPLETE_LOCAL_NAME, NAME.encode())]))
        await self.dev.start_advertising(advertising_data=data, scan_response_data=data,
                                         advertising_interval_min=100, advertising_interval_max=100)
        say("ADVERTISING")

    async def hang_up(self):
        if self.conn:
            await self.conn.disconnect()


class Button:
    def __init__(self, source, sink):
        self.dev = Device.with_hci("button", Address(BUTTON), source, sink)
        self.counter = int(time.time())
        self.last = None

    async def press(self, replay):
        if not replay or self.last is None:
            self.counter += 1
            counter = self.counter.to_bytes(4, "little")
            nonce = bytes.fromhex(BUTTON.replace(":", "")) + b"\xd2\xfc\x45" + counter
            ct = AESCCM(KEY, tag_length=4).encrypt(nonce, bytes.fromhex("000101643a01"), None)
            self.last = b"\x45" + ct[:-4] + counter + ct[-4:]
        data = bytes(AdvertisingData([(AdvertisingData.FLAGS, b"\x06"),
                                      (AdvertisingData.SERVICE_DATA_16_BIT_UUID, b"\xd2\xfc" + self.last)]))
        await self.dev.start_advertising(advertising_data=data, advertising_interval_min=50,
                                         advertising_interval_max=50)
        say("REPLAYED" if replay else "PRESSED", self.counter)
        await asyncio.sleep(3)
        await self.dev.stop_advertising()


async def main(commands):
    async with await open_transport(TRANSPORT.format("watch")) as a, \
            await open_transport(TRANSPORT.format("button")) as b:
        watch, button = Watch(a.source, a.sink), Button(b.source, b.sink)
        await watch.dev.power_on()
        await button.dev.power_on()
        await watch.advertise()
        say("READY")
        with open(commands, "a+") as f:
            f.seek(0, 2)
            while True:
                cmd = f.readline().strip()
                if not cmd:
                    await asyncio.sleep(0.2)
                    continue
                say("COMMAND", cmd)
                if cmd == "reset":
                    watch.dev.keystore = MemoryKeyStore()
                    await watch.hang_up()
                elif cmd == "drop":
                    await watch.hang_up()
                elif cmd == "off":
                    watch.on = False
                    if watch.conn:
                        await watch.hang_up()
                    else:
                        await watch.dev.stop_advertising()
                elif cmd == "on":
                    watch.on = True
                    await watch.advertise()
                elif cmd in ("press", "replay"):
                    await button.press(cmd == "replay")


if __name__ == "__main__":
    asyncio.run(main(sys.argv[1]))
