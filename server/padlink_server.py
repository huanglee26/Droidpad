"""PadLink PC helper: turns phone input into a virtual Xbox 360 or DualShock 4 controller.

Windows setup:  pip install vgamepad      (accept the ViGEmBus driver installer)
Run:            python padlink_server.py
Options:        --xbox   always act as an Xbox controller, even with the PlayStation layout
                --pad-only   ignore the phone's touchpad and keyboard
                --test   print input instead of creating a controller (works on any system)
"""
import argparse
import ctypes
import queue
import secrets
import socket
import struct
import time

PORT, HEAD = 47820, b"PL\x04"
INPUT, FIND, FOUND, RUMBLE, ACK, BYE = 1, 2, 3, 4, 5, 6
OK, BAD_PIN, FULL, NO_DRIVER = 0, 1, 2, 3
BODY = struct.Struct("<iIIBBhhhhBiiiiBB6s")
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
    def __init__(self, pad, kind):
        self.pad, self.kind, self.seq, self.seen, self.idle = pad, kind, 0, time.monotonic(), False
        self.totals, self.held = None, 0  # mouse
        self.keys, self.repeat, self.repeat_at = set(), None, 0.0  # keyboard


class Server:
    def __init__(self, pin, make_pad, force_xbox=False, mouse=None, keys=None, port=PORT, bind="0.0.0.0"):
        self.pin, self.make_pad, self.force_xbox = pin, make_pad, force_xbox
        self.mouse, self.keys = mouse or NoMouse(), keys or NoKeys()
        self.sessions, self.bad, self.rumbles = {}, {}, queue.SimpleQueue()
        self.sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        if hasattr(socket, "SIO_UDP_CONNRESET"):  # Windows: ignore phones that went away
            self.sock.ioctl(socket.SIO_UDP_CONNRESET, False)
        self.sock.bind((bind, port))
        self.sock.settimeout(0.02)

    def send(self, addr, kind, body=b""):
        try:
            self.sock.sendto(HEAD + bytes([kind]) + body, addr)
        except OSError:
            pass

    def blocked(self, ip):
        count, since = self.bad.get(ip, (0, 0))
        if count >= 10 and time.monotonic() - since > 60:
            self.bad.pop(ip)
            return False
        return count >= 10

    def step(self):
        try:
            data, addr = self.sock.recvfrom(256)
            if len(data) >= 4 and data[:3] == HEAD:
                self.handle(data[3], data[4:], addr)
            elif len(data) >= 4 and data[:2] == HEAD[:2]:
                self.send(addr, ACK)  # another version: the phone shows what to do
        except (socket.timeout, ConnectionResetError):
            pass
        while not self.rumbles.empty():
            addr, large, small = self.rumbles.get()
            if addr in self.sessions:
                self.send(addr, RUMBLE, bytes([large, small]))
        now = time.monotonic()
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
            print(f"Disconnected: {addr[0]}", flush=True)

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

    def check_pin(self, pin, ip):
        """Ten wrong tries lock an address out for a minute, so the PIN can't be guessed."""
        if self.blocked(ip):
            return False
        if pin == self.pin:
            self.bad.pop(ip, None)
            return True
        return False

    def handle(self, kind, body, addr):
        if kind == FIND:
            self.send(addr, FOUND, socket.gethostname().encode()[:100])
        elif kind == BYE and len(body) == 4:
            if addr in self.sessions and struct.unpack("<i", body)[0] == self.pin:
                self.drop(addr)
        elif kind == INPUT and len(body) == BODY.size:
            pin, seq, b, lt, rt, lx, ly, rx, ry, ps, mx, my, wheel, pan, held, mods, codes = BODY.unpack(body)
            s = self.sessions.get(addr)
            if s is None or pin != self.pin:
                if not self.check_pin(pin, addr[0]):
                    # A phone repeats its packets, so count one try per connection.
                    count, _ = self.bad.get(addr[0], (0, 0))
                    if getattr(self, "last_bad", None) != (addr, pin):
                        self.last_bad = (addr, pin)
                        self.bad[addr[0]] = (count + 1, time.monotonic())
                    self.send(addr, ACK, struct.pack("<IB", seq, BAD_PIN))
                    return
                if len(self.sessions) >= MAX_PADS:
                    self.send(addr, ACK, struct.pack("<IB", seq, FULL))
                    return
                ps = 0 if self.force_xbox else ps
                try:
                    pad = self.make_pad(ps, lambda l, r: self.rumbles.put((addr, l, r)))
                except Exception as e:
                    print(f"Could not create a controller: {e}\nInstall it with: pip install vgamepad", flush=True)
                    self.send(addr, ACK, struct.pack("<IB", seq, NO_DRIVER))
                    return
                s = self.sessions[addr] = Session(pad, ps)
                print(f"Connected: {addr[0]} as {'DualShock 4' if ps else 'Xbox 360'}", flush=True)
            s.seen, s.idle = time.monotonic(), False
            if seq > s.seq:  # drop late packets
                s.seq = seq
                s.pad.apply(b, lt, rt, lx, ly, rx, ry)
                self.type(s, mods, codes)
                self.pointer(s, (mx, my, wheel, pan), held)
            self.send(addr, ACK, struct.pack("<IB", seq, OK))


def my_address():
    s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        s.connect(("10.255.255.255", 1))
        return s.getsockname()[0]
    except OSError:
        return "unknown"
    finally:
        s.close()


def main():
    p = argparse.ArgumentParser(description="PadLink PC helper")
    p.add_argument("--xbox", action="store_true", help="always act as an Xbox controller")
    p.add_argument("--pad-only", action="store_true", help="ignore the phone's touchpad and keyboard")
    p.add_argument("--test", action="store_true", help="print input instead of creating a controller")
    args = p.parse_args()
    pin = 100000 + secrets.randbelow(900000)
    if args.pad_only:
        mouse, keys = None, None
    elif args.test:
        mouse, keys = TestMouse(), TestKeys()
    else:
        windows = hasattr(ctypes, "WinDLL")
        mouse, keys = (WindowsMouse(), WindowsKeys()) if windows else (None, None)
    server = Server(pin, TestPad if args.test else RealPad, args.xbox, mouse, keys)
    print(f"PadLink is ready.\n  PC address: {my_address()}\n  PIN:        {pin}\nPress Ctrl+C to stop.", flush=True)
    try:
        while True:
            server.step()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
