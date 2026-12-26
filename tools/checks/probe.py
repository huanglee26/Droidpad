import sys, time, ctypes, os
sys.path.insert(0, "pc")
t = time.time()
def say(*a): print(f"{time.time()-t:5.1f}", *a, flush=True)
mode = sys.argv[1]
import vgamepad as vg
say("import ok")
g = vg.VX360Gamepad(); say("pad created")
if "notify" in mode:
    g.register_notification(callback_function=lambda *a: say("notify", a[2:5])); say("registered")
class S(ctypes.Structure): _fields_=[("n",ctypes.c_uint32),("b",ctypes.c_uint16),("lt",ctypes.c_uint8),("rt",ctypes.c_uint8),("a",ctypes.c_int16*4)]
x = ctypes.WinDLL("xinput1_4")
for i in range(8):
    g.press_button(vg.XUSB_BUTTON.XUSB_GAMEPAD_A); g.left_trigger(200); g.update(); time.sleep(.5)
    s=[S() for _ in range(4)]; say([ (x.XInputGetState(k,ctypes.byref(s[k])), s[k].b, s[k].lt) for k in range(4)])
if "unreg" in mode: g.unregister_notification(); say("unregistered")
if "del" in mode: del g; say("deleted")
say("exiting")
if "hard" in mode: os._exit(0)
