package com.yusuf.tvbekci;

import java.io.*;
import java.net.*;
import java.util.*;

/** Tus gonderimi: once Philips JointSpace (hizli), olmazsa ADB. */
final class Keys {
    private static final Map<String, String[]> MAP = new HashMap<String, String[]>();
    private static void k(String n, String philips, int code) { MAP.put(n, new String[]{philips, code < 0 ? null : "" + code}); }
    static {
        k("up", "CursorUp", 19); k("down", "CursorDown", 20); k("left", "CursorLeft", 21); k("right", "CursorRight", 22);
        k("ok", "Confirm", 23); k("back", "Back", 4); k("home", "Home", 3); k("menu", "Options", 82);
        k("volup", "VolumeUp", 24); k("voldown", "VolumeDown", 25); k("mute", "Mute", 164); k("power", "Standby", 26);
        k("source", "Source", 178); k("play", "PlayPause", 85); k("stop", "Stop", 86); k("ff", "FastForward", 90); k("rew", "Rewind", 89);
        k("chup", "ChannelStepUp", 166); k("chdown", "ChannelStepDown", 167); k("ambilight", "AmbilightOnOff", -1);
        for (int i = 0; i < 10; i++) k("" + i, "Digit" + i, 7 + i);
    }
    private final Adb adb; private final String base0;
    private String base; private long retryAt;
    volatile String path = "henüz denenmedi";

    Keys(Adb adb, String philipsBase) { this.adb = adb; base0 = philipsBase; }

    synchronized String press(String name) {
        String[] v = MAP.get(name);
        if (v == null) return "bilinmeyen tuş";
        long t = System.currentTimeMillis();
        if (philips(v[0])) { path = "Philips API"; L.d("TUS", name + " philips " + (System.currentTimeMillis() - t) + " ms"); return null; }
        if (v[1] == null) return "bu tuş yalnızca Philips API ile çalışır";
        try { adb.shell("input keyevent " + v[1], 8000); path = "ADB"; return null; }
        catch (Exception e) { path = "yok"; return "Philips API ve ADB yanıt vermedi (" + adb.state + ")"; }
    }
    private boolean philips(String key) {
        if (base == null) {
            if (System.currentTimeMillis() < retryAt) return false;
            for (String v : new String[]{"/6", "/5", "/1"})
                if (post(base0 + v + "/input/key", key)) { base = base0 + v; L.i("TUS", "Philips API bulundu: " + base); return true; }
            retryAt = System.currentTimeMillis() + 60000;
            L.w("TUS", "Philips API yok, ADB kullanilacak (60 sn sonra yeniden denenir)");
            return false;
        }
        if (post(base + "/input/key", key)) return true;
        base = null; return false;
    }
    private static boolean post(String url, String key) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection(Proxy.NO_PROXY);
            c.setConnectTimeout(800); c.setReadTimeout(2000); c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            c.getOutputStream().write(("{\"key\":\"" + key + "\"}").getBytes("UTF-8"));
            int s = c.getResponseCode();
            if (s != 200) L.d("TUS", url + " HTTP " + s);
            return s == 200;
        } catch (IOException e) { L.d("TUS", url + " " + e); return false; }
        finally { if (c != null) c.disconnect(); }
    }
}
