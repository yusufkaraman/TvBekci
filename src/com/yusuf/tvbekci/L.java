package com.yusuf.tvbekci;

import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;

/** Bellekte son 1500 satir + diskte 2 x 512 KB donen log. */
final class L {
    private static final int MAX = 1500;
    private static final long FILE_MAX = 512 * 1024;
    private static final ArrayDeque<String> ring = new ArrayDeque<String>();
    private static final SimpleDateFormat F = new SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US);
    private static long seq;
    private static File file;
    private static Writer out;

    static synchronized void init(File dir) {
        if (file != null) return;
        file = new File(dir, "tvbekci.log");
        open();
    }
    private static void open() {
        try { out = new OutputStreamWriter(new FileOutputStream(file, true), "UTF-8"); }
        catch (IOException e) { out = null; }
    }
    static void d(String tag, String m) { add('D', tag, m); }
    static void i(String tag, String m) { add('I', tag, m); }
    static void w(String tag, String m) { add('W', tag, m); }
    static void e(String tag, String m, Throwable t) { add('E', tag, m + (t == null ? "" : " -> " + t)); }

    private static synchronized void add(char lvl, String tag, String m) {
        String line = F.format(new Date()) + " " + lvl + "/" + tag + ": " + m.replace('\n', ' ');
        ring.add(line); seq++;
        if (ring.size() > MAX) ring.poll();
        if (out == null) return;
        try {
            out.write(line); out.write('\n'); out.flush();
            if (file.length() > FILE_MAX) {
                out.close();
                File old = new File(file.getPath() + ".1");
                old.delete(); file.renameTo(old); open();
            }
        } catch (IOException e) { out = null; }
    }
    static synchronized long seq() { return seq; }

    /** from'dan sonraki satirlar. */
    static synchronized List<String> since(long from) {
        List<String> all = new ArrayList<String>(ring);
        long first = seq - all.size();
        int s = (int) Math.max(0, Math.min(all.size(), from - first));
        return from > seq ? all : new ArrayList<String>(all.subList(s, all.size()));
    }
    static synchronized String dump() {
        StringBuilder b = new StringBuilder();
        if (file != null) { read(new File(file.getPath() + ".1"), b); read(file, b); }
        if (b.length() == 0) for (String s : ring) b.append(s).append('\n');
        return b.toString();
    }
    private static void read(File f, StringBuilder b) {
        if (!f.exists()) return;
        try {
            Reader r = new InputStreamReader(new FileInputStream(f), "UTF-8");
            try { char[] c = new char[8192]; int n; while ((n = r.read(c)) > 0) b.append(c, 0, n); }
            finally { r.close(); }
        } catch (IOException ignored) { }
    }
}
