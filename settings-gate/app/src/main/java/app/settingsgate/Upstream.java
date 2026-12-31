package app.settingsgate;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Asks one DNS server for the site filter. An answer too big for one UDP packet comes back cut off
 * and marked so, and whoever asked then asks again over TCP, which the filter doesn't carry. So the
 * filter does that itself (2.14.1) and hands the whole answer back. No Android in here, for the
 * unit tests; {@link Guard} keeps the sockets outside the VPN.
 */
final class Upstream {
    /** The largest answer Android's own resolver takes over UDP. */
    static final int MAX_ANSWER = 8192;

    interface Guard {
        void protect(DatagramSocket s);

        void protect(Socket s);
    }

    private Upstream() {}

    /** The server's answer, whole if at all possible. Throws if it doesn't answer. */
    static byte[] ask(byte[] query, InetAddress server, int port, int timeoutMs, Guard guard) throws IOException {
        byte[] answer;
        try (DatagramSocket s = new DatagramSocket()) {
            guard.protect(s);
            s.setSoTimeout(timeoutMs);
            s.send(new DatagramPacket(query, query.length, server, port));
            DatagramPacket in = new DatagramPacket(new byte[MAX_ANSWER], MAX_ANSWER);
            s.receive(in);
            answer = new byte[in.getLength()];
            System.arraycopy(in.getData(), 0, answer, 0, answer.length);
        }
        if (!cutOff(answer)) return answer;
        try {
            byte[] whole = overTcp(query, server, port, timeoutMs, guard);
            return whole.length <= MAX_ANSWER ? whole : answer;
        } catch (IOException e) {
            return answer; // the short one is still better than none
        }
    }

    /** The TC bit: there was more than fitted. */
    static boolean cutOff(byte[] answer) {
        return answer.length > 2 && (answer[2] & 0x02) != 0;
    }

    private static byte[] overTcp(byte[] query, InetAddress server, int port, int timeoutMs, Guard guard) throws IOException {
        try (Socket s = new Socket()) {
            s.bind(null); // there's nothing to protect before it has a file descriptor
            guard.protect(s);
            s.setSoTimeout(timeoutMs);
            s.connect(new InetSocketAddress(server, port), timeoutMs);
            byte[] framed = new byte[query.length + 2];
            Dns.put16(framed, 0, query.length);
            System.arraycopy(query, 0, framed, 2, query.length);
            OutputStream out = s.getOutputStream();
            out.write(framed);
            out.flush();
            DataInputStream in = new DataInputStream(s.getInputStream());
            byte[] answer = new byte[in.readUnsignedShort()];
            in.readFully(answer);
            return answer;
        }
    }
}
