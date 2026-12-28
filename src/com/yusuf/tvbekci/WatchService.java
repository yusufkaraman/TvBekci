package com.yusuf.tvbekci;

import android.app.*;
import android.content.*;
import android.media.AudioManager;
import android.net.*;
import android.net.wifi.*;
import android.os.*;
import java.io.*;
import java.net.*;
import java.security.SecureRandom;
import java.util.*;

public class WatchService extends Service implements Web.Api {
    static final int PORT = 8080;
    static volatile WatchService self;

    private WifiManager wm; private ConnectivityManager cm; private WifiManager.WifiLock lock;
    private Web web; private Thread loop; private volatile boolean stop;
    Adb adb; private Apps apps; private Keys keys; String pin;
    private final Policy policy = new Policy();
    private final Object wake = new Object();
    private volatile boolean linkOk = true, netOk = true, ethernet;
    private volatile int drops, repairs, gwMs = -1; private volatile long downSince, lastOutage;
    private final long started = SystemClock.elapsedRealtime();
    private int lastBand = -1;
    private SharedPreferences sp; volatile String target; private long lastJoin = -1000000; private int joins;

    private final BroadcastReceiver events = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            String a = i.getAction();
            if (WifiManager.NETWORK_STATE_CHANGED_ACTION.equals(a)) {
                NetworkInfo n = i.getParcelableExtra(WifiManager.EXTRA_NETWORK_INFO);
                if (n != null) L.i("WIFI", "ag: " + n.getDetailedState() + (n.getReason() == null ? "" : " neden=" + n.getReason()));
                if (n != null && n.getState() == NetworkInfo.State.DISCONNECTED) kick();
            } else if (WifiManager.SUPPLICANT_STATE_CHANGED_ACTION.equals(a)) {
                int err = i.getIntExtra(WifiManager.EXTRA_SUPPLICANT_ERROR, 0);
                L.d("WIFI", "supplicant: " + i.getParcelableExtra(WifiManager.EXTRA_NEW_STATE) + (err == 0 ? "" : " HATA=" + err + (err == 1 ? " (kimlik dogrulama)" : "")));
            } else if (WifiManager.WIFI_STATE_CHANGED_ACTION.equals(a)) {
                L.i("WIFI", "radyo durumu: " + i.getIntExtra(WifiManager.EXTRA_WIFI_STATE, -1) + " (1=kapali 3=acik)");
            } else if (WifiManager.RSSI_CHANGED_ACTION.equals(a)) {
                int r = i.getIntExtra(WifiManager.EXTRA_NEW_RSSI, 0), band = r / 10;
                if (band != lastBand) { lastBand = band; L.d("WIFI", "sinyal " + r + " dBm"); }
            } else L.d("APP", a.substring(a.lastIndexOf('.') + 1));
        }
    };

    @Override public void onCreate() {
        super.onCreate();
        L.init(getFilesDir());
        L.i("APP", "servis basladi, " + Build.MODEL + " Android " + Build.VERSION.RELEASE + " " + Build.DISPLAY);
        wm = (WifiManager) getSystemService(WIFI_SERVICE);
        cm = (ConnectivityManager) getSystemService(CONNECTIVITY_SERVICE);
        // Wi-Fi guc tasarrufunu kapatir: eski TV'lerde kopmanin yaygin nedeni
        lock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "tvbekci");
        lock.setReferenceCounted(false); lock.acquire();
        L.i("WIFI", "yuksek performans kilidi alindi");
        sp = getSharedPreferences("a", 0);
        target = sp.getString("ssid", null);
        long last = sp.getLong("alive", 0);
        if (last > 0) L.i("APP", "onceki calismanin son izi: " + (System.currentTimeMillis() - last) / 60000 + " dk once");
        L.i("APP", "kilitli ag: " + (target == null ? "yok" : target));
        // Sistem servisi oldururse en gec ~5 dk icinde geri getirir
        ((AlarmManager) getSystemService(ALARM_SERVICE)).setInexactRepeating(AlarmManager.ELAPSED_REALTIME, SystemClock.elapsedRealtime() + 300000, 300000,
                PendingIntent.getService(this, 1, new Intent(this, WatchService.class), 0));
        pin = sp.getString("pin", null);
        if (pin == null) { pin = "" + (100000 + new SecureRandom().nextInt(900000)); sp.edit().putString("pin", pin).apply(); }
        adb = new Adb("127.0.0.1", 5555, getFilesDir());
        apps = new Apps(this, adb); new File(getCacheDir(), "yukle.apk").delete();
        keys = new Keys(adb, "http://127.0.0.1:1925");
        IntentFilter f = new IntentFilter();
        for (String a : new String[]{WifiManager.NETWORK_STATE_CHANGED_ACTION, WifiManager.SUPPLICANT_STATE_CHANGED_ACTION,
                WifiManager.WIFI_STATE_CHANGED_ACTION, WifiManager.RSSI_CHANGED_ACTION, Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF}) f.addAction(a);
        registerReceiver(events, f);
        PendingIntent pi = PendingIntent.getActivity(this, 0, new Intent(this, MainActivity.class), 0);
        startForeground(1, new Notification.Builder(this).setSmallIcon(R.drawable.icon).setContentTitle("TV Bekçi çalışıyor").setContentIntent(pi).build());
        web = new Web(PORT, pin, asset("index.html"), this); web.start();
        loop = new Thread("bekci") { @Override public void run() { watch(); } }; loop.start();
        connectAdb();
        self = this;
    }
    @Override public int onStartCommand(Intent i, int f, int id) { sp.edit().putLong("alive", System.currentTimeMillis()).apply(); return START_STICKY; }
    @Override public IBinder onBind(Intent i) { return null; }
    @Override public void onDestroy() {
        self = null; stop = true; loop.interrupt(); web.shutdown(); unregisterReceiver(events); lock.release();
        new Thread() { @Override public void run() { adb.close(); } }.start();
        L.w("APP", "servis durdu");
    }

    void connectAdb() {
        new Thread("adb") { @Override public void run() { try { adb.connect(60000); } catch (Exception ignored) { } } }.start();
    }
    private void kick() { synchronized (wake) { wake.notify(); } }

    private void watch() {
        int n = 0;
        while (!stop) {
            try {
                check(n++);
                synchronized (wake) { wake.wait(linkOk ? 15000 : 5000); }
                if (!stop) Thread.sleep(1000);
            } catch (InterruptedException e) { return; }
            catch (Exception e) { L.e("WIFI", "kontrol hatasi", e); SystemClock.sleep(5000); }
        }
    }
    private void check(int n) throws InterruptedException {
        NetworkInfo act = cm.getActiveNetworkInfo();
        ethernet = act != null && act.isConnected() && act.getType() == ConnectivityManager.TYPE_ETHERNET;
        WifiInfo w = wm.getConnectionInfo();
        String gw = ip(wm.getDhcpInfo() == null ? 0 : wm.getDhcpInfo().gateway);
        boolean assoc = w != null && w.getSupplicantState() == SupplicantState.COMPLETED && w.getIpAddress() != 0;
        boolean net = tcp("1.1.1.1", 443, 3000) || tcp("8.8.8.8", 53, 3000);
        gwMs = assoc ? ping(gw) : -1;
        // Internet calisiyorsa hat saglamdir; bazi modemler ping'e yanit vermez
        boolean ok = ethernet || net || (assoc && (gwMs >= 0 || tcp(gw, 80, 2000) || tcp(gw, 53, 2000)));
        if (net != netOk) L.w("NET", net ? "internet geri geldi" : ok ? "internet yok ama modem yaniyor: sorun modem/ISS tarafinda" : "internet yok");
        netOk = net;
        if (ok != linkOk) {
            if (ok) { lastOutage = SystemClock.elapsedRealtime() - downSince; L.i("WIFI", "BAGLANTI GERI GELDI, kesinti " + lastOutage / 1000 + " sn"); }
            else { downSince = SystemClock.elapsedRealtime(); drops++; L.w("WIFI", "BAGLANTI KOPTU (#" + drops + ") " + info(w) + " gw=" + gw); scan(); }
            linkOk = ok;
        }
        if (n % 20 == 0 || !ok) L.d("WIFI", "durum " + info(w) + " gw=" + gw + " ping=" + gwMs + "ms net=" + net);
        keepTarget(w, ok);
        int act2 = policy.next(ok, SystemClock.elapsedRealtime());
        if (act2 != Policy.NONE) repair(act2, "otomatik, " + policy.fails() + " basarisiz kontrol");
    }
    // --- secilen ag ---
    private static String bare(String s) { return s != null && s.length() > 1 && s.startsWith("\"") && s.endsWith("\"") ? s.substring(1, s.length() - 1) : s; }
    List<String> networks() {
        TreeSet<String> r = new TreeSet<String>(); List<WifiConfiguration> l = wm.getConfiguredNetworks();
        if (l != null) for (WifiConfiguration c : l) if (c.SSID != null) r.add(bare(c.SSID));
        return new ArrayList<String>(r);
    }
    void setTarget(String ssid) {
        target = ssid; lastJoin = -1000000; joins = 0;
        sp.edit().putString("ssid", ssid).apply();
        L.i("HEDEF", ssid == null ? "kilit kaldirildi, tum aglar serbest" : "secilen ag: " + ssid);
        if (ssid == null) { List<WifiConfiguration> l = wm.getConfiguredNetworks(); if (l != null) for (WifiConfiguration c : l) wm.enableNetwork(c.networkId, false); }
        kick();
    }
    private synchronized void keepTarget(WifiInfo w, boolean ok) {
        String t = target; if (t == null || ethernet || !wm.isWifiEnabled()) return;
        SupplicantState st = w == null ? SupplicantState.DISCONNECTED : w.getSupplicantState();
        boolean on = st == SupplicantState.COMPLETED && t.equals(bare(w.getSSID())), seen = false;
        if (on) { if (joins > 0) L.i("HEDEF", t + " agina baglandi, " + joins + ". denemede"); joins = 0; return; }
        List<ScanResult> l = wm.getScanResults(); if (l != null) for (ScanResult s : l) if (t.equals(s.SSID)) seen = true;
        boolean joining = st == SupplicantState.COMPLETED || st == SupplicantState.AUTHENTICATING || st == SupplicantState.ASSOCIATING
                || st == SupplicantState.ASSOCIATED || st == SupplicantState.FOUR_WAY_HANDSHAKE || st == SupplicantState.GROUP_HANDSHAKE;
        long now = SystemClock.elapsedRealtime();
        if (!Policy.join(false, ok, seen, joining, now - lastJoin)) { if (!seen) wm.startScan(); return; }
        lastJoin = now;
        List<WifiConfiguration> c = wm.getConfiguredNetworks(); int id = -1;
        if (c != null) for (WifiConfiguration x : c) if (t.equals(bare(x.SSID))) { id = x.networkId; break; }
        if (id < 0) { L.w("HEDEF", t + " TV'de kayitli degil, once TV ayarlarindan sifresiyle baglan"); return; }
        joins++;
        L.i("HEDEF", t + " agina baglaniliyor, deneme " + joins + (seen ? "" : " (ag su an gorunmuyor)") + " -> " + wm.enableNetwork(id, true) + "/" + wm.reconnect());
        if (!seen) wm.startScan();
    }
    private synchronized void repair(int a, String why) throws InterruptedException {
        repairs++;
        L.w("ONAR", (a == Policy.REASSOCIATE ? "1/3 yeniden iliskilendir" : a == Policy.RECONNECT ? "2/3 kopar-baglan" : "3/3 Wi-Fi kapat-ac") + " (" + why + ")");
        if (!wm.isWifiEnabled()) { L.i("ONAR", "Wi-Fi kapaliydi, aciliyor -> " + wm.setWifiEnabled(true)); return; }
        if (a == Policy.REASSOCIATE) L.d("ONAR", "reassociate -> " + wm.reassociate());
        else if (a == Policy.RECONNECT) { wm.disconnect(); Thread.sleep(1500); L.d("ONAR", "reconnect -> " + wm.reconnect()); }
        else {
            L.d("ONAR", "kapat -> " + wm.setWifiEnabled(false)); 
            try { Thread.sleep(3000); } finally { L.d("ONAR", "ac -> " + wm.setWifiEnabled(true)); }
            for (int i = 0; i < 20 && !wm.isWifiEnabled(); i++) Thread.sleep(500);
            wm.reconnect();
        }
    }
    void repairNow() {
        new Thread("onar") { @Override public void run() {
            try { repair(Policy.TOGGLE, "elle"); } catch (InterruptedException ignored) { }
            kick();
        } }.start();
    }
    private void scan() {
        List<ScanResult> l = wm.getScanResults(); if (l == null) return;
        for (int i = 0; i < l.size() && i < 12; i++) { ScanResult s = l.get(i); L.d("TARA", s.SSID + " " + s.BSSID + " " + s.frequency + "MHz " + s.level + "dBm"); }
    }
    private static String info(WifiInfo w) {
        return w == null ? "yok" : w.getSSID() + " " + w.getBSSID() + " " + w.getFrequency() + "MHz " + w.getRssi() + "dBm " + w.getLinkSpeed() + "Mbps " + w.getSupplicantState();
    }
    private static String ip(int a) { return (a & 255) + "." + (a >> 8 & 255) + "." + (a >> 16 & 255) + "." + (a >> 24 & 255); }
    private static boolean tcp(String h, int p, int ms) {
        Socket s = new Socket();
        try { s.connect(new InetSocketAddress(h, p), ms); return true; }
        catch (ConnectException e) { return ("" + e.getMessage()).contains("ECONNREFUSED"); } // reddetti = karsi taraf ayakta
        catch (IOException e) { return false; }
        finally { try { s.close(); } catch (IOException ignored) { } }
    }
    private static int ping(String h) {
        try {
            java.lang.Process p = new ProcessBuilder("/system/bin/ping", "-c", "1", "-W", "2", h).redirectErrorStream(true).start();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            int ms = -1; String l;
            while ((l = r.readLine()) != null) { int i = l.indexOf("time="); if (i > 0) ms = (int) Float.parseFloat(l.substring(i + 5).split(" ")[0]); }
            r.close(); return p.waitFor() == 0 ? Math.max(ms, 0) : -1;
        } catch (Exception e) { return -1; }
    }

    String address() {
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces()))
                for (InetAddress a : Collections.list(n.getInetAddresses()))
                    if (a instanceof Inet4Address && a.isSiteLocalAddress()) return "http://" + a.getHostAddress() + ":" + PORT;
        } catch (Exception ignored) { }
        return "ağ yok";
    }
    String status() {
        long[] r = apps.res(); WifiInfo w = wm.getConnectionInfo(); long up = (SystemClock.elapsedRealtime() - started) / 60000;
        return "Bağlantı: " + (linkOk ? (ethernet ? "Ethernet" : "sağlam") : "KOPUK")
             + "\nSeçili ağ: " + (target == null ? "yok (otomatik)" : target + (joins > 0 ? ", deneme " + joins : ""))
             + "\nİnternet: " + (netOk ? "var" : "yok")
             + "\nSinyal: " + (w == null ? "-" : w.getRssi() + " dBm, " + (w.getFrequency() > 4000 ? "5 GHz" : "2.4 GHz") + ", " + w.getLinkSpeed() + " Mbps")
             + "\nModem ping: " + (gwMs < 0 ? "-" : gwMs + " ms")
             + "\nKopma: " + drops + "  ·  Onarım: " + repairs + "  ·  Son kesinti: " + lastOutage / 1000 + " sn"
             + "\nADB: " + adb.state + "\nKumanda yolu: " + keys.path
             + "\nBoş RAM: " + r[0] + " / " + r[1] + " MB" + (r[4] == 1 ? " (AZ)" : "") + "\nBoş alan: " + r[2] + " / " + r[3] + " MB"
             + "\nÇalışma süresi: " + up / 60 + " sa " + up % 60 + " dk";
    }
    String tune() throws Exception {
        String c = "settings put global wifi_sleep_policy 2; settings put global wifi_scan_always_enabled 0; settings get global wifi_sleep_policy; settings get global wifi_scan_always_enabled";
        String o = adb.shell(c, 20000).trim().replaceAll("\\s+", " / ");
        L.i("WIFI", "kalici ayarlar (beklenen 2 / 0): " + o);
        return "Uygulandı. Okunan değerler: " + o + " (beklenen 2 / 0)";
    }

    /** Telefon kamerasiyla okutulunca PIN'i de tasir (# sonrasi aga gonderilmez). */
    String link() { return address() + "/#" + pin; }
    @Override public String upload(InputStream in, long len) throws Exception { return apps.install(in, len); }

    @Override public String call(String path, String body) throws Exception {
        if (path.equals("/status")) return status();
        if (path.equals("/key")) {
            String err = keys.press(body);
            if (err != null && volume(body)) err = null;
            if (err != null) throw new IOException(err);
            return "ok";
        }
        if (path.equals("/log")) {
            StringBuilder b = new StringBuilder(); long s;
            List<String> l; synchronized (L.class) { s = L.seq(); l = L.since(Long.parseLong(body)); }
            b.append(s); for (String x : l) b.append('\n').append(x);
            return b.toString();
        }
        if (path.equals("/dump")) return L.dump();
        if (path.equals("/repair")) { repairNow(); return "Wi-Fi kapatılıp açılıyor, sayfa birkaç saniye kopacak"; }
        if (path.equals("/adb")) { adb.connect(60000); return "ADB bağlı"; }
        if (path.equals("/tune")) return tune();
        if (path.equals("/shot")) return apps.shot();
        if (path.equals("/apps")) return apps.list();
        if (path.equals("/favs")) return sp.getString("favs", "");
        if (path.equals("/setfavs")) { sp.edit().putString("favs", body).apply(); L.d("UYG", "kisayollar kaydedildi"); return "ok"; }
        if (path.equals("/icon")) return apps.icon(body);
        if (path.equals("/open")) return apps.open(body);
        if (path.equals("/clean")) return apps.cleanup();
        if (path.equals("/change")) { String[] a = body.split(" ", 2); if (a.length < 2) return null; return apps.change(a[0], a[1]); }
        if (path.equals("/res")) { StringBuilder b = new StringBuilder(); for (long v : apps.res()) b.append(v).append(' '); return b.toString().trim(); }
        if (path.equals("/nets")) { StringBuilder b = new StringBuilder(target == null ? "" : target); for (String s : networks()) b.append('\n').append(s); return b.toString(); }
        if (path.equals("/target")) {
            if (body.length() > 0 && !networks().contains(body)) throw new IOException("Bu ağ TV'de kayıtlı değil");
            setTarget(body.length() == 0 ? null : body);
            return body.length() == 0 ? "Kilit kaldırıldı" : body + " seçildi, TV hep bu ağa bağlanmayı deneyecek";
        }
        if (path.equals("/shell")) return adb.shell(body, 20000);
        if (path.equals("/text")) { adb.shell("input text " + quote(body.replace(" ", "%s")), 10000); return "ok"; }
        return null;
    }
    static String quote(String s) { return "'" + s.replace("'", "'\\''") + "'"; }
    private boolean volume(String k) {
        int d = k.equals("volup") ? AudioManager.ADJUST_RAISE : k.equals("voldown") ? AudioManager.ADJUST_LOWER : 9;
        if (d == 9) return false;
        ((AudioManager) getSystemService(AUDIO_SERVICE)).adjustStreamVolume(AudioManager.STREAM_MUSIC, d, AudioManager.FLAG_SHOW_UI);
        L.d("TUS", k + " AudioManager ile"); return true;
    }
    private byte[] asset(String n) {
        try {
            InputStream i = getAssets().open(n); ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] b = new byte[8192]; int c; while ((c = i.read(b)) > 0) o.write(b, 0, c); i.close(); return o.toByteArray();
        } catch (IOException e) { L.e("WEB", "sayfa okunamadi", e); return new byte[0]; }
    }
}
