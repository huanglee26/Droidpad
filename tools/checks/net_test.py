"""Tries to break the network link: wrong PINs, replays, forged packets, guests, moving networks, restarts."""
import sys
import tempfile
import threading
import time

sys.dont_write_bytecode = True
from phone import Phone, p

PORT = 47990
events = []


class Pad:
    def __init__(self, kind, rumble): events.append("new pad")
    def apply(self, b, *rest): events.append(b)


class Mouse(p.NoMouse):
    def move(self, dx, dy): events.append(("mouse", dx, dy))


class Keys:
    def key(self, code, down): events.append(("key", code, down))


def run(folder):
    server = p.Server(("111111", "222222"), p.Store(folder), Pad, mouse=Mouse(), keys=Keys(), port=PORT, bind="127.0.0.1")

    def loop():
        while not server.quit:
            server.step()
        server.sock.close()
    threading.Thread(target=loop, daemon=True).start()
    return server


def settle(): time.sleep(0.12)


folder = tempfile.mkdtemp()
server = run(folder)
owner, guest = Phone(PORT, "Owner"), Phone(PORT, "Friend")
assert owner.pair("999999") == p.BAD_PIN
assert owner.pair("111111") == p.OK and not owner.guest
assert owner.hello() == p.OK
owner.send(b=1, mods=2, keys=b"\x04"); owner.send(b=1, mx=5, my=6); settle()
assert events[0] == "new pad" and 1 in events and ("key", 4, True) in events and ("mouse", 5, 6) in events, events

# replayed and forged packets do nothing
owner.send(b=8); settle(); count = len(events)
owner.sock.sendto(owner.last, owner.to)
bad = bytearray(owner.channel.seal(bytes([p.INPUT]) + bytes(p.BODY.size))); bad[-1] ^= 1
owner.sock.sendto(bytes(bad), owner.to)
owner.sock.sendto(p.HEAD + bytes([p.INPUT]) + bytes(p.BODY.size), owner.to)   # not encrypted at all
settle(); assert len(events) == count, events[count:]

# moving to another network keeps the controller, both mid-link and after a new greeting
pads = events.count("new pad")
owner.move(); owner.send(b=2); settle(); assert events[-1] == 2
assert owner.hello() == p.OK; owner.seq = 0; owner.send(b=4); settle()
assert 4 in events and events.count("new pad") == pads and len(server.sessions) == 1

# guests: controller only
assert guest.pair("222222") == p.OK and guest.guest and guest.hello() == p.OK
guest.send(b=16); count = len(events); guest.send(b=16, mx=50, my=50, mods=1, keys=b"\x05", held=1); settle()
assert not [e for e in events[count:] if isinstance(e, tuple)], events[count:]

# restart: the owner is remembered, the guest isn't
server.quit = True; time.sleep(0.2); server = run(folder)
assert owner.hello() == p.OK and guest.hello() == p.UNKNOWN
thief = Phone(PORT); thief.id, thief.secret = owner.id, bytes(32)
assert thief.hello() == p.UNKNOWN

# guessing PINs gets locked out, even with the right one
for _ in range(10):
    assert Phone(PORT).pair("000000") == p.BAD_PIN
assert Phone(PORT).pair("111111") == p.LOCKED
assert owner.hello() == p.OK   # paired phones aren't affected
server.forget_phones(); assert owner.hello() == p.UNKNOWN
print("Network checks passed")
