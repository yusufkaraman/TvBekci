package com.yusuf.tvbekci;

import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;

/** Telefon arayuzunu sunan minik HTTP sunucusu. Yalniz yerel ag + PIN. */
final class Web extends Thread {
    interface Api { String call(String path, String body) throws Exception; String upload(InputStream in, long len) throws Exception; }
    private final int port; private final String pin; private final byte[] page; private final Api api;
    private final ExecutorService pool = new ThreadPoolExecutor(1, 8, 30, TimeUnit.SECONDS,
            new SynchronousQueue<Runnable>(), new ThreadPoolExecutor.AbortPolicy());
    private volatile ServerSocket ss; private volatile boolean stop;
    private int bad; private long lockedUntil;

    Web(int port, String pin, byte[] page, Api api) { super("web"); this.port = port; this.pin = pin; this.page = page; this.api = api; }

    @Override public void run() {
        while (!stop) {
            try {
                ss = new ServerSocket(); ss.setReuseAddress(true); ss.bind(new InetSocketAddress(port));
                L.i("WEB", "dinliyor: " + port);
                while (!stop) {
                    final Socket s = ss.accept();
                    s.setSoTimeout(10000);
                    try { pool.execute(new Runnable() { public void run() { serve(s); } }); }
                    catch (RejectedExecutionException e) { s.close(); }
                }
            } catch (IOException e) {
                if (stop) return;
                L.e("WEB", "sunucu hatasi, 5 sn sonra tekrar", e);
                try { if (ss != null) ss.close(); Thread.sleep(5000); } catch (Exception ignored) { }
            }
        }
    }
    void shutdown() { stop = true; try { if (ss != null) ss.close(); } catch (IOException ignored) { } pool.shutdownNow(); }

    private void serve(Socket s) {
        try {
            InetAddress a = s.getInetAddress();
            if (!(a.isSiteLocalAddress() || a.isLoopbackAddress() || a.isLinkLocalAddress())) { L.w("WEB", "dis adres reddedildi " + a); return; }
            InputStream in = new BufferedInputStream(s.getInputStream());
            String line = line(in); if (line == null) return;
            String[] r = line.split(" "); if (r.length < 2) return;
            long len = 0; String p = ""; String h;
            while ((h = line(in)) != null && h.length() > 0) {
                String l = h.toLowerCase(Locale.US);
                if (l.startsWith("content-length:")) len = Long.parseLong(l.substring(15).trim());
                else if (l.startsWith("x-pin:")) p = h.substring(6).trim();
            }
            if (r[0].equals("GET") && r[1].equals("/")) { reply(s, 200, "text/html", page); return; }
            if (!r[0].equals("POST")) { text(s, 404, "yok"); return; }
            boolean up = r[1].equals("/install");
            if (len < 0 || len > (up ? 400L << 20 : 16384)) { text(s, 413, "çok büyük"); return; }
            byte[] b = new byte[up ? 0 : (int) len]; new DataInputStream(in).readFully(b); // APK govdesi PIN'den once okunmaz
            int g = gate(p, a);
            if (g != 200) { text(s, g, g == 429 ? "Çok fazla yanlış PIN, 1 dakika bekle" : "PIN yanlış"); return; }
            try {
                if (up) s.setSoTimeout(30000);
                String o = up ? api.upload(in, len) : api.call(r[1], new String(b, "UTF-8"));
                if (o == null) text(s, 404, "yok"); else text(s, 200, o);
            } catch (Exception e) { text(s, 500, "" + e.getMessage()); }
        } catch (Exception e) { L.d("WEB", "istek hatasi " + e); }
        finally { try { s.close(); } catch (IOException ignored) { } }
    }
    private synchronized int gate(String p, InetAddress a) {
        long now = System.currentTimeMillis();
        if (now < lockedUntil) return 429;
        if (pin.equals(p)) { bad = 0; return 200; }
        if (p.length() > 0) L.w("WEB", "yanlis PIN: " + a.getHostAddress());
        if (p.length() > 0 && ++bad >= 5) { bad = 0; lockedUntil = now + 60000; }
        return 401;
    }
    private static String line(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder(); int c;
        while ((c = in.read()) >= 0) { if (c == '\n') return b.toString(); if (c != '\r') b.append((char) c); if (b.length() > 8192) return null; }
        return null;
    }
    private static void text(Socket s, int c, String t) throws IOException { reply(s, c, "text/plain", t.getBytes("UTF-8")); }
    private static void reply(Socket s, int c, String type, byte[] b) throws IOException {
        OutputStream o = s.getOutputStream();
        o.write(("HTTP/1.1 " + c + " X\r\nContent-Type: " + type + "; charset=utf-8\r\nContent-Length: " + b.length
                + "\r\nCache-Control: no-store\r\nX-Frame-Options: DENY\r\nConnection: close\r\n\r\n").getBytes("UTF-8"));
        o.write(b); o.flush();
    }
}
