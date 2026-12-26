"""Runs on a real Windows machine in GitHub Actions: starts PadLink-PC.exe, plays phone, and checks through
Windows' own XInput that games would see the right Xbox controller. Usage: windows_test.py path/to/exe"""
import ctypes
import re
import socket
import struct
import subprocess
import sys
import threading
import time


class Pad(ctypes.Structure):
    _fields_ = [("buttons", ctypes.c_uint16), ("lt", ctypes.c_uint8), ("rt", ctypes.c_uint8),
                ("lx", ctypes.c_int16), ("ly", ctypes.c_int16), ("rx", ctypes.c_int16), ("ry", ctypes.c_int16)]


class State(ctypes.Structure):
    _fields_ = [("packet", ctypes.c_uint32), ("pad", Pad)]


xinput = ctypes.WinDLL("xinput1_4")


def controllers():
    found = []
    for i in range(4):
        s = State()
        if xinput.XInputGetState(i, ctypes.byref(s)) == 0:
            found.append(s.pad)
    return found


def stop():
    """The exe starts a second copy of itself, so stop both or the build machine waits forever."""
    subprocess.call(["taskkill", "/F", "/T", "/PID", str(process.pid)], stdout=subprocess.DEVNULL)


def expect(what, check, seconds=8):
    end = time.time() + seconds
    while time.time() < end:
        if check():
            print("ok  ", what)
            return
        time.sleep(0.05)
    print("FAIL", what, [(p.buttons, p.lt, p.rt, p.lx, p.ly, p.rx, p.ry) for p in controllers()])
    stop()
    sys.exit(1)


process = subprocess.Popen(sys.argv[1:], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
output = []
threading.Thread(target=lambda: [(output.append(line), print("  |", line.rstrip())) for line in process.stdout],
                 daemon=True).start()
expect("starts and shows a PIN", lambda: "PIN" in "".join(output), 60)
pin = int(re.search(r"PIN (\d{6})", "".join(output)).group(1))
phone = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
seq = 0


def send(b=0, lt=0, rt=0, lx=0, ly=0, rx=0, ry=0):
    global seq
    seq += 1
    phone.sendto(b"PL\x04\x01" + struct.pack("<iIIBBhhhhBiiiiBB6s", pin, seq, b, lt, rt, lx, ly, rx, ry, 0,
                                             0, 0, 0, 0, 0, 0, bytes(6)), ("127.0.0.1", 47820))


def shows(**want):
    def check():
        send(**want_input)
        return any(all(getattr(p, k) == v for k, v in want.items()) for p in controllers())
    return check


want_input = {}
before = len(controllers())
expect("Xbox controller appears", lambda: (send(), len(controllers()) == before + 1)[1], 15)
want_input = dict(b=1 | 1 << 4 | 1 << 13, lt=200, lx=-32767, ry=12000)
expect("A + LB + up, trigger and sticks", shows(buttons=0x1000 | 0x0100 | 0x0001, lt=200, lx=-32767, ry=12000))
want_input = {}
expect("everything released", shows(buttons=0, lt=0, lx=0, ry=0))
point = (ctypes.c_long * 2)()
ctypes.windll.user32.SetCursorPos(200, 200)
send()


def mouse():
    global seq
    seq += 1
    phone.sendto(b"PL\x04\x01" + struct.pack("<iIIBBhhhhBiiiiBB6s", pin, seq, 0, 0, 0, 0, 0, 0, 0, 0,
                                             60, 40, 0, 0, 0, 0, bytes(6)), ("127.0.0.1", 47820))
    ctypes.windll.user32.GetCursorPos(point)
    return point[0] > 200 and point[1] > 200


expect("mouse moves", mouse)
if "isn\'t available" in "".join(output) or "Traceback" in "".join(output):
    print("note: this machine has no Bluetooth, or an error is shown above")
stop()
print("Windows checks passed")
