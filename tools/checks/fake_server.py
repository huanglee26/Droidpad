"""The real PC helper with a fixed PIN and printing instead of real input, for run.sh."""
import pathlib
import socket
import sys
import tempfile
import threading

sys.dont_write_bytecode = True
sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[2] / "server"))
import padlink_server as p


class Pad(p.TestPad):
    def __init__(self, kind, on_rumble):
        super().__init__(kind, on_rumble)
        on_rumble(10, 180)


server = p.Server(("654321", "222222"), p.Store(tempfile.mkdtemp()), Pad, mouse=p.TestMouse(), keys=p.TestKeys())
door = socket.create_server(("127.0.0.1", 47821))  # stands in for the Bluetooth channel


def bluetooth():
    while True:
        server.serve_stream(door.accept()[0], "Fake Bluetooth")


threading.Thread(target=bluetooth, daemon=True).start()
while True:
    server.step()
