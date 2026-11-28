package com.mobibox.app;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Pencarian router MikroTik di jaringan lokal lewat MNDP (UDP 5678) — tab "Neighbors". */
public class Mndp {

    public static List<Map<String, String>> discover(int ms) throws IOException {
        Map<String, Map<String, String>> found = new LinkedHashMap<>();
        DatagramSocket s = new DatagramSocket(null);
        try {
            s.setReuseAddress(true);
            s.setBroadcast(true);
            try {
                s.bind(new InetSocketAddress(5678));
            } catch (IOException e) {
                s.bind(new InetSocketAddress(0));
            }
            s.setSoTimeout(400);
            byte[] req = new byte[4];
            InetAddress bc = InetAddress.getByName("255.255.255.255");
            long end = System.currentTimeMillis() + ms;
            long nextSend = 0;
            byte[] buf = new byte[2048];
            while (System.currentTimeMillis() < end) {
                if (System.currentTimeMillis() >= nextSend) {
                    s.send(new DatagramPacket(req, req.length, bc, 5678));
                    nextSend = System.currentTimeMillis() + 1500;
                }
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                try {
                    s.receive(p);
                } catch (SocketTimeoutException e) {
                    continue;
                }
                Map<String, String> m = parse(p.getData(), p.getLength());
                if (m == null) continue;
                if (!m.containsKey("ip") && p.getAddress() != null) m.put("ip", p.getAddress().getHostAddress());
                String key = m.containsKey("mac") ? m.get("mac") : m.get("ip");
                found.put(key, m);
            }
        } finally {
            s.close();
        }
        return new ArrayList<>(found.values());
    }

    static Map<String, String> parse(byte[] d, int len) {
        if (len <= 4) return null;
        Map<String, String> m = new LinkedHashMap<>();
        int off = 4;
        while (off + 4 <= len) {
            int type = ((d[off] & 0xff) << 8) | (d[off + 1] & 0xff);
            int l = ((d[off + 2] & 0xff) << 8) | (d[off + 3] & 0xff);
            off += 4;
            if (off + l > len) break;
            switch (type) {
                case 1:
                    if (l == 6) {
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < 6; i++) {
                            if (i > 0) sb.append(':');
                            sb.append(String.format("%02X", d[off + i] & 0xff));
                        }
                        m.put("mac", sb.toString());
                    }
                    break;
                case 5: m.put("identity", str(d, off, l)); break;
                case 7: m.put("version", str(d, off, l)); break;
                case 8: m.put("platform", str(d, off, l)); break;
                case 10:
                    if (l == 4) {
                        long sec = (d[off] & 0xffL) | ((d[off + 1] & 0xffL) << 8) | ((d[off + 2] & 0xffL) << 16) | ((d[off + 3] & 0xffL) << 24);
                        m.put("uptime", uptime(sec));
                    }
                    break;
                case 12: m.put("board", str(d, off, l)); break;
                case 16: m.put("iface", str(d, off, l)); break;
                case 17:
                    if (l == 4) m.put("ip", (d[off] & 0xff) + "." + (d[off + 1] & 0xff) + "." + (d[off + 2] & 0xff) + "." + (d[off + 3] & 0xff));
                    break;
                default: break;
            }
            off += l;
        }
        return m.isEmpty() ? null : m;
    }

    private static String str(byte[] d, int off, int l) { return new String(d, off, l, StandardCharsets.UTF_8); }

    static String uptime(long s) {
        long w = s / 604800, dd = s % 604800 / 86400, h = s % 86400 / 3600, mi = s % 3600 / 60;
        StringBuilder sb = new StringBuilder();
        if (w > 0) sb.append(w).append('w');
        if (dd > 0) sb.append(dd).append('d');
        if (h > 0) sb.append(h).append('h');
        sb.append(mi).append('m');
        return sb.toString();
    }
}
