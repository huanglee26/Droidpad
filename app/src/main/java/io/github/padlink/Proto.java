package io.github.padlink;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** UDP packets shared with server/padlink_server.py. Little-endian, "PL", version, type, body. */
final class Proto {
    static final int PORT = 47820, VERSION = 4;
    static final int INPUT = 1, FIND = 2, FOUND = 3, RUMBLE = 4, ACK = 5, BYE = 6;
    static final int OK = 0, BAD_PIN = 1, FULL = 2, NO_DRIVER = 3, OTHER_VERSION = 4;

    static byte[] input(PadState s, int pin, int seq, boolean playStation) {
        ByteBuffer b = head(INPUT, 51);
        b.putInt(pin).putInt(seq).putInt(s.buttons).put((byte) s.lt).put((byte) s.rt);
        b.putShort((short) s.lx).putShort((short) s.ly).putShort((short) s.rx).putShort((short) s.ry);
        b.put((byte) (playStation ? 1 : 0));
        b.putInt(s.mx).putInt(s.my).putInt(s.wheel).putInt(s.pan).put((byte) s.mouse);
        b.put((byte) s.mods);
        for (int i = 0; i < 48; i += 8) b.put((byte) (s.keys >> i));
        return b.array();
    }

    static byte[] simple(int type) { return head(type, 4).array(); }

    static byte[] bye(int pin) { return head(BYE, 8).putInt(pin).array(); }

    static boolean otherVersion(byte[] data, int len) {
        return len >= 4 && data[0] == 'P' && data[1] == 'L' && data[2] != VERSION;
    }

    static ByteBuffer read(byte[] data, int len) {
        if (len < 4 || data[0] != 'P' || data[1] != 'L' || data[2] != VERSION) return null;
        ByteBuffer b = ByteBuffer.wrap(data, 0, len).order(ByteOrder.LITTLE_ENDIAN);
        b.position(3);
        return b;
    }

    private static ByteBuffer head(int type, int size) {
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN)
                .put((byte) 'P').put((byte) 'L').put((byte) VERSION).put((byte) type);
    }
}
