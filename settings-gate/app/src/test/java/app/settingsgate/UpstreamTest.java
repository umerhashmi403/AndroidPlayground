package app.settingsgate;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.Arrays;

import org.junit.Test;

/** 2.14.1: the site filter asks a DNS server, and again over TCP when the answer was cut off. */
public class UpstreamTest {
    private static final byte[] QUERY = {0x12, 0x34, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 1, 'a', 0, 0, 16, 0, 1};
    private static int protectedSockets;
    private static final Upstream.Guard GUARD = new Upstream.Guard() {
        @Override
        public void protect(DatagramSocket s) {
            protectedSockets++;
        }

        @Override
        public void protect(Socket s) {
            assertTrue("a socket can only be protected once it's bound", s.isBound() && !s.isConnected());
            protectedSockets++;
        }
    };

    private static byte[] answer(int length, boolean cutOff) {
        byte[] a = new byte[length];
        Arrays.fill(a, (byte) 7);
        a[0] = 0x12;
        a[1] = 0x34;
        a[2] = (byte) (cutOff ? 0x83 : 0x81);
        return a;
    }

    /** One lookup against a server that answers {@code udp} over UDP and, if not null, {@code tcp} over TCP. */
    private static byte[] ask(byte[] udp, byte[] tcp) throws Exception {
        InetAddress local = InetAddress.getByName("127.0.0.1");
        protectedSockets = 0;
        try (DatagramSocket d = new DatagramSocket(0, local);
                ServerSocket t = tcp == null ? null : new ServerSocket(d.getLocalPort(), 1, local)) {
            Thread server = new Thread(() -> {
                try {
                    DatagramPacket in = new DatagramPacket(new byte[512], 512);
                    d.receive(in);
                    if (udp == null) return;
                    d.send(new DatagramPacket(udp, udp.length, in.getSocketAddress()));
                    if (t == null) return;
                    try (Socket s = t.accept()) {
                        DataInputStream q = new DataInputStream(s.getInputStream());
                        byte[] got = new byte[q.readUnsignedShort()];
                        q.readFully(got);
                        assertArrayEquals(QUERY, got);
                        byte[] head = {(byte) (tcp.length >> 8), (byte) tcp.length};
                        s.getOutputStream().write(head);
                        s.getOutputStream().write(tcp);
                        s.getOutputStream().flush();
                    }
                } catch (IOException ignored) {
                }
            });
            server.setDaemon(true);
            server.start();
            return Upstream.ask(QUERY, local, d.getLocalPort(), 1000, GUARD);
        }
    }

    @Test
    public void anOrdinaryAnswerComesStraightBack() throws Exception {
        assertArrayEquals(answer(120, false), ask(answer(120, false), null));
        assertEquals(1, protectedSockets);
    }

    @Test
    public void aCutOffAnswerIsFetchedWhole() throws Exception {
        assertArrayEquals(answer(3000, false), ask(answer(40, true), answer(3000, false)));
        assertEquals(2, protectedSockets);
    }

    @Test
    public void theShortAnswerIsKeptWhenTcpFailsOrIsTooBig() throws Exception {
        assertArrayEquals(answer(40, true), ask(answer(40, true), null));
        assertArrayEquals(answer(40, true), ask(answer(40, true), answer(Upstream.MAX_ANSWER + 1, false)));
    }

    @Test(expected = SocketTimeoutException.class)
    public void noAnswerIsAnError() throws Exception {
        ask(null, null);
    }
}
