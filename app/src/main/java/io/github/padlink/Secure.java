package io.github.padlink;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECFieldFp;
import java.security.spec.ECGenParameterSpec;
import java.security.spec.ECParameterSpec;
import java.security.spec.ECPoint;
import java.security.spec.ECPublicKeySpec;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyAgreement;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** Encryption for the network link: P-256 key exchange, HKDF-SHA256 and AES-256-GCM. Same steps as the PC app. */
final class Secure {
    static byte[] random(int size) {
        byte[] b = new byte[size];
        new SecureRandom().nextBytes(b);
        return b;
    }

    static byte[] text(String s) { return s.getBytes(StandardCharsets.UTF_8); }

    static byte[] join(byte[]... parts) {
        int size = 0;
        for (byte[] p : parts) size += p.length;
        ByteBuffer b = ByteBuffer.allocate(size);
        for (byte[] p : parts) b.put(p);
        return b.array();
    }

    private static byte[] hmac(byte[] key, byte[] data) throws GeneralSecurityException {
        Mac m = Mac.getInstance("HmacSHA256");
        m.init(new SecretKeySpec(key, "HmacSHA256"));
        return m.doFinal(data);
    }

    static byte[] derive(byte[] salt, byte[] secret, String purpose) throws GeneralSecurityException {
        return hmac(hmac(salt, secret), join(text(purpose), new byte[]{1}));
    }

    static byte[] seal(byte[] key, long count, byte[] plain, byte[] also) throws GeneralSecurityException {
        return gcm(Cipher.ENCRYPT_MODE, key, count, plain, also);
    }

    /** Throws if anything was changed on the way. */
    static byte[] open(byte[] key, long count, byte[] sealed, byte[] also) throws GeneralSecurityException {
        return gcm(Cipher.DECRYPT_MODE, key, count, sealed, also);
    }

    private static byte[] gcm(int mode, byte[] key, long count, byte[] data, byte[] also) throws GeneralSecurityException {
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(mode, new SecretKeySpec(key, "AES"),
                new GCMParameterSpec(128, ByteBuffer.allocate(12).putInt(0).putLong(count).array()));
        if (also != null) c.updateAAD(also);
        return c.doFinal(data);
    }

    /** One-time key pair for pairing. */
    static KeyPair newKey() throws GeneralSecurityException {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"));
        return g.generateKeyPair();
    }

    static byte[] publicBytes(KeyPair k) {
        ECPoint p = ((ECPublicKey) k.getPublic()).getW();
        return join(new byte[]{4}, fixed(p.getAffineX()), fixed(p.getAffineY()));
    }

    private static byte[] fixed(BigInteger n) {
        byte[] b = n.toByteArray(), out = new byte[32];
        int from = Math.max(0, b.length - 32), size = b.length - from;
        System.arraycopy(b, from, out, 32 - size, size);
        return out;
    }

    static byte[] sharedKey(KeyPair mine, byte[] theirs) throws GeneralSecurityException {
        if (theirs.length != 65 || theirs[0] != 4) throw new GeneralSecurityException("bad key");
        ECParameterSpec curve = ((ECPublicKey) mine.getPublic()).getParams();
        BigInteger x = new BigInteger(1, Arrays.copyOfRange(theirs, 1, 33)), y = new BigInteger(1, Arrays.copyOfRange(theirs, 33, 65));
        BigInteger p = ((ECFieldFp) curve.getCurve().getField()).getP();
        BigInteger right = x.pow(3).add(curve.getCurve().getA().multiply(x)).add(curve.getCurve().getB()).mod(p);
        if (x.compareTo(p) >= 0 || y.compareTo(p) >= 0 || !y.multiply(y).mod(p).equals(right))
            throw new GeneralSecurityException("not on the curve");
        KeyAgreement a = KeyAgreement.getInstance("ECDH");
        a.init(mine.getPrivate());
        a.doPhase(KeyFactory.getInstance("EC").generatePublic(new ECPublicKeySpec(new ECPoint(x, y), curve)), true);
        byte[] salt = MessageDigest.getInstance("SHA-256").digest(join(publicBytes(mine), theirs));
        return derive(salt, a.generateSecret(), "pair");
    }

    /** An open link. Counters stop old packets from being replayed. */
    static final class Channel {
        private final byte[] toPc, toPhone, id;
        private long sent, received;

        Channel(byte[] toPc, byte[] toPhone, byte[] id) { this.toPc = toPc; this.toPhone = toPhone; this.id = id; }

        synchronized byte[] seal(byte[] plain) throws GeneralSecurityException {
            sent++;
            return Proto.packet(Proto.DATA, id, ByteBuffer.allocate(8).putLong(sent).array(),
                    Secure.seal(toPc, sent, plain, id));
        }

        /** body starts after the packet header. Null when it isn't for this link, or is forged, repeated or late. */
        byte[] open(byte[] body) {
            if (body.length < 29 || !Arrays.equals(id, Arrays.copyOf(body, 4))) return null;
            long count = ByteBuffer.wrap(body, 4, 8).getLong();
            if (count <= received) return null;
            try {
                byte[] plain = Secure.open(toPhone, count, Arrays.copyOfRange(body, 12, body.length), id);
                received = count;
                return plain;
            } catch (GeneralSecurityException forged) { return null; }
        }
    }
}
