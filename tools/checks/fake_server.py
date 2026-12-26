"""The real PC helper with a fixed PIN and printing instead of real input, for run.sh."""
import pathlib
import sys

sys.dont_write_bytecode = True
sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[2] / "server"))
import padlink_server as p


class Pad(p.TestPad):
    def __init__(self, kind, on_rumble):
        super().__init__(kind, on_rumble)
        on_rumble(10, 180)


server = p.Server(654321, Pad, mouse=p.TestMouse(), keys=p.TestKeys())
while True:
    server.step()
