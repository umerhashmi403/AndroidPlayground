package app.pavlokguard;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class ProtocolTest {
    private static final String KEY = "231d39c1d7cc1ab1aee224cd096db932", MAC = "54:48:E6:8F:80:A5";

    @Test public void beepPacket() {
        // The example on buttplug.io: 640 ms is code 0x18.
        assertArrayEquals(BtHome.hex("810c641818"), Beep.packet(1, 100, 640, 640));
        assertArrayEquals(BtHome.hex("850c641010"), Beep.packet(5, 100, 200, 200));
    }

    @Test public void timeCodesNeverGoDownAsTimesGoUp() {
        int last = -1;
        for (int ms = 0; ms <= 12000; ms += 10) {
            int c = Beep.timeCode(ms);
            assertTrue(ms + " ms", c >= last && c < 64);
            last = c;
        }
    }

    /** The worked example in the BTHome specification. */
    @Test public void decryptsTheSpecExample() throws Exception {
        byte[] pt = BtHome.ccmDecrypt(BtHome.hex(KEY), BtHome.hex("5448E68F80A5D2FC4100112233"),
                BtHome.hex("a47266c95f73"), BtHome.hex("78237214"));
        assertArrayEquals(BtHome.hex("02CA0903BF13"), pt);
    }

    /** Made with Python's cryptography package; longer than one AES block. */
    @Test public void decryptsMoreThanOneBlock() throws Exception {
        byte[] pt = BtHome.ccmDecrypt(BtHome.hex(KEY), BtHome.hex("5448E68F80A5D2FC4100112233"),
                BtHome.hex("a6b96dc9e465076b87d14fc15f8c5c92077b84ba"), BtHome.hex("f31a7718"));
        assertArrayEquals(BtHome.hex("000102030405060708090a0b0c0d0e0f10111213"), pt);
    }

    @Test public void encryptedPress() {
        BtHome.Press p = BtHome.parse(MAC, BtHome.hex("45e05d3db3c0bb050000008e06eeda"), KEY);
        assertTrue(p.encrypted && p.pressed);
        assertEquals(5, p.counter);
        assertEquals(100, p.battery);
        p = BtHome.parse(MAC, BtHome.hex("450166c2bd275f06000000d1c58d2f"), KEY);
        assertFalse(p.pressed);
    }

    @Test public void forgedPressIsRefused() {
        String good = "45e05d3db3c0bb050000008e06eeda";
        assertNull(BtHome.parse(MAC, BtHome.hex(good.replace("050000008e", "060000008e")), KEY));
        assertNull(BtHome.parse("54:48:E6:8F:80:A6", BtHome.hex(good), KEY));
        assertNull(BtHome.parse(MAC, BtHome.hex(good), "331d39c1d7cc1ab1aee224cd096db932"));
        assertNull(BtHome.parse(MAC, BtHome.hex(good), ""));
    }

    @Test public void plainPress() {
        BtHome.Press p = BtHome.parse(MAC, BtHome.hex("44002a01633a01"), "");
        assertTrue(p.pressed);
        assertFalse(p.encrypted);
        assertEquals(42, p.counter);
        assertEquals(99, p.battery);
    }

    @Test public void junkIsIgnored() {
        assertNull(BtHome.parse(MAC, new byte[0], ""));
        assertNull(BtHome.parse(MAC, BtHome.hex("20ff"), ""));
        assertNull(BtHome.parse(MAC, BtHome.hex("4100"), KEY));
        assertFalse(BtHome.parse(MAC, BtHome.hex("44ff01"), "").pressed);
    }
}
