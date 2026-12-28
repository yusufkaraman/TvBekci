package com.yusuf.tvbekci;

import android.util.Base64;
import java.io.*;
import java.math.BigInteger;
import java.net.*;
import java.nio.*;
import java.security.*;
import java.security.interfaces.*;
import java.security.spec.*;
import javax.crypto.Cipher;

/** Bagimliliksiz, tek baglantili ADB istemcisi. Root gerekmez. */
final class Adb {
    private static final int CNXN = 0x4e584e43, AUTH = 0x48545541, OPEN = 0x4e45504f,
            OKAY = 0x59414b4f, CLSE = 0x45534c43, WRTE = 0x45545257;
    private static final int MAX_DATA = 4096, MAX_OUT = 256 * 1024;
    private static final byte[] SHA1 = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14};

    private final String host; private final int port; private final File dir;
    private KeyPair key; private Socket sock; private DataInputStream in; private OutputStream out;
    private int nextId = 1, max = MAX_DATA;
    volatile String state = "bağlı değil";
    volatile boolean connected;

    Adb(String host, int port, File dir) { this.host = host; this.port = port; this.dir = dir; }

    private static final class Msg { int cmd, a, b; byte[] data; }

    synchronized void connect(int authWaitMs) throws Exception {
        if (connected) return;
        close();
        try {
            state = "bağlanıyor";
            if (key == null) key = loadKey();
            L.i("ADB", "baglaniyor " + host + ":" + port);
            sock = new Socket();
            sock.connect(new InetSocketAddress(host, port), 3000);
            sock.setTcpNoDelay(true); sock.setSoTimeout(10000);
            in = new DataInputStream(new BufferedInputStream(sock.getInputStream()));
            out = sock.getOutputStream();
            send(CNXN, 0x01000000, MAX_DATA, "host::\0".getBytes("UTF-8"));
            boolean signed = false;
            while (true) {
                Msg m = read();
                if (m.cmd == CNXN) {
                    connected = true; state = "bağlı"; max = Math.max(256, Math.min(MAX_DATA, m.b));
                    L.i("ADB", "baglandi: " + new String(m.data, "UTF-8").replace('\0', ' ').trim());
                    return;
                }
                if (m.cmd != AUTH || m.a != 1) continue;
                if (!signed) {
                    signed = true;
                    L.d("ADB", "imza gonderiliyor");
                    send(AUTH, 2, 0, sign(m.data));
                } else {
                    state = "TV ekranında izin bekliyor";
                    L.w("ADB", "TV ekraninda 'USB hata ayiklamaya izin ver' penceresini onayla");
                    sock.setSoTimeout(authWaitMs);
                    send(AUTH, 3, 0, (Base64.encodeToString(publicKey(), Base64.NO_WRAP) + " tvbekci@tv\0").getBytes("UTF-8"));
                }
            }
        } catch (Exception e) {
            close();
            state = e instanceof ConnectException ? "kapalı (TV'de ADB açık değil)"
                  : e instanceof SocketTimeoutException ? "zaman aşımı (izin verilmedi mi?)" : "hata: " + e.getMessage();
            L.e("ADB", "baglanti basarisiz, durum=" + state, e);
            throw e;
        }
    }

    /** TV uykudan donunce eski soket olmus olabilir: bir kez yeniden baglanip dener. */
    synchronized String shell(String cmd, int timeoutMs) throws Exception {
        boolean reused = connected;
        try { return run(cmd, timeoutMs); }
        catch (SocketTimeoutException e) { throw e; }
        catch (IOException e) { if (!reused) throw e; L.i("ADB", "yeniden baglaniliyor"); return run(cmd, timeoutMs); }
    }
    private String run(String cmd, int timeoutMs) throws Exception {
        if (!connected) connect(60000);
        String shown = cmd.startsWith("input text ") ? "input text ***" : cmd; // yazilan metin (sifre olabilir) loga girmez
        long t0 = System.currentTimeMillis(), end = t0 + timeoutMs;
        int id = nextId++;
        ByteArrayOutputStream res = new ByteArrayOutputStream();
        try {
            send(OPEN, id, 0, ("shell:" + cmd + "\0").getBytes("UTF-8"));
            while (true) {
                long left = end - System.currentTimeMillis();
                if (left <= 0) throw new SocketTimeoutException("komut suresi doldu");
                sock.setSoTimeout((int) left);
                Msg m = read();
                if (m.b != id) continue;
                if (m.cmd == WRTE) {
                    send(OKAY, id, m.a, new byte[0]);
                    if (res.size() < MAX_OUT) res.write(m.data);
                } else if (m.cmd == CLSE) {
                    if (m.a != 0) send(CLSE, id, m.a, new byte[0]);
                    break;
                }
            }
        } catch (Exception e) {
            close(); state = "koptu";
            L.e("ADB", "komut basarisiz: " + shown, e);
            throw e;
        }
        String s = res.toString("UTF-8");
        L.d("ADB", "$ " + shown + "  (" + (System.currentTimeMillis() - t0) + " ms, " + res.size() + " bayt)");
        return s;
    }

    /** adb push: sync protokoluyle dosya gonderir. */
    synchronized void push(File f, String remote) throws Exception {
        if (!connected) connect(60000);
        long t0 = System.currentTimeMillis(); int id = nextId++;
        InputStream src = new FileInputStream(f);
        try {
            sock.setSoTimeout(30000);
            send(OPEN, id, 0, "sync:\0".getBytes("UTF-8"));
            int peer = waitOkay(id);
            byte[] path = (remote + ",33188").getBytes("UTF-8"); // 0100644
            write(id, peer, sync("SEND", path.length, path, path.length));
            byte[] b = new byte[max - 8]; int n;
            while ((n = src.read(b)) > 0) write(id, peer, sync("DATA", n, b, n));
            send(WRTE, id, peer, sync("DONE", (int) (System.currentTimeMillis() / 1000), b, 0));
            ByteArrayOutputStream r = new ByteArrayOutputStream();
            while (r.size() < 8) {
                Msg m = read(); if (m.b != id) continue;
                if (m.cmd == WRTE) { r.write(m.data); send(OKAY, id, peer, new byte[0]); }
                else if (m.cmd == CLSE) throw new IOException("TV dosyayi kabul etmedi");
            }
            String s = r.toString("UTF-8");
            if (!s.startsWith("OKAY")) throw new IOException("dosya gonderilemedi: " + s.substring(8));
            send(CLSE, id, peer, new byte[0]);
            L.d("ADB", "push " + f.length() / 1024 + " KB (" + (System.currentTimeMillis() - t0) + " ms)");
        } catch (Exception e) { close(); state = "koptu"; L.e("ADB", "push basarisiz", e); throw e; }
        finally { src.close(); }
    }
    /** adb pull: ikili veriyi bozmadan alir (shell ciktisi satir sonlarini degistirir). */
    synchronized byte[] pull(String remote, int limit) throws Exception {
        if (!connected) connect(60000);
        int id = nextId++;
        try {
            sock.setSoTimeout(20000);
            send(OPEN, id, 0, "sync:\0".getBytes("UTF-8"));
            int peer = waitOkay(id);
            byte[] p = remote.getBytes("UTF-8");
            send(WRTE, id, peer, sync("RECV", p.length, p, p.length));
            ByteArrayOutputStream file = new ByteArrayOutputStream(), buf = new ByteArrayOutputStream();
            while (true) {
                Msg m = read(); if (m.b != id || m.cmd == OKAY) continue;
                if (m.cmd != WRTE) throw new IOException("TV aktarimi kesti");
                buf.write(m.data); send(OKAY, id, peer, new byte[0]);
                byte[] b = buf.toByteArray(); int o = 0; boolean done = false;
                while (b.length - o >= 8) {
                    String c = new String(b, o, 4, "UTF-8");
                    if (c.equals("DONE")) { done = true; break; }
                    int n = ByteBuffer.wrap(b, o + 4, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
                    if (n < 0 || n > 65536) throw new IOException("bozuk sync paketi");
                    if (b.length - o - 8 < n) break;
                    if (!c.equals("DATA")) throw new IOException("dosya alinamadi: " + new String(b, o + 8, n, "UTF-8"));
                    file.write(b, o + 8, n); o += 8 + n;
                    if (file.size() > limit) throw new IOException("dosya cok buyuk");
                }
                if (done) break;
                buf.reset(); buf.write(b, o, b.length - o);
            }
            send(CLSE, id, peer, new byte[0]);
            L.d("ADB", "pull " + remote + " " + file.size() / 1024 + " KB");
            return file.toByteArray();
        } catch (Exception e) { close(); state = "koptu"; L.e("ADB", "pull basarisiz", e); throw e; }
    }
    private static byte[] sync(String c, int v, byte[] d, int n) throws IOException {
        return ByteBuffer.allocate(8 + n).order(ByteOrder.LITTLE_ENDIAN).put(c.getBytes("UTF-8")).putInt(v).put(d, 0, n).array();
    }
    private void write(int id, int peer, byte[] d) throws IOException { send(WRTE, id, peer, d); waitOkay(id); }
    private int waitOkay(int id) throws IOException {
        while (true) {
            Msg m = read(); if (m.b != id) continue;
            if (m.cmd == OKAY) return m.a;
            throw new IOException("TV aktarimi kesti" + (m.cmd == WRTE ? ": " + new String(m.data, "UTF-8") : ""));
        }
    }

    synchronized void close() {
        connected = false; state = "bağlı değil";
        try { if (sock != null) sock.close(); } catch (IOException ignored) { }
        sock = null;
    }

    private void send(int cmd, int a, int b, byte[] d) throws IOException {
        int sum = 0; for (byte x : d) sum += x & 0xff;
        ByteBuffer h = ByteBuffer.allocate(24 + d.length).order(ByteOrder.LITTLE_ENDIAN);
        h.putInt(cmd).putInt(a).putInt(b).putInt(d.length).putInt(sum).putInt(~cmd).put(d);
        out.write(h.array()); out.flush();
    }
    private Msg read() throws IOException {
        byte[] h = new byte[24]; in.readFully(h);
        ByteBuffer b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
        Msg m = new Msg(); m.cmd = b.getInt(); m.a = b.getInt(); m.b = b.getInt();
        int len = b.getInt(); b.getInt();
        if (b.getInt() != ~m.cmd || len < 0 || len > 1 << 20) throw new IOException("bozuk ADB paketi");
        m.data = new byte[len]; in.readFully(m.data);
        return m;
    }

    private byte[] sign(byte[] token) throws Exception {
        Cipher c = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        c.init(Cipher.ENCRYPT_MODE, key.getPrivate());
        c.update(SHA1);
        return c.doFinal(token);
    }
    /** Android'in mincrypt acik anahtar bicimi. */
    private byte[] publicKey() {
        RSAPublicKey k = (RSAPublicKey) key.getPublic();
        BigInteger n = k.getModulus(), r32 = BigInteger.ONE.shiftLeft(32);
        ByteBuffer b = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(64).putInt(r32.subtract(n.modInverse(r32)).intValue());
        le(b, n); le(b, BigInteger.ONE.shiftLeft(4096).mod(n));
        b.putInt(k.getPublicExponent().intValue());
        return b.array();
    }
    private static void le(ByteBuffer b, BigInteger v) {
        for (int i = 0; i < 64; i++) b.putInt(v.shiftRight(32 * i).intValue());
    }
    private KeyPair loadKey() throws Exception {
        File f = new File(dir, "adbkey");
        KeyFactory kf = KeyFactory.getInstance("RSA");
        if (f.exists()) try {
            byte[] d = new byte[(int) f.length()];
            DataInputStream i = new DataInputStream(new FileInputStream(f));
            try { i.readFully(d); } finally { i.close(); }
            RSAPrivateCrtKey p = (RSAPrivateCrtKey) kf.generatePrivate(new PKCS8EncodedKeySpec(d));
            return new KeyPair(kf.generatePublic(new RSAPublicKeySpec(p.getModulus(), p.getPublicExponent())), p);
        } catch (Exception e) { L.e("ADB", "anahtar okunamadi, yenileniyor", e); }
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA"); g.initialize(2048);
        KeyPair k = g.generateKeyPair();
        FileOutputStream o = new FileOutputStream(f);
        try { o.write(k.getPrivate().getEncoded()); } finally { o.close(); }
        L.i("ADB", "yeni RSA anahtari uretildi");
        return k;
    }
}
