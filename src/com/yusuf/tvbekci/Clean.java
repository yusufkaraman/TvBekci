package com.yusuf.tvbekci;

import java.util.*;
import java.util.regex.*;

/** Temizligin Android'den bagimsiz kismi. */
final class Clean {
    private static final String[] KEEP = {"android", "com.android.", "org.droidtv.", "com.tpvision.", "com.tpv.", "com.philips.", "com.mediatek.",
        "com.google.android.gms", "com.google.android.gsf", "com.google.android.webview", "com.google.android.tv.remote", "com.google.android.leanbacklauncher",
        "com.google.android.tvlauncher", "com.google.android.packageinstaller", "com.google.android.inputmethod", "com.google.android.ext."};
    static boolean valid(String p) { return p.matches("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z0-9_]+)+"); }
    static boolean guarded(String p) {
        for (String k : KEEP) if (k.endsWith(".") ? p.startsWith(k) : p.equals(k) || p.startsWith(k + ".")) return true;
        return false;
    }
    /** "Total PSS by process" bolumu; alt surecler (paket:surec) pakete eklenir. KB doner. */
    static Map<String, Integer> mem(String dump) {
        Map<String, Integer> r = new HashMap<String, Integer>();
        int s = dump.indexOf("PSS by process"); if (s < 0) return r;
        int e = dump.indexOf("PSS by OOM", s);
        Matcher m = Pattern.compile("([\\d,.]+)\\s*(?:kB|K): ([A-Za-z0-9_.]+)(?::\\S+)? \\(pid").matcher(e < 0 ? dump.substring(s) : dump.substring(s, e));
        while (m.find()) { int k = Integer.parseInt(m.group(1).replaceAll("[,.]", "")); Integer o = r.get(m.group(2)); r.put(m.group(2), k + (o == null ? 0 : o)); }
        return r;
    }
}
