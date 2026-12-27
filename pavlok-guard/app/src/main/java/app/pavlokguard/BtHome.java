package app.pavlokguard;

import java.io.ByteArrayOutputStream;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;

/**
 * Reads button presses from BTHome v2 adverts (https://bthome.io/format/), the format Shelly BLU buttons send.
 * With a key set, the advert is AES-CCM encrypted and carries a counter that only goes up, so a recording of an
 * old press can't be played back.
 */
final class BtHome {
    static final String UUID16 = "0000fcd2-0000-1000-8000-00805f9b34fb";

    static final class Press {
        boolean encrypted, pressed;
        /** Encrypted: the replay counter. Plain: the packet id (0-255), or -1. */
        long counter = -1;
        int battery = -1;
    }

    private BtHome() {}

    /** Returns null when the advert isn't BTHome v2, or it's encrypted and the key is missing or wrong. */
    static Press parse(String mac, byte[] d, String keyHex) {
        if (d == null || d.length < 2 || ((d[0] >> 5) & 7) != 2) return null;
        Press p = new Press();
        p.encrypted = (d[0] & 1) != 0;
        byte[] body = Arrays.copyOfRange(d, 1, d.length);
        if (p.encrypted) {
            byte[] key = hex(keyHex);
            if (key == null || key.length != 16 || body.length < 8) return null;
            int n = body.length - 8;
            byte[] counter = Arrays.copyOfRange(body, n, n + 4);
            ByteArrayOutputStream nonce = new ByteArrayOutputStream(13);
            byte[] m = hex(mac.replace(":", ""));
            if (m == null || m.length != 6) return null;
            nonce.write(m, 0, 6);
            nonce.write(0xd2);
            nonce.write(0xfc);
            nonce.write(d[0]);
            nonce.write(counter, 0, 4);
            try {
                body = ccmDecrypt(key, nonce.toByteArray(), Arrays.copyOf(body, n),
                        Arrays.copyOfRange(body, n + 4, n + 8));
            } catch (GeneralSecurityException e) {
                return null;
            }
            if (body == null) return null;
            p.counter = (counter[0] & 0xffL) | (counter[1] & 0xffL) << 8 | (counter[2] & 0xffL) << 16
                    | (counter[3] & 0xffL) << 24;
        }
        for (int i = 0; i < body.length; ) {
            int id = body[i++] & 0xff;
            int len = length(id);
            if (len == 0 || i + len > body.length) break;
            int v = body[i] & 0xff;
            if (id == 0x00 && !p.encrypted) p.counter = v;
            else if (id == 0x01) p.battery = v;
            else if (id == 0x3a && v != 0) p.pressed = true;
            i += len;
        }
        return p;
    }

    /** Sizes of the fields that can come before or with a button event. Fields are sorted, so 0 (stop) is safe. */
    private static int length(int id) {
        if (id == 0x00 || id == 0x01 || id == 0x09 || id == 0x3a) return 1;
        if (id >= 0x0f && id <= 0x11 || id >= 0x15 && id <= 0x2f) return 1;
        if (id == 0x02 || id == 0x03 || id == 0x06 || id == 0x07 || id == 0x08 || id == 0x0c || id == 0x0d
                || id == 0x0e || id == 0x12 || id == 0x13 || id == 0x14 || id == 0x3c || id == 0xf0) return 2;
        if (id == 0x04 || id == 0x05 || id == 0x0a || id == 0x0b) return 3;
        return 0;
    }

    /** AES-CCM with a 13-byte nonce, a 4-byte tag and no associated data. Null when the tag doesn't match. */
    static byte[] ccmDecrypt(byte[] key, byte[] nonce, byte[] ct, byte[] tag) throws GeneralSecurityException {
        Cipher aes = Cipher.getInstance("AES/ECB/NoPadding");
        aes.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"));
        byte[] ctr = new byte[16];
        ctr[0] = 1; // L - 1, L = 15 - 13
        System.arraycopy(nonce, 0, ctr, 1, 13);
        byte[] s0 = aes.doFinal(ctr);
        byte[] pt = new byte[ct.length];
        for (int i = 0; i < ct.length; i++) {
            if (i % 16 == 0) ctr[15]++;
            pt[i] = (byte) (ct[i] ^ aes.doFinal(ctr)[i % 16]);
        }
        byte[] b = new byte[16];
        b[0] = (byte) (((4 - 2) / 2) << 3 | 1);
        System.arraycopy(nonce, 0, b, 1, 13);
        b[14] = (byte) (pt.length >> 8);
        b[15] = (byte) pt.length;
        byte[] x = aes.doFinal(b);
        for (int off = 0; off < pt.length; off += 16) {
            for (int i = 0; i < 16 && off + i < pt.length; i++) x[i] ^= pt[off + i];
            x = aes.doFinal(x);
        }
        byte[] want = new byte[4];
        for (int i = 0; i < 4; i++) want[i] = (byte) (x[i] ^ s0[i]);
        return MessageDigest.isEqual(want, tag) ? pt : null;
    }

    static byte[] hex(String s) {
        if (s == null) return null;
        s = s.replaceAll("[\\s:]", "");
        if (s.length() % 2 != 0 || !s.matches("[0-9a-fA-F]*")) return null;
        byte[] out = new byte[s.length() / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return out;
    }
}
