import sys, time, ctypes
sys.path.insert(0, "pc")
t = time.time()
def say(*a): print("RESULT", f"{time.time()-t:5.1f}", *a, flush=True)
import vgamepad.win.vigem_client as v
c = v.vigem_alloc(); r = v.vigem_connect(c); say("connect", hex(r & 0xffffffff))
class S(ctypes.Structure): _fields_=[("n",ctypes.c_uint32),("b",ctypes.c_uint16),("lt",ctypes.c_uint8),("rt",ctypes.c_uint8),("a",ctypes.c_int16*4)]
x = ctypes.WinDLL("xinput1_4")
for kind in ("x360", "ds4"):
    tg = getattr(v, f"vigem_target_{kind}_alloc")()
    say(kind, "add", hex(v.vigem_target_add(c, tg) & 0xffffffff), "attached", v.vigem_target_is_attached(tg))
    for i in range(4):
        time.sleep(1); s=[S() for _ in range(4)]; say(kind, "xinput", [x.XInputGetState(k,ctypes.byref(s[k])) for k in range(4)], "winmm", ctypes.WinDLL("winmm").joyGetNumDevs())
    say(kind, "remove", hex(v.vigem_target_remove(c, tg) & 0xffffffff))
say("done")
