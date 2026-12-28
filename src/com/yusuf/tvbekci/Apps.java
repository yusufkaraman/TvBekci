package com.yusuf.tvbekci;

import android.app.ActivityManager;
import android.content.*;
import android.content.pm.*;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.util.Base64;
import java.io.*;
import java.util.*;

/** Uygulama listesi, baslatma, APK kurma, temizlik ve kaynak olcumu. */
final class Apps {
    private final Context c; private final PackageManager pm; private final Adb adb;
    Apps(Context c, Adb adb) { this.c = c; this.adb = adb; pm = c.getPackageManager(); }

    private Intent launch(String p) { Intent i = pm.getLeanbackLaunchIntentForPackage(p); return i != null ? i : pm.getLaunchIntentForPackage(p); }

    /** Satir basina: paket TAB ad */
    String list() {
        Map<String, String> m = new TreeMap<String, String>();
        for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER})
            for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat), 0)) {
                String p = r.activityInfo.packageName;
                if (!p.equals(c.getPackageName()) && launch(p) != null) m.put(clean(r.activityInfo.applicationInfo.loadLabel(pm)).toLowerCase(Locale.getDefault()) + p, p + "\t" + clean(r.activityInfo.applicationInfo.loadLabel(pm)));
            }
        return join(m.values());
    }
    String open(String p) throws IOException {
        Intent i = launch(p); if (i == null) throw new IOException("Uygulama açılamıyor: " + p);
        c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        L.i("UYG", "acildi " + p); return "ok";
    }
    String icon(String p) throws Exception {
        Drawable d = pm.getApplicationIcon(p);
        Bitmap b = Bitmap.createBitmap(96, 96, Bitmap.Config.ARGB_8888);
        d.setBounds(0, 0, 96, 96); d.draw(new Canvas(b));
        ByteArrayOutputStream o = new ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.PNG, 100, o); b.recycle();
        return Base64.encodeToString(o.toByteArray(), Base64.NO_WRAP);
    }

    /** Satir basina: paket TAB ad TAB acik(1/0) TAB MB. Korunan paketler listelenmez. */
    String cleanup() throws Exception {
        Map<String, Integer> mem = Clean.mem(adb.shell("dumpsys meminfo", 40000));
        List<String[]> l = new ArrayList<String[]>();
        for (ApplicationInfo a : pm.getInstalledApplications(PackageManager.GET_DISABLED_COMPONENTS)) {
            if (guarded(a)) continue;
            Integer k = mem.get(a.packageName);
            l.add(new String[]{a.packageName, clean(a.loadLabel(pm)), a.enabled ? "1" : "0", "" + (k == null ? 0 : k / 1024)});
        }
        Collections.sort(l, new Comparator<String[]>() { public int compare(String[] x, String[] y) {
            int d = x[2].compareTo(y[2]); if (d != 0) return d; // kapatilanlar ustte: geri acmasi kolay olsun
            d = Integer.parseInt(y[3]) - Integer.parseInt(x[3]); return d != 0 ? d : x[1].compareToIgnoreCase(y[1]);
        } });
        List<String> o = new ArrayList<String>(); for (String[] s : l) o.add(s[0] + "\t" + s[1] + "\t" + s[2] + "\t" + s[3]);
        return join(o);
    }
    private boolean guarded(ApplicationInfo a) {
        ResolveInfo h = pm.resolveActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY);
        String ime = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.DEFAULT_INPUT_METHOD);
        return a.uid < 10000 || a.packageName.equals(c.getPackageName()) || Clean.guarded(a.packageName)
            || h != null && a.packageName.equals(h.activityInfo.packageName) || ime != null && ime.startsWith(a.packageName + "/");
    }
    /** what: stop | off | on */
    String change(String what, String p) throws Exception {
        if (!Clean.valid(p)) throw new IOException("Geçersiz paket adı");
        if (guarded(pm.getApplicationInfo(p, PackageManager.GET_DISABLED_COMPONENTS))) throw new IOException("Bu paket korunuyor, TV için gerekli olabilir");
        String cmd = what.equals("stop") ? "am force-stop " + p : what.equals("off") ? "pm disable-user --user 0 " + p : what.equals("on") ? "pm enable " + p : null;
        if (cmd == null) throw new IOException("Bilinmeyen işlem");
        String o = adb.shell(cmd, 30000).trim();
        L.w("TEMIZ", cmd + " -> " + (o.length() == 0 ? "tamam" : o));
        if (!what.equals("stop") && pm.getApplicationInfo(p, PackageManager.GET_DISABLED_COMPONENTS).enabled != what.equals("on")) throw new IOException("TV izin vermedi: " + o);
        return "Tamam";
    }

    String install(InputStream in, long len) throws Exception {
        File f = new File(c.getCacheDir(), "yukle.apk");
        if (len < 1000) throw new IOException("Dosya boş");
        if (c.getCacheDir().getUsableSpace() < len * 3 + (50L << 20)) throw new IOException("TV'de yeterli boş alan yok");
        long t = System.currentTimeMillis(), left = len;
        FileOutputStream o = new FileOutputStream(f);
        try { byte[] b = new byte[65536]; int n; while (left > 0 && (n = in.read(b, 0, (int) Math.min(b.length, left))) > 0) { o.write(b, 0, n); left -= n; } } finally { o.close(); }
        if (left > 0) { f.delete(); throw new IOException("Yükleme yarıda kesildi"); }
        PackageInfo i = pm.getPackageArchiveInfo(f.getPath(), 0);
        if (i == null) { f.delete(); throw new IOException("Geçerli bir APK değil veya bu Android sürümüne uygun değil"); }
        String name = i.packageName + " " + i.versionName;
        L.i("APK", name + ", " + len / 1024 + " KB, " + (System.currentTimeMillis() - t) + " ms'de alindi");
        boolean viaAdb = adb.connected;
        if (!viaAdb) try { adb.connect(3000); viaAdb = true; } catch (Exception ignored) { }
        if (!viaAdb) {
            // ADB yok: TV'nin kendi kurulum ekrani acilir, onay TV'den verilir
            f.setReadable(true, false);
            c.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Uri.fromFile(f), "application/vnd.android.package-archive").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            L.i("APK", "ADB yok, sistem kurulum ekrani acildi");
            return "ADB bağlı değil. TV ekranında kurulumu onayla (bilinmeyen kaynaklara izin vermen gerekebilir).";
        }
        String r = "/data/local/tmp/tvbekci.apk";
        try {
            adb.push(f, r);
            String out = adb.shell("pm install -r " + r + "; rm " + r, 180000).trim();
            L.i("APK", name + " -> " + out.replaceAll("\\s+", " "));
            if (!out.contains("Success")) throw new IOException("Kurulamadı: " + (out.contains("Failure") ? out.substring(out.indexOf("Failure")) : out));
            return name + " kuruldu";
        } finally { f.delete(); }
    }

    /** TV ekraninin PNG goruntusu, base64. */
    String shot() throws Exception {
        String f = "/data/local/tmp/tvbekci.png";
        try {
            String out = adb.shell("screencap -p " + f, 20000).trim();
            byte[] b = adb.pull(f, 24 << 20);
            if (b.length < 100 || b[1] != 'P' || b[2] != 'N') throw new IOException("Görüntü alınamadı " + out);
            L.i("EKRAN", "goruntu alindi, " + b.length / 1024 + " KB");
            return Base64.encodeToString(b, Base64.NO_WRAP);
        } finally { if (adb.connected) try { adb.shell("rm " + f, 5000); } catch (Exception ignored) { } }
    }

    /** bos RAM, toplam RAM, bos alan, toplam alan (MB), bellek dusuk mu */
    long[] res() {
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        ((ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(m);
        File d = Environment.getDataDirectory();
        return new long[]{m.availMem >> 20, m.totalMem >> 20, d.getUsableSpace() >> 20, d.getTotalSpace() >> 20, m.lowMemory ? 1 : 0};
    }
    private static String clean(CharSequence s) { return ("" + s).replaceAll("[\\t\\n\\r]", " ").trim(); }
    private static String join(Collection<String> l) { StringBuilder b = new StringBuilder(); for (String s : l) { if (b.length() > 0) b.append('\n'); b.append(s); } return b.toString(); }
}
