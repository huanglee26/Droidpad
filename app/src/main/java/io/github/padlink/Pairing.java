package io.github.padlink;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.util.Arrays;
import java.util.List;

/** First contact with a PC: swaps one-time keys, sends the PIN encrypted, and gets a lasting secret back. */
final class Pairing {
    /** The message is written for the user. */
    static final class Problem extends Exception {
        Problem(String m) { super(m); }
    }

    /** Blocks for up to a few seconds. */
    static SavedPc run(String host, String pin, byte[] phoneId, String phoneName) throws Problem {
        try (DatagramSocket s = new DatagramSocket()) {
            InetAddress to = InetAddress.getByName(host);
            s.setSoTimeout(400);
            KeyPair mine = Secure.newKey();
            byte[] theirs = ask(s, to, Proto.packet(Proto.PAIR_KEY, Secure.publicBytes(mine)), Proto.PAIR_KEY, host);
            byte[] key = Secure.sharedKey(mine, theirs);
            byte[] inside = Secure.join(Secure.text(pin), phoneId, Secure.text(phoneName));
            byte[] sealed = Secure.seal(Secure.derive(Secure.text("phone"), key, "pin"), 0, inside, null);
            byte[] done = ask(s, to, Proto.packet(Proto.PAIR_PIN, sealed), Proto.PAIR_DONE, host);
            if (done[0] == Proto.BAD_PIN) throw new Problem("Wrong PIN. Check the one PadLink-PC shows now.");
            if (done[0] == Proto.LOCKED) throw new Problem("Too many wrong PINs. Try again in a minute.");
            ByteBuffer b = ByteBuffer.wrap(Secure.open(Secure.derive(Secure.text("pc"), key, "done"), 0,
                    Arrays.copyOfRange(done, 1, done.length), null));
            boolean guest = b.get() == 1;
            byte[] secret = new byte[32], id = new byte[8];
            b.get(secret).get(id);
            List<String> addresses = SavedPc.readAddresses(b);
            SavedPc pc = new SavedPc(id, secret, guest, "", addresses);
            return pc.seen(guest, SavedPc.readText(b), List.of(host));
        } catch (UnknownHostException e) {
            throw new Problem("Can't find that PC address.");
        } catch (IOException | GeneralSecurityException | RuntimeException e) {
            Link.log("Pairing failed: " + e);
            throw new Problem("Pairing didn't work. Try again.");
        }
    }

    /** Repeats the question, because either direction can get lost. Returns the answer without its header. */
    private static byte[] ask(DatagramSocket s, InetAddress to, byte[] question, int answer, String host)
            throws IOException, Problem {
        byte[] buf = new byte[512];
        for (int tries = 0; tries < 10; tries++) {
            try {
                s.send(new DatagramPacket(question, question.length, to, Proto.PORT));
                while (true) {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    s.receive(p);
                    if (Proto.otherVersion(buf, p.getLength())) throw new Problem("Get the newest PadLink-PC.exe for your PC.");
                    ByteBuffer b = Proto.read(buf, p.getLength());
                    if (b != null && b.get() == answer && p.getAddress().equals(to)) return Arrays.copyOfRange(buf, 4, p.getLength());
                }
            } catch (SocketTimeoutException again) {
                // ask once more
            } catch (IOException closed) {
                try { Thread.sleep(300); } catch (InterruptedException e) { throw new IOException(e); }
            }
        }
        throw new Problem(WifiLink.overTailscale(host) ? "No reply. Is Tailscale on, on both devices, and PadLink-PC open?"
                : "No reply. Open PadLink-PC on the PC and press W there to let phones in. Both must be on the same network.");
    }
}
