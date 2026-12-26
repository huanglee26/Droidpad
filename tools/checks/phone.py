"""A phone in Python, for the checks. Pairs and talks exactly like the app."""
import hashlib
import pathlib
import secrets
import socket
import sys

sys.path.insert(0, str(pathlib.Path(__file__).resolve().parents[2] / "server"))
import padlink_server as p
from cryptography.hazmat.primitives.ciphers.aead import AESGCM


class Phone:
    def __init__(self, port=p.PORT, name="Test phone"):
        self.to, self.name, self.id = ("127.0.0.1", port), name.encode(), secrets.token_bytes(8)
        self.secret, self.channel, self.seq, self.last = None, None, 0, b""
        self.move()

    def move(self):
        """A new network: packets now come from somewhere else."""
        self.sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        self.sock.settimeout(1)

    def ask(self, kind, body):
        self.sock.sendto(p.HEAD + bytes([kind]) + body, self.to)
        want = {p.PAIR_KEY: p.PAIR_KEY, p.PAIR_PIN: p.PAIR_DONE, p.HELLO: p.WELCOME}[kind]
        while True:   # answers to earlier input can still be on their way
            data = self.sock.recv(512)
            if data[3] == want:
                return data[4:]

    def pair(self, pin):
        private, mine = p.new_key()
        theirs = self.ask(p.PAIR_KEY, mine)
        key = p.shared_key(private, theirs, mine, theirs)
        done = self.ask(p.PAIR_PIN, AESGCM(p.derive(b"phone", key, b"pin")).encrypt(
            bytes(12), pin.encode() + self.id + self.name, None))
        if done[0] == p.OK:
            plain = AESGCM(p.derive(b"pc", key, b"done")).decrypt(bytes(12), done[1:], None)
            self.guest, self.secret = plain[0], plain[1:33]
        return done[0]

    def hello(self):
        nonce = secrets.token_bytes(16)
        body = self.ask(p.HELLO, self.id + nonce + p.derive(nonce, self.secret, b"hello")[:16])
        if body[0] == p.OK:
            salt, sid = body[1:33], body[33:37]
            keys = [p.derive(salt, self.secret, x) for x in (b"to pc", b"to phone")]
            AESGCM(keys[1]).decrypt(bytes(12), body[37:], body[1:37])
            self.channel = p.Channel(*keys, sid)
        return body[0]

    def send(self, b=0, lt=0, rt=0, lx=0, ly=0, rx=0, ry=0, ps=0, mx=0, my=0, held=0, mods=0, keys=b""):
        self.seq += 1
        self.last = self.channel.seal(bytes([p.INPUT]) + p.BODY.pack(
            self.seq, b, lt, rt, lx, ly, rx, ry, ps, mx, my, 0, 0, held, mods, keys.ljust(6, b"\0")))
        self.sock.sendto(self.last, self.to)
