"""Runs on a real Windows machine in GitHub Actions: starts PadLink-PC.exe, plays phone, and checks through
Windows' own XInput that games would see the right Xbox controller. Usage: windows_test.py path/to/exe"""
import ctypes
import os
import re
import subprocess
import sys
import tempfile
import threading
import time

from phone import Phone, p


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


os.environ["PADLINK_HOME"] = tempfile.mkdtemp()
# What Windows leaves behind when someone closes its firewall question.
exe = os.path.abspath(sys.argv[1])
subprocess.check_call(["netsh", "advfirewall", "firewall", "add", "rule", "name=padlink-pc.exe", "dir=in", "action=block",
                       "protocol=UDP", f"program={exe}"])
blocked = [r for r in p.firewall_rules() if r.get("App", "").lower() == exe.lower()]
assert blocked and not p.firewall_open(blocked, exe), blocked
process = subprocess.Popen(sys.argv[1:], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True)
output = []
threading.Thread(target=lambda: [(output.append(line), print("  |", line.rstrip())) for line in process.stdout],
                 daemon=True).start()
expect("starts and shows a PIN", lambda: "PIN" in "".join(output), 60)
expect("replaces the firewall block with its own rule", lambda: p.firewall_open(p.firewall_rules(), exe))
copy = os.path.join(os.environ["PADLINK_HOME"], "PadLink-PC.exe")
print("  rules:", [r for r in p.firewall_rules() if r.get("Name") == p.RULE], "copy:", copy)
expect("allows the start-with-Windows copy too", lambda: p.firewall_open(p.firewall_rules(), copy))
pin = re.search(r" PIN (\d{6})", "".join(output)).group(1)
phone = Phone()
expect("pairs with the PIN", lambda: phone.pair(pin) == p.OK)
expect("connects", lambda: phone.hello() == p.OK)
send = phone.send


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
    send(mx=60, my=40)
    ctypes.windll.user32.GetCursorPos(point)
    return point[0] > 200 and point[1] > 200


expect("mouse moves", mouse)
if "isn\'t available" in "".join(output) or "Traceback" in "".join(output):
    print("note: this machine has no Bluetooth, or an error is shown above")


def startup(way):
    subprocess.call([sys.argv[1], "--set-startup", way])
    query = ["reg", "query", r"HKCU\Software\Microsoft\Windows\CurrentVersion\Run", "/v", "PadLink"]
    return subprocess.run(query, capture_output=True, text=True).stdout


expect("start with Windows on", lambda: "PadLink-PC.exe\" --startup" in startup("on"), 30)
expect("start with Windows off", lambda: "PadLink" not in startup("off"), 30)

# opening it again replaces the first one, and the phone gets back in without a PIN
second = subprocess.Popen([os.path.join(os.environ["PADLINK_HOME"], "PadLink-PC.exe"), "--startup"])
expect("a second start takes over", lambda: process.poll() is not None, 30)
process = second


def back():
    try:
        phone.move()
        phone.sock.settimeout(0.5)
        if phone.hello() != p.OK:
            return False
    except OSError:
        return False
    phone.seq = 0
    send(b=2)
    time.sleep(0.3)
    send(b=2)
    return any(c.buttons == 0x2000 for c in controllers())


expect("remembered phone reconnects without a PIN", back, 30)
stop()
print("Windows checks passed")
