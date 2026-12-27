"""PadLink PC helper: turns phone input into a virtual Xbox 360 or DualShock 4 controller.

Easiest: run PadLink-PC.exe from the releases page; it contains everything.
From source:    pip install vgamepad cryptography      (accept the ViGEmBus driver installer)
                python padlink_server.py
Over the network a phone pairs once with a PIN, then connects by itself. Everything is encrypted.
Phones paired over Bluetooth connect by themselves when PadLink is in Bluetooth mode.
Options:        --xbox   always act as an Xbox controller, even with the PlayStation layout
                --pad-only   ignore the phone's touchpad and keyboard
                --test   print input instead of creating a controller (works on any system)
"""
import argparse
import ctypes
import hashlib
import hmac
import ipaddress
import json
import os
import pathlib
import queue
import secrets
import shutil
import socket
import struct
import subprocess
import sys
import threading
import time
import uuid

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

PORT, HEAD = 47820, b"PL\x05"
INPUT, FIND, FOUND, RUMBLE, ACK, BYE = 1, 2, 3, 4, 5, 6
PAIR_KEY, PAIR_PIN, PAIR_DONE, HELLO, WELCOME, DATA, QUIT = 7, 8, 9, 10, 11, 12, 13
OK, BAD_PIN, FULL, NO_DRIVER, LOCKED, UNKNOWN = 0, 1, 2, 3, 5, 6
BODY = struct.Struct("<IIBBhhhhBiiiiBB6s")
MAX_PADS, QUIET_RELEASE, QUIET_REMOVE = 4, 0.5, 10.0

NAMES = ("SOUTH EAST WEST NORTH L1 R1 L2 R2 SELECT START HOME L3 R3 UP DOWN LEFT RIGHT EXTRA").split()
BIT = {n: 1 << i for i, n in enumerate(NAMES)}


# USB key code -> PC scan code; 0xE000 marks an "extended" key.
SCAN = dict(zip(range(0x04, 0x1E), bytes.fromhex(
    "1E302E2012212223172425263231181910131F14162F112D152C")))
SCAN.update(zip(range(0x1E, 0x28), range(0x02, 0x0C)))   # 1..0
SCAN.update(zip(range(0x3A, 0x44), range(0x3B, 0x45)))   # F1..F10
SCAN.update({0x28: 0x1C, 0x29: 0x01, 0x2A: 0x0E, 0x2B: 0x0F, 0x2C: 0x39, 0x2D: 0x0C, 0x2E: 0x0D, 0x2F: 0x1A,
             0x30: 0x1B, 0x31: 0x2B, 0x33: 0x27, 0x34: 0x28, 0x35: 0x29, 0x36: 0x33, 0x37: 0x34, 0x38: 0x35,
             0x39: 0x3A, 0x44: 0x57, 0x45: 0x58, 0x46: 0xE037, 0x4C: 0xE053, 0x4F: 0xE04D, 0x50: 0xE04B,
             0x51: 0xE050, 0x52: 0xE048, 0x65: 0xE05D, 0xE0: 0x1D, 0xE1: 0x2A, 0xE2: 0x38, 0xE3: 0xE05B,
             0xE4: 0xE01D, 0xE5: 0x36, 0xE6: 0xE038, 0xE7: 0xE05C})
REPEAT_DELAY, REPEAT_EVERY, CAPS = 0.45, 0.035, 0x39


TAILSCALE = ipaddress.ip_network("100.64.0.0/10")


def is_private(ip):
    """Home, office and Tailscale addresses. Anything else came straight from the internet."""
    address = ipaddress.ip_address(ip)
    return address.is_private or address in TAILSCALE


# ---- encryption; the same steps are in Secure.java ----

def derive(salt, secret, purpose):
    """HKDF-SHA256, one 32-byte block."""
    key = hmac.new(salt, secret, hashlib.sha256).digest()
    return hmac.new(key, purpose + b"\x01", hashlib.sha256).digest()


def new_key():
    """A one-time P-256 key pair: (private key, 65 public bytes)."""
    private = ec.generate_private_key(ec.SECP256R1())
    return private, private.public_key().public_bytes(serialization.Encoding.X962,
                                                      serialization.PublicFormat.UncompressedPoint)


def shared_key(private, theirs, phone_public, pc_public):
    other = ec.EllipticCurvePublicKey.from_encoded_point(ec.SECP256R1(), theirs)  # rejects invalid points
    return derive(hashlib.sha256(phone_public + pc_public).digest(), private.exchange(ec.ECDH(), other), b"pair")


class Channel:
    """AES-256-GCM in both directions. Counters stop old packets from being replayed."""
    def __init__(self, send_key, receive_key, sid):
        self.sender, self.receiver, self.sid = AESGCM(send_key), AESGCM(receive_key), sid
        self.sent = self.received = 0

    def seal(self, plain):
        self.sent += 1
        count = self.sent.to_bytes(8, "big")
        return HEAD + bytes([DATA]) + self.sid + count + self.sender.encrypt(bytes(4) + count, plain, self.sid)

    def open(self, body):
        """The message inside, or None if it is forged, damaged, repeated or late."""
        count = int.from_bytes(body[4:12], "big")
        if count <= self.received:
            return None
        try:
            plain = self.receiver.decrypt(bytes(4) + body[4:12], body[12:], self.sid)
        except InvalidTag:
            return None
        self.received = count
        return plain


class Phone:
    def __init__(self, id, secret, name, guest=False):
        self.id, self.secret, self.name, self.guest = id, secret, name, guest


class Store:
    """Remembered phones and settings, in the user's own profile folder."""
    def __init__(self, folder=None):
        base = os.environ.get("LOCALAPPDATA") or pathlib.Path.home() / ".config"
        self.folder = pathlib.Path(folder or os.environ.get("PADLINK_HOME") or pathlib.Path(base) / "PadLink")
        self.file = self.folder / "settings.json"
        try:
            self.data = json.loads(self.file.read_text("utf-8"))
            self.phones = {bytes.fromhex(i): Phone(bytes.fromhex(i), bytes.fromhex(p["secret"]), p["name"])
                           for i, p in self.data["phones"].items()}
            self.id = bytes.fromhex(self.data["id"])
        except (OSError, ValueError, KeyError, TypeError, AttributeError):
            self.data, self.phones, self.id = {}, {}, secrets.token_bytes(8)

    def save(self):
        self.data["id"] = self.id.hex()
        self.data["phones"] = {p.id.hex(): {"secret": p.secret.hex(), "name": p.name}
                               for p in self.phones.values() if not p.guest}   # guests last until PadLink closes
        try:
            self.folder.mkdir(parents=True, exist_ok=True)
            part = self.file.with_suffix(".new")
            part.write_text(json.dumps(self.data, indent=1), "utf-8")
            part.replace(self.file)
        except OSError as e:
            print(f"Could not save settings: {e}", flush=True)


class TestPad:
    def __init__(self, kind, on_rumble):
        self.kind, self.last = kind, None

    def apply(self, b, lt, rt, lx, ly, rx, ry):
        now = (b, lt, rt, lx, ly, rx, ry)
        if now != self.last:
            self.last = now
            held = " ".join(n for n in NAMES if b & BIT[n]) or "-"
            print(f"{'DS4 ' if self.kind else 'Xbox'} {held}  LT{lt} RT{rt} L({lx},{ly}) R({rx},{ry})", flush=True)


class TestMouse:
    def move(self, dx, dy):
        print(f"Mouse move {dx},{dy}", flush=True)

    def wheel(self, amount):
        print(f"Mouse wheel {amount}", flush=True)

    def pan(self, amount):
        print(f"Mouse pan {amount}", flush=True)

    def button(self, which, down):
        print(f"Mouse {('left', 'right', 'middle')[which]} {'down' if down else 'up'}", flush=True)


class TestKeys:
    def key(self, code, down):
        print(f"Key {code:02X} scan {SCAN[code]:X} {'down' if down else 'up'}", flush=True)


class NoKeys:
    def key(self, code, down): pass


class NoMouse:
    def move(self, dx, dy): pass
    def wheel(self, amount): pass
    def pan(self, amount): pass
    def button(self, which, down): pass


class _MouseInput(ctypes.Structure):
    _fields_ = [("dx", ctypes.c_int32), ("dy", ctypes.c_int32), ("data", ctypes.c_uint32),
                ("flags", ctypes.c_uint32), ("time", ctypes.c_uint32), ("extra", ctypes.c_size_t)]


class _KeyInput(ctypes.Structure):
    _fields_ = [("vk", ctypes.c_uint16), ("scan", ctypes.c_uint16), ("flags", ctypes.c_uint32),
                ("time", ctypes.c_uint32), ("extra", ctypes.c_size_t)]


class _Either(ctypes.Union):
    _fields_ = [("mouse", _MouseInput), ("key", _KeyInput)]


class _Input(ctypes.Structure):
    _fields_ = [("type", ctypes.c_uint32), ("body", _Either)]


class WindowsKeys:
    """Types with scan codes, which games accept as well as normal programs."""
    def __init__(self):
        self.api = ctypes.WinDLL("user32")

    def key(self, code, down):
        scan = SCAN[code]
        flags = 0x0008 | (0x0001 if scan > 0xFF else 0) | (0 if down else 0x0002)
        event = _Input(1, _Either(key=_KeyInput(0, scan & 0xFF, flags, 0, 0)))
        self.api.SendInput(1, ctypes.byref(event), ctypes.sizeof(event))


class WindowsMouse:
    """Moves the real pointer through the Windows SendInput call."""
    def __init__(self):
        self.api = ctypes.WinDLL("user32")

    def _send(self, flags, dx=0, dy=0, data=0):
        event = _Input(0, _Either(mouse=_MouseInput(dx, dy, data & 0xFFFFFFFF, flags, 0, 0)))
        self.api.SendInput(1, ctypes.byref(event), ctypes.sizeof(event))

    def move(self, dx, dy):
        self._send(0x0001, dx, dy)

    def wheel(self, amount):
        self._send(0x0800, data=amount)

    def pan(self, amount):
        self._send(0x1000, data=amount)

    def button(self, which, down):
        self._send(((0x0002, 0x0004), (0x0008, 0x0010), (0x0020, 0x0040))[which][0 if down else 1])


class RealPad:
    def __init__(self, kind, on_rumble):
        import vgamepad as vg
        self.vg, self.kind = vg, kind
        if kind:
            self.pad, B = vg.VDS4Gamepad(), vg.DS4_BUTTONS
            table = dict(SOUTH="CROSS", EAST="CIRCLE", WEST="SQUARE", NORTH="TRIANGLE", L1="SHOULDER_LEFT",
                         R1="SHOULDER_RIGHT", L2="TRIGGER_LEFT", R2="TRIGGER_RIGHT", SELECT="SHARE",
                         START="OPTIONS", L3="THUMB_LEFT", R3="THUMB_RIGHT")
            self.map = [(BIT[k], getattr(B, "DS4_BUTTON_" + v)) for k, v in table.items()]
        else:
            self.pad, B = vg.VX360Gamepad(), vg.XUSB_BUTTON
            table = dict(SOUTH="A", EAST="B", WEST="X", NORTH="Y", L1="LEFT_SHOULDER", R1="RIGHT_SHOULDER",
                         SELECT="BACK", START="START", HOME="GUIDE", L3="LEFT_THUMB", R3="RIGHT_THUMB",
                         UP="DPAD_UP", DOWN="DPAD_DOWN", LEFT="DPAD_LEFT", RIGHT="DPAD_RIGHT")
            self.map = [(BIT[k], getattr(B, "XUSB_GAMEPAD_" + v)) for k, v in table.items()]

        def notify(client, target, large_motor, small_motor, led_number, user_data):
            on_rumble(large_motor, small_motor)
        self.pad.register_notification(callback_function=notify)
        self.pad.update()

    def apply(self, b, lt, rt, lx, ly, rx, ry):
        g, vg = self.pad, self.vg
        g.reset()
        for bit, button in self.map:
            if b & bit:
                g.press_button(button=button)
        g.left_trigger(value=lt)
        g.right_trigger(value=rt)
        if self.kind:
            if b & BIT["HOME"]:
                g.press_special_button(special_button=vg.DS4_SPECIAL_BUTTONS.DS4_SPECIAL_BUTTON_PS)
            if b & BIT["EXTRA"]:
                g.press_special_button(special_button=vg.DS4_SPECIAL_BUTTONS.DS4_SPECIAL_BUTTON_TOUCHPAD)
            v = "NORTH" if b & BIT["UP"] else "SOUTH" if b & BIT["DOWN"] else ""
            h = "EAST" if b & BIT["RIGHT"] else "WEST" if b & BIT["LEFT"] else ""
            g.directional_pad(direction=getattr(vg.DS4_DPAD_DIRECTIONS, "DS4_BUTTON_DPAD_" + (v + h or "NONE")))
            def axis(n):
                return max(0, min(255, 128 + round(n * 127.5 / 32767)))
            g.left_joystick(x_value=axis(lx), y_value=axis(-ly))
            g.right_joystick(x_value=axis(rx), y_value=axis(-ry))
        else:
            g.left_joystick(x_value=lx, y_value=ly)
            g.right_joystick(x_value=rx, y_value=ry)
        g.update()


class Session:
    def __init__(self, pad, kind, owner):
        self.pad, self.kind, self.seq, self.seen, self.idle = pad, kind, 0, time.monotonic(), False
        self.owner = owner  # one-item list with the connection that currently feeds this controller
        self.totals, self.held = None, 0  # mouse
        self.keys, self.repeat, self.repeat_at = set(), None, 0.0  # keyboard


class Link:
    """One encrypted network connection from a phone."""
    def __init__(self, phone, channel, nonce, welcome, addr):
        self.phone, self.channel, self.nonce, self.welcome, self.addr = phone, channel, nonce, welcome, addr
        self.made = time.monotonic()


class Pairing:
    def __init__(self, public, key, reply):
        self.public, self.key, self.reply, self.result, self.made = public, key, reply, None, time.monotonic()


def new_pins():
    """(owner, guest), always different."""
    a, b = secrets.SystemRandom().sample(range(100000, 1000000), 2)
    return str(a), str(b)


class Server:
    def __init__(self, pins, store, make_pad, force_xbox=False, mouse=None, keys=None, allow_internet=False,
                 port=PORT, bind="0.0.0.0"):
        self.pins, self.store, self.make_pad, self.force_xbox = pins, store, make_pad, force_xbox
        self.mouse, self.keys = mouse or NoMouse(), keys or NoKeys()
        self.sessions, self.rumbles = {}, queue.SimpleQueue()   # by link id, or by address for Bluetooth
        self.links, self.pairings, self.wrong, self.locked_until = {}, {}, 0, 0.0
        self.sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        if hasattr(socket, "SIO_UDP_CONNRESET"):  # Windows: ignore phones that went away
            self.sock.ioctl(socket.SIO_UDP_CONNRESET, False)
        self.sock.bind((bind, port))
        self.sock.settimeout(0.02)
        self.lock = threading.RLock()
        self.allow_internet, self.warned, self.quit = allow_internet, False, False
        self.last_error, self.retry_at = None, 0.0
        self.reached = set()   # addresses that got through the firewall
        self.streams = {}  # Bluetooth phones; Bluetooth does its own pairing and encryption

    def transmit(self, addr, data):
        try:
            self.sock.sendto(data, addr)
        except OSError:
            pass

    def send(self, key, kind, body=b""):
        if key in self.streams:
            try:
                self.streams[key].sendall(bytes([4 + len(body)]) + HEAD + bytes([kind]) + body)
            except OSError:
                pass
        elif key in self.links:
            link = self.links[key]
            self.transmit(link.addr, link.channel.seal(bytes([kind]) + body))

    def step(self):
        try:
            data, addr = self.sock.recvfrom(512)
            if self.allow_internet or is_private(addr[0]):
                if data[:2] == HEAD[:2] and addr[0] not in self.reached and addr[0] != "127.0.0.1" and len(self.reached) < 50:
                    self.reached.add(addr[0])
                    print(f"A phone reached this PC from {addr[0]}.", flush=True)
                with self.lock:
                    self.packet(data, addr)
            elif not self.warned:
                self.warned = True
                print("Ignored a connection straight from the internet. Use Tailscale instead.", flush=True)
        except (socket.timeout, ConnectionResetError):
            pass
        with self.lock:
            self.housekeeping()

    # ---- network phones: pairing, then encrypted links ----

    def packet(self, data, addr):
        if len(data) < 4 or data[:2] != HEAD[:2]:
            return
        kind, body = data[3], data[4:]
        if data[:3] != HEAD:
            self.transmit(addr, HEAD + bytes([ACK]))  # another version: the phone shows what to do
        elif kind == DATA and len(body) > 28:
            link = self.links.get(body[:4])
            plain = link and link.channel.open(body)
            if plain:
                link.addr = addr   # follows a phone that moves from Wi-Fi to mobile data
                self.handle(plain[0], plain[1:], body[:4])
        elif kind == FIND:
            self.transmit(addr, HEAD + bytes([FOUND]) + self.store.id + self.name())
        elif kind == PAIR_KEY and len(body) == 65:
            self.pair_key(body, addr)
        elif kind == PAIR_PIN:
            self.pair_pin(body, addr)
        elif kind == HELLO and len(body) == 40:
            self.hello(body, addr)
        elif kind == QUIT and addr[0] == "127.0.0.1":
            self.quit = True

    @staticmethod
    def name():
        return socket.gethostname().encode()[:60]

    @staticmethod
    def addresses():
        found = [ip for ip in (my_address(), tailscale_address()) if ip and ip != "unknown" and is_private(ip)]
        return bytes([len(found)]) + b"".join(socket.inet_aton(ip) for ip in found)

    def pair_key(self, public, addr):
        now = time.monotonic()
        self.pairings = {a: p for a, p in self.pairings.items() if now - p.made < 30}
        known = self.pairings.get(addr)
        if known and known.public == public:
            self.transmit(addr, known.reply)   # our answer got lost
            return
        if len(self.pairings) >= 16:
            return
        try:
            private, mine = new_key()
            key = shared_key(private, public, public, mine)
        except ValueError:
            return
        self.pairings[addr] = Pairing(public, key, HEAD + bytes([PAIR_KEY]) + mine)
        self.transmit(addr, self.pairings[addr].reply)

    def pair_pin(self, body, addr):
        p = self.pairings.get(addr)
        if not p:
            return
        if not p.result:
            try:
                plain = AESGCM(derive(b"phone", p.key, b"pin")).decrypt(bytes(12), body, None)
            except InvalidTag:
                return
            p.result = HEAD + bytes([PAIR_DONE]) + self.check_pin(plain, p.key)
        self.transmit(addr, p.result)

    def check_pin(self, plain, key):
        """Each try needs a fresh key exchange, and ten wrong ones pause pairing for a minute."""
        if time.monotonic() < self.locked_until or len(plain) < 14:
            return bytes([LOCKED])
        pin, id, name = plain[:6], plain[6:14], plain[14:].decode("utf-8", "replace")[:40]
        owner, guest = (hmac.compare_digest(pin, x.encode()) for x in self.pins)
        if not owner and not guest:
            self.wrong += 1
            if self.wrong >= 10:
                self.wrong, self.locked_until = 0, time.monotonic() + 60
                print("Ten wrong PINs. Pairing is paused for a minute.", flush=True)
            return bytes([BAD_PIN])
        self.wrong = 0
        phone = self.store.phones[id] = Phone(id, secrets.token_bytes(32), name, not owner)
        self.store.save()
        print(f"Paired: {name}{' (guest, controller only, until PadLink closes)' if phone.guest else ''}", flush=True)
        secret = bytes([phone.guest]) + phone.secret + self.store.id + self.addresses() + self.name()
        return bytes([OK]) + AESGCM(derive(b"pc", key, b"done")).encrypt(bytes(12), secret, None)

    def hello(self, body, addr):
        id, nonce, tag = body[:8], body[8:24], body[24:]
        phone = self.store.phones.get(id)
        if not phone or not hmac.compare_digest(tag, derive(nonce, phone.secret, b"hello")[:16]):
            self.transmit(addr, HEAD + bytes([WELCOME, UNKNOWN]) + nonce)
            return
        for link in self.links.values():
            if link.nonce == nonce:   # the phone asks on every address it knows
                self.transmit(addr, link.welcome)
                return
        spare = [k for k, l in self.links.items() if l.phone.id == id and k not in self.sessions]
        for k in spare[:-2]:
            del self.links[k]
        mine, sid = secrets.token_bytes(16), secrets.token_bytes(4)
        to_pc = derive(nonce + mine, phone.secret, b"to pc")
        to_phone = derive(nonce + mine, phone.secret, b"to phone")
        head = nonce + mine + sid
        inside = AESGCM(to_phone).encrypt(bytes(12), bytes([phone.guest]) + self.addresses() + self.name(), head)
        welcome = HEAD + bytes([WELCOME, OK]) + head + inside
        self.links[sid] = Link(phone, Channel(to_phone, to_pc, sid), nonce, welcome, addr)
        self.transmit(addr, welcome)

    def forget_phones(self):
        with self.lock:
            for key in [k for k in self.sessions if k in self.links]:
                self.drop(key)
            self.links.clear()
            self.store.phones.clear()
            self.store.save()

    def label(self, key):
        link = self.links.get(key)
        return link.phone.name + (" (guest)" if link.phone.guest else "") if link else key[0]

    # ---- both kinds of phones ----

    def serve_stream(self, stream, name):
        """One Bluetooth phone: a length byte, then the same packet as over Wi-Fi. Returns when it leaves."""
        addr = (name, id(stream))
        self.streams[addr] = stream
        try:
            with stream.makefile("rb") as source:
                while True:
                    size = source.read(1)
                    data = source.read(size[0]) if size else b""
                    if not size or len(data) < size[0]:
                        return
                    with self.lock:
                        if data[:3] == HEAD and len(data) >= 4:
                            self.handle(data[3], data[4:], addr)
                        else:
                            self.send(addr, ACK)  # another version: the phone shows what to do
        except OSError:
            pass
        finally:
            with self.lock:
                self.drop(addr)
                self.streams.pop(addr, None)

    def housekeeping(self):
        while not self.rumbles.empty():
            owner, large, small = self.rumbles.get()
            if owner[0] in self.sessions:
                self.send(owner[0], RUMBLE, bytes([large, small]))
        now = time.monotonic()
        for key in [k for k, l in self.links.items() if k not in self.sessions and now - l.made > 20]:
            del self.links[key]
        for addr, s in list(self.sessions.items()):
            if now - s.seen > QUIET_REMOVE:
                self.drop(addr)
                continue
            if s.repeat and now >= s.repeat_at:
                s.repeat_at = now + REPEAT_EVERY
                self.keys.key(s.repeat, True)
            if now - s.seen > QUIET_RELEASE and not s.idle:
                s.idle = True
                s.pad.apply(0, 0, 0, 0, 0, 0, 0)  # never leave a button stuck
                self.hold(s, 0)
                self.type(s, 0, b"")

    def drop(self, addr):
        s = self.sessions.pop(addr, None)
        if s:
            self.hold(s, 0)
            self.type(s, 0, b"")
            print(f"Disconnected: {self.label(addr)}", flush=True)
            self.links.pop(addr, None)

    def hold(self, s, buttons):
        for which in range(3):
            if (s.held ^ buttons) >> which & 1:
                self.mouse.button(which, bool(buttons >> which & 1))
        s.held = buttons

    def type(self, s, mods, codes):
        now = {0xE0 + i for i in range(8) if mods >> i & 1} | {c for c in codes if c in SCAN and c < 0xE0}
        # Modifiers go down first and come up last.
        for c in sorted(s.keys - now):
            self.keys.key(c, False)
        for c in sorted(now - s.keys, reverse=True):
            self.keys.key(c, True)
            if c < 0xE0 and c != CAPS:   # Windows doesn't repeat injected keys, so do it here
                s.repeat, s.repeat_at = c, time.monotonic() + REPEAT_DELAY
        if s.repeat not in now:
            s.repeat = None
        s.keys = now

    def pointer(self, s, totals, buttons):
        """The phone sends running totals; act on what changed since the last packet."""
        if s.totals:
            dx, dy, wheel, pan = (max(-3000, min(3000, n - o)) for n, o in zip(totals, s.totals))
            if dx or dy:
                self.mouse.move(dx, dy)
            if wheel:
                self.mouse.wheel(wheel)
            if pan:
                self.mouse.pan(pan)
        s.totals = totals
        self.hold(s, buttons)

    def reconnected(self, key, ps):
        """The same phone on a new link keeps its controller, so games don't see it leave and return."""
        link = self.links.get(key)
        if not link:
            return None
        for old in [k for k, l in self.links.items() if k != key and l.phone.id == link.phone.id and k in self.sessions]:
            if self.sessions[old].kind != ps:
                self.drop(old)
                continue
            s = self.sessions[key] = self.sessions.pop(old)
            del self.links[old]
            s.owner[0], s.seq, s.totals = key, 0, None
            return s
        return None

    def handle(self, kind, body, key):
        """A message from a phone that is already trusted. key is its link id, or its address for Bluetooth."""
        if kind == BYE:
            self.drop(key)
        elif kind == INPUT and len(body) == BODY.size:
            seq, b, lt, rt, lx, ly, rx, ry, ps, mx, my, wheel, pan, held, mods, codes = BODY.unpack(body)
            ps = 0 if self.force_xbox else ps
            s = self.sessions.get(key) or self.reconnected(key, ps)
            if s is None:
                if len(self.sessions) >= MAX_PADS:
                    self.send(key, ACK, struct.pack("<IB", seq, FULL))
                    return
                if time.monotonic() < self.retry_at:
                    self.send(key, ACK, struct.pack("<IB", seq, NO_DRIVER))
                    return
                owner = [key]
                try:
                    pad = self.make_pad(ps, lambda l, r: self.rumbles.put((owner, l, r)))
                except Exception as e:
                    # Phones ask many times a second; hammering the driver can hang it.
                    self.retry_at = time.monotonic() + 5
                    if self.last_error != str(e):
                        self.last_error = str(e)
                        print(f"Could not create a controller: {e}", flush=True)
                    self.send(key, ACK, struct.pack("<IB", seq, NO_DRIVER))
                    return
                s = self.sessions[key] = Session(pad, ps, owner)
                print(f"Connected: {self.label(key)} as {'DualShock 4' if ps else 'Xbox 360'}", flush=True)
            s.seen, s.idle = time.monotonic(), False
            if seq > s.seq:  # drop late packets
                s.seq = seq
                s.pad.apply(b, lt, rt, lx, ly, rx, ry)
                if not (key in self.links and self.links[key].phone.guest):   # guests only get the controller
                    self.type(s, mods, codes)
                    self.pointer(s, (mx, my, wheel, pan), held)
            self.send(key, ACK, struct.pack("<IB", seq, OK))


# ---- Bluetooth on Windows ----

SERVICE = uuid.UUID("7d0c5f2e-3b1a-4c57-9a64-50414c4e4b01")  # same as Bridge.java
AF_BTH, RFCOMM = 32, 3


class _SystemTime(ctypes.Structure):
    _fields_ = [(n, ctypes.c_uint16) for n in ("y", "m", "dow", "d", "h", "min", "s", "ms")]


class _DeviceInfo(ctypes.Structure):  # BLUETOOTH_DEVICE_INFO
    _fields_ = [("size", ctypes.c_uint32), ("address", ctypes.c_uint64), ("cls", ctypes.c_uint32),
                ("connected", ctypes.c_int32), ("remembered", ctypes.c_int32), ("paired", ctypes.c_int32),
                ("seen", _SystemTime), ("used", _SystemTime), ("name", ctypes.c_wchar * 248)]


class _Search(ctypes.Structure):  # BLUETOOTH_DEVICE_SEARCH_PARAMS
    _fields_ = [("size", ctypes.c_uint32), ("paired", ctypes.c_int32), ("remembered", ctypes.c_int32),
                ("unknown", ctypes.c_int32), ("connected", ctypes.c_int32), ("inquiry", ctypes.c_int32),
                ("timeout", ctypes.c_uint8), ("radio", ctypes.c_void_p)]


class _Address(ctypes.Structure):  # SOCKADDR_BTH
    _pack_ = 1
    _fields_ = [("family", ctypes.c_uint16), ("address", ctypes.c_uint64), ("service", ctypes.c_uint8 * 16),
                ("port", ctypes.c_uint32)]


def connected_devices():
    """(address, name) of paired Bluetooth devices that are connected right now."""
    api = ctypes.WinDLL("bthprops.cpl")
    api.BluetoothFindFirstDevice.restype = ctypes.c_void_p
    api.BluetoothFindFirstDevice.argtypes = [ctypes.c_void_p, ctypes.c_void_p]
    api.BluetoothFindNextDevice.argtypes = [ctypes.c_void_p, ctypes.c_void_p]
    api.BluetoothFindDeviceClose.argtypes = [ctypes.c_void_p]
    query = _Search(ctypes.sizeof(_Search), 1, 0, 0, 1, 0, 0, None)
    info = _DeviceInfo(size=ctypes.sizeof(_DeviceInfo))
    found, handle = [], api.BluetoothFindFirstDevice(ctypes.byref(query), ctypes.byref(info))
    while handle:
        if info.connected and info.paired:
            found.append((info.address, info.name))
        info = _DeviceInfo(size=ctypes.sizeof(_DeviceInfo))
        if not api.BluetoothFindNextDevice(handle, ctypes.byref(info)):
            api.BluetoothFindDeviceClose(handle)
            break
    return found


def open_bluetooth(address):
    """Connects to PadLink on a phone. Windows finds the right channel from the service id."""
    s = socket.socket(AF_BTH, socket.SOCK_STREAM, RFCOMM)
    to = _Address(AF_BTH, address, (ctypes.c_uint8 * 16)(*SERVICE.bytes_le), 0)
    api = ctypes.WinDLL("ws2_32", use_last_error=True)
    api.connect.argtypes = [ctypes.c_size_t, ctypes.c_void_p, ctypes.c_int]
    if api.connect(s.fileno(), ctypes.byref(to), ctypes.sizeof(to)) != 0:
        s.close()
        raise OSError(f"Windows error {api.WSAGetLastError()}")
    return s


def bluetooth_loop(server):
    """Keeps looking for a connected phone that is running PadLink."""
    while True:
        try:
            for address, name in connected_devices():
                try:
                    stream = open_bluetooth(address)
                except OSError:
                    continue  # not a phone, or PadLink isn't in Bluetooth mode
                print(f"Bluetooth: {name}", flush=True)
                server.serve_stream(stream, name)
        except Exception as e:
            print(f"Bluetooth isn't available ({e}). Wi-Fi still works.", flush=True)
            return
        time.sleep(2)


# ---- controller driver ----

def driver_works(patience=0):
    """vgamepad connects to the driver when it is imported. Just after setup it can need some seconds."""
    end = time.monotonic() + patience
    while not _driver_answers():
        if time.monotonic() >= end:
            return False
        time.sleep(1)
    return True


def _driver_answers():
    try:
        import vgamepad
        return bool(vgamepad)
    except Exception as e:
        print(f"Controller driver check: {type(e).__name__}: {e}", flush=True)
        for name in [n for n in sys.modules if n.split(".")[0] == "vgamepad"]:
            del sys.modules[name]
        return False


def run_as_admin(program, *options):
    """Opens the usual Windows permission prompt and waits until the program is done."""
    quoted = str(program).replace("'", "''")
    extra = " -ArgumentList " + ",".join("'" + o.replace("'", "''") + "'" for o in options) if options else ""
    subprocess.call(["powershell", "-NoProfile", "-Command",
                     f"Start-Process -FilePath '{quoted}' -Verb RunAs -Wait{extra}"])


# ---- Windows Firewall ----
# Windows asks about a program only once. After Cancel, or when its notices are off, it blocks phones silently.

RULE = "PadLink"
RULES_KEY = r"SYSTEM\CurrentControlSet\Services\SharedAccess\Parameters\FirewallPolicy"
NEARBY = "LocalSubnet,10.0.0.0/8,172.16.0.0/12,192.168.0.0/16,100.64.0.0/10"


def firewall_rules():
    """Every rule as a dict, such as {'Action': 'Allow', 'App': ...}. Reading them needs no admin rights."""
    import winreg
    rules = []
    with winreg.OpenKey(winreg.HKEY_LOCAL_MACHINE, RULES_KEY + r"\FirewallRules") as k:
        for i in range(winreg.QueryInfoKey(k)[1]):
            rules.append(dict(part.split("=", 1) for part in str(winreg.EnumValue(k, i)[1]).split("|") if "=" in part))
    return rules


def full_path(program):
    """One spelling for each program: Windows also has short names such as RUNNER~1."""
    return os.path.realpath(os.path.expandvars(str(program))).lower()


def firewall_open(rules, program):
    """Whether our own rule lets phones reach this program. A block rule always wins over an allow rule."""
    mine = [r for r in rules if r.get("App") and full_path(r["App"]) == full_path(program)
            and r.get("Dir") == "In" and r.get("Active") == "TRUE"]
    return (any(r.get("Action") == "Allow" and r.get("Name") == RULE for r in mine)
            and not any(r.get("Action") == "Block" and r.get("Protocol", "17") == "17" for r in mine))


def firewall_blocks_all():
    """The Windows switch that ignores every allowed app."""
    import winreg
    for profile in ("StandardProfile", "PublicProfile"):
        try:
            with winreg.OpenKey(winreg.HKEY_LOCAL_MACHINE, RULES_KEY + "\\" + profile) as k:
                if winreg.QueryValueEx(k, "DoNotAllowExceptions")[0]:
                    return True
        except OSError:
            pass
    return False


def open_firewall(programs):
    """Runs with admin rights. Replaces only the rules for these programs, and lets in nearby devices on our port."""
    for program in programs:
        base = ["netsh", "advfirewall", "firewall"]
        subprocess.call(base + ["delete", "rule", "name=all", "dir=in", f"program={program}"])
        subprocess.call(base + ["add", "rule", f"name={RULE}", "dir=in", "action=allow", "protocol=UDP",
                                f"localport={PORT}", f"program={program}", f"remoteip={NEARBY}", "profile=any"])


def ensure_firewall(store, ask_user=True, quiet=False, again=False):
    """True when Wi-Fi phones can get in. Offers to change the firewall if they can't."""
    try:
        if firewall_open(firewall_rules(), sys.executable):
            if firewall_blocks_all():
                print("Windows Firewall is set to block all incoming connections. Turn that off in Windows Security "
                      "for Wi-Fi mode.", flush=True)
                return False
            return True
        if not quiet:
            if not ask_user or store.data.get("declined_firewall") and not again:
                return False
            text = ("Windows Firewall may stop your phone from reaching PadLink over Wi-Fi.\n\n"
                    "Let phones on your own network connect? Windows will ask for permission next.")
            yes = ctypes.windll.user32.MessageBoxW(None, text, "PadLink", 0x04 | 0x20 | 0x40000) == 6
            store.data["declined_firewall"] = not yes
            store.save()
            if not yes:
                return False
        programs = [os.path.realpath(x) for x in (sys.executable, store.folder / "PadLink-PC.exe")]
        run_as_admin(sys.executable, "--open-firewall " + " ".join(f'"{x}"' for x in dict.fromkeys(programs)))
        return firewall_open(firewall_rules(), sys.executable)
    except OSError as e:
        print(f"The firewall couldn't be checked: {e}", flush=True)
        return False


def ensure_driver(ask_user=True, quiet=False):
    """Offers to install the bundled ViGEmBus driver, which is what creates the Xbox controller."""
    if driver_works():
        return True
    setup = pathlib.Path(getattr(sys, "_MEIPASS", ".")) / "ViGEmBus_1.22.0_x64_x86_arm64.exe"
    if not setup.exists():
        print("The controller driver is missing. Install it with: pip install vgamepad", flush=True)
        return False
    if quiet:
        run_as_admin(setup, "/exenoui", "/qn", "/norestart")
        return driver_works(20)
    if not ask_user:
        return False
    ask = ctypes.windll.user32.MessageBoxW
    if ask(None, "PadLink needs the free ViGEmBus driver to create an Xbox controller.\n\nInstall it now?",
           "PadLink", 0x04 | 0x20 | 0x40000) != 6:
        return False
    run_as_admin(setup)
    if driver_works(20):
        return True
    ask(None, "The driver isn't ready yet. Restart this PC, then open PadLink-PC again.", "PadLink", 0x30 | 0x40000)
    return False


def tailscale_address():
    """This PC's Tailscale address, or None. 100.100.100.100 is Tailscale's own service on every device."""
    ip = my_address("100.100.100.100")
    return ip if ip != "unknown" and ipaddress.ip_address(ip) in TAILSCALE else None


def announce_tailscale():
    """Tailscale may be turned on after PadLink, so keep looking until it is there."""
    while not (ip := tailscale_address()):
        time.sleep(5)
    print(f"  From another network (Tailscale): PC address {ip}\n", flush=True)


def my_address(towards="10.255.255.255"):
    """The address this PC uses to reach another one. Nothing is sent."""
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect((towards, 1))
        return s.getsockname()[0]
    except OSError:
        return "unknown"
    finally:
        s.close()


# ---- start with Windows ----

RUN_KEY, RUN_NAME = r"Software\Microsoft\Windows\CurrentVersion\Run", "PadLink"


def starts_with_windows():
    import winreg
    try:
        with winreg.OpenKey(winreg.HKEY_CURRENT_USER, RUN_KEY) as k:
            return bool(winreg.QueryValueEx(k, RUN_NAME)[0])
    except OSError:
        return False


def set_startup(on, store):
    """Keeps its own copy of the exe, so deleting the download doesn't break it. Needs no admin rights."""
    import winreg
    with winreg.CreateKey(winreg.HKEY_CURRENT_USER, RUN_KEY) as k:
        if not on:
            try:
                winreg.DeleteValue(k, RUN_NAME)
            except OSError:
                pass
            return
        winreg.SetValueEx(k, RUN_NAME, 0, winreg.REG_SZ, f'"{copy_self(store)}" --startup')


def copy_self(store):
    mine, copy = pathlib.Path(sys.executable), store.folder / "PadLink-PC.exe"
    if mine.resolve() != copy.resolve():
        store.folder.mkdir(parents=True, exist_ok=True)
        for tries in range(10):
            try:
                shutil.copyfile(mine, copy)   # leaves out the "downloaded from the internet" mark
                break
            except PermissionError:   # the PadLink we just replaced is still closing
                if tries == 9:
                    raise
                time.sleep(0.5)
    return copy


def offer_startup(store):
    """Asked once. Afterwards the S key changes it."""
    if store.data.get("asked_startup") or starts_with_windows():
        return
    store.data["asked_startup"] = True
    store.save()
    text = "Start PadLink by itself when you sign in to Windows?\n\nThen your phone can connect any time this PC is on."
    if ctypes.windll.user32.MessageBoxW(None, text, "PadLink", 0x04 | 0x20 | 0x40000) == 6:
        set_startup(True, store)


def open_server(*args):
    """Starts listening. If PadLink is already open, the older one makes way."""
    for wait in range(20):
        try:
            return Server(*args)
        except OSError:
            if wait == 0:
                print("PadLink is already open. Taking over from it.", flush=True)
            with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
                s.sendto(HEAD + bytes([QUIT]), ("127.0.0.1", PORT))
            time.sleep(0.5)
    sys.exit(f"Another program is using network port {PORT}, so PadLink can't start.")


def show_status(server):
    owner, guest = server.pins
    print("\nPadLink is ready. Keep this window open while you play.\n\n"
          "  Bluetooth: pair the phone, then start PadLink in Bluetooth mode. It connects by itself.\n"
          f"  Wi-Fi:     PC address {my_address()}\n"
          f"             PIN {owner}         your own phones: controller, mouse and keyboard. Needed once.\n"
          f"             Guest PIN {guest}   friends: controller only, until PadLink closes.\n", flush=True)
    if server.store.phones:
        print("  Remembered phones: " + ", ".join(p.name for p in server.store.phones.values()), flush=True)


def read_menu(server, frozen):
    """One key at a time, only on Windows."""
    import msvcrt
    if not msvcrt.kbhit():
        return
    key = msvcrt.getwch().lower()
    if key == "s" and frozen:
        set_startup(not starts_with_windows(), server.store)
        print(f"Start with Windows: {'on' if starts_with_windows() else 'off'}", flush=True)
    elif key == "w" and frozen:
        print("Wi-Fi: phones can connect." if ensure_firewall(server.store, again=True)
              else "Wi-Fi: Windows Firewall still blocks phones. Bluetooth works without it.", flush=True)
    elif key == "f":
        server.forget_phones()
        print("All phones forgotten. They need the PIN again.", flush=True)
    elif key == "n":
        server.pins = new_pins()
        show_status(server)


def main():
    p = argparse.ArgumentParser(description="PadLink PC helper")
    p.add_argument("--xbox", action="store_true", help="always act as an Xbox controller")
    p.add_argument("--pad-only", action="store_true", help="ignore the phone's touchpad and keyboard")
    p.add_argument("--no-setup", action="store_true", help="don't offer to install the driver")
    p.add_argument("--quiet-setup", action="store_true", help="install the driver without questions if it is missing")
    p.add_argument("--allow-internet", action="store_true",
                   help="accept phones from public addresses")
    p.add_argument("--test", action="store_true", help="print input instead of creating a controller")
    p.add_argument("--startup", action="store_true", help="used when Windows starts PadLink: small window, no questions")
    p.add_argument("--set-startup", choices=("on", "off"), help="start with Windows or not, then exit")
    p.add_argument("--open-firewall", nargs="+", metavar="PROGRAM", help=argparse.SUPPRESS)   # we start this as admin
    args = p.parse_args()
    if args.open_firewall:
        open_firewall(args.open_firewall)
        return
    store, frozen, windows = Store(), getattr(sys, "frozen", False), os.name == "nt"
    if args.set_startup:
        if not windows or not frozen:
            sys.exit("Only PadLink-PC.exe can start with Windows.")
        set_startup(args.set_startup == "on", store)
        print(f"Start with Windows: {'on' if starts_with_windows() else 'off'}")
        return
    if args.startup and windows:
        ctypes.windll.user32.ShowWindow(ctypes.windll.kernel32.GetConsoleWindow(), 6)   # minimised
    ask = not (args.no_setup or args.quiet_setup or args.startup)
    if os.name == "nt" and not args.test and not ensure_driver(ask, args.quiet_setup):
        print("Without the driver, games can't see a controller.", flush=True)
    # Before listening, so Windows' own one-time question doesn't appear as well.
    wifi = not (windows and frozen) or args.test or ensure_firewall(store, ask, args.quiet_setup)
    if args.pad_only:
        mouse, keys = None, None
    elif args.test:
        mouse, keys = TestMouse(), TestKeys()
    else:
        mouse, keys = (WindowsMouse(), WindowsKeys()) if windows else (None, None)
    server = open_server(new_pins(), store, TestPad if args.test else RealPad, args.xbox, mouse, keys,
                         args.allow_internet)
    store.save()
    if windows:
        threading.Thread(target=bluetooth_loop, args=(server,), daemon=True).start()
    show_status(server)
    if not wifi:
        print("  Windows Firewall may be blocking Wi-Fi phones. Press W to fix it.\n", flush=True)
    if windows:
        print(f"  Keys: {'S = start with Windows on or off, W = let Wi-Fi phones in, ' if frozen else ''}F = forget all phones, N = new PINs\n",
              flush=True)
    if windows and frozen and not args.test:
        try:
            if starts_with_windows():
                copy_self(store)   # so the next start uses this version too
            elif ask:
                offer_startup(store)
        except OSError as e:
            print(f"Start with Windows couldn't be updated: {e}", flush=True)
    threading.Thread(target=announce_tailscale, daemon=True).start()
    try:
        while not server.quit:
            server.step()
            if windows and sys.stdin and sys.stdin.isatty():
                read_menu(server, frozen)
    except KeyboardInterrupt:
        pass
    print("PadLink closed.", flush=True)


if __name__ == "__main__":
    main()
