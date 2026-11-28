package com.mobibox.app;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Klien protokol RouterOS API (port 8728) — bekerja di RouterOS v6 dan v7.
 * Tidak bergantung pada Android, sehingga bisa diuji dengan JDK biasa.
 */
public class RosApi implements Closeable {

    /** Error dari router (!trap) — koneksi tetap sehat. */
    public static class TrapException extends IOException {
        public TrapException(String m) { super(m); }
    }

    public static class Result {
        public final List<Map<String, String>> re = new ArrayList<>();
        public Map<String, String> done = new LinkedHashMap<>();
    }

    private final Socket sock;
    private final InputStream in;
    private final OutputStream out;
    private volatile boolean closed = false;

    public RosApi(String host, int port, int connectTimeoutMs, int readTimeoutMs) throws IOException {
        sock = new Socket();
        sock.connect(new InetSocketAddress(host, port), connectTimeoutMs);
        sock.setSoTimeout(readTimeoutMs);
        sock.setTcpNoDelay(true);
        in = new BufferedInputStream(sock.getInputStream());
        out = new BufferedOutputStream(sock.getOutputStream());
    }

    public boolean isClosed() { return closed || sock.isClosed(); }

    /** Login: format baru (6.43+) lalu fallback ke challenge MD5 (versi lama). */
    public void login(String user, String pass) throws IOException {
        Result r;
        try {
            r = exec(new String[]{"/login", "=name=" + user, "=password=" + pass});
        } catch (TrapException e) {
            throw new TrapException("Login gagal: " + e.getMessage());
        }
        String ret = r.done.get("ret");
        if (ret != null && ret.length() == 32) {
            try {
                MessageDigest md = MessageDigest.getInstance("MD5");
                md.update((byte) 0);
                md.update(pass.getBytes(StandardCharsets.UTF_8));
                md.update(hexToBytes(ret));
                exec(new String[]{"/login", "=name=" + user, "=response=00" + toHex(md.digest())});
            } catch (java.security.NoSuchAlgorithmException e) {
                throw new IOException("MD5 tidak tersedia");
            } catch (TrapException e) {
                throw new TrapException("Login gagal: " + e.getMessage());
            }
        }
    }

    public synchronized Result exec(String[] words) throws IOException {
        if (isClosed()) throw new IOException("koneksi tertutup");
        try {
            for (String w : words) writeWord(w);
            writeWord("");
            out.flush();
            Result res = new Result();
            String trap = null;
            while (true) {
                List<String> s = readSentence();
                if (s.isEmpty()) continue;
                String type = s.get(0);
                switch (type) {
                    case "!re":
                        res.re.add(attrs(s));
                        break;
                    case "!trap": {
                        Map<String, String> a = attrs(s);
                        if (trap == null) trap = a.containsKey("message") ? a.get("message") : "error";
                        break;
                    }
                    case "!done":
                        res.done = attrs(s);
                        if (trap != null) throw new TrapException(trap);
                        return res;
                    case "!fatal":
                        close();
                        throw new IOException("fatal: " + (s.size() > 1 ? s.get(1) : ""));
                    default:
                        // !empty (v7.18+) dan lainnya diabaikan
                        break;
                }
            }
        } catch (TrapException e) {
            throw e;
        } catch (IOException e) {
            close();
            throw e;
        }
    }

    static Map<String, String> attrs(List<String> s) {
        Map<String, String> m = new LinkedHashMap<>();
        for (int i = 1; i < s.size(); i++) {
            String w = s.get(i);
            if (w.startsWith("=")) {
                int idx = w.indexOf('=', 1);
                if (idx < 0) m.put(w.substring(1), "");
                else m.put(w.substring(1, idx), w.substring(idx + 1));
            }
        }
        return m;
    }

    private List<String> readSentence() throws IOException {
        List<String> s = new ArrayList<>();
        while (true) {
            String w = readWord();
            if (w.isEmpty()) return s;
            s.add(w);
        }
    }

    private void writeWord(String w) throws IOException {
        byte[] b = w.getBytes(StandardCharsets.UTF_8);
        out.write(encodeLength(b.length));
        out.write(b);
    }

    private String readWord() throws IOException {
        int len = decodeLength(in);
        if (len == 0) return "";
        byte[] b = new byte[len];
        int off = 0;
        while (off < len) {
            int n = in.read(b, off, len - off);
            if (n < 0) throw new EOFException("koneksi diputus router");
            off += n;
        }
        return new String(b, StandardCharsets.UTF_8);
    }

    static byte[] encodeLength(int len) {
        if (len < 0x80) return new byte[]{(byte) len};
        if (len < 0x4000) { len |= 0x8000; return new byte[]{(byte) (len >> 8), (byte) len}; }
        if (len < 0x200000) { len |= 0xC00000; return new byte[]{(byte) (len >> 16), (byte) (len >> 8), (byte) len}; }
        if (len < 0x10000000) { len |= 0xE0000000; return new byte[]{(byte) (len >> 24), (byte) (len >> 16), (byte) (len >> 8), (byte) len}; }
        return new byte[]{(byte) 0xF0, (byte) (len >> 24), (byte) (len >> 16), (byte) (len >> 8), (byte) len};
    }

    static int decodeLength(InputStream in) throws IOException {
        int b = readByte(in);
        if ((b & 0x80) == 0x00) return b;
        if ((b & 0xC0) == 0x80) return ((b & 0x3F) << 8) | readByte(in);
        if ((b & 0xE0) == 0xC0) return ((b & 0x1F) << 16) | (readByte(in) << 8) | readByte(in);
        if ((b & 0xF0) == 0xE0) return ((b & 0x0F) << 24) | (readByte(in) << 16) | (readByte(in) << 8) | readByte(in);
        if (b == 0xF0) return (readByte(in) << 24) | (readByte(in) << 16) | (readByte(in) << 8) | readByte(in);
        throw new IOException("panjang kata tidak valid");
    }

    private static int readByte(InputStream in) throws IOException {
        int b = in.read();
        if (b < 0) throw new EOFException("koneksi diputus router");
        return b;
    }

    static byte[] hexToBytes(String s) {
        byte[] r = new byte[s.length() / 2];
        for (int i = 0; i < r.length; i++) r[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return r;
    }

    static String toHex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x & 0xff));
        return sb.toString();
    }

    @Override
    public void close() {
        closed = true;
        try { sock.close(); } catch (IOException ignored) { }
    }

    /** Untuk pengujian: tulis satu kalimat ke stream. */
    static void writeSentence(OutputStream o, String... words) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        for (String w : words) {
            byte[] b = w.getBytes(StandardCharsets.UTF_8);
            bo.write(encodeLength(b.length));
            bo.write(b);
        }
        bo.write(0);
        o.write(bo.toByteArray());
        o.flush();
    }
}
