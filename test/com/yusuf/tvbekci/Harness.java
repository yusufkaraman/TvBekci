package com.yusuf.tvbekci;
import java.io.File; import java.nio.file.*; import java.util.*;
public class Harness {
  static void eq(Object a, Object b, String m) { if (!a.equals(b)) throw new AssertionError(m + ": " + a + " != " + b); System.out.println("OK " + m); }
  public static void main(String[] x) throws Exception {
    Policy p = new Policy(); StringBuilder s = new StringBuilder();
    for (long t = 0; t < 1200; t += 6) s.append(p.next(false, 1000000 + t * 1000));
    eq(s.substring(0, 6), "010203", "politika sirasi");
    eq((int) s.chars().filter(c -> c == '3').count() <= 6, true, "kapat-ac geri cekilmesi (20 dk): " + s.chars().filter(c -> c == '3').count());
    eq(p.next(true, 0), 0, "duzelince sifirlanir"); eq(p.next(false, 0), 0, "tek hata onarim yapmaz");
    eq(Policy.join(true, true, true, false, 999999), false, "hedefteyken dokunmaz");
    eq(Policy.join(false, false, false, false, 10000), true, "kopukken surekli dener");
    eq(Policy.join(false, false, true, true, 15000), false, "suren baglantiyi bolmez");
    eq(Policy.join(false, true, false, false, 999999), false, "hedef gorunmuyorsa calisan agi birakmaz");
    StringBuilder q = new StringBuilder(); for (boolean[] r : Qr.make("http://192.168.100.124:8080/#482913")) { for (boolean v : r) q.append(v ? '1' : '0'); q.append('\n'); }
    Files.write(Paths.get("/tmp/qr.txt"), q.toString().getBytes());
    Map<String, Integer> mm = Clean.mem("Total PSS by process:\n   90000 kB: com.netflix.ninja (pid 12 / activities)\n   10,240K: com.netflix.ninja:svc (pid 13)\n   500 kB: android.process.media (pid 5)\nTotal PSS by OOM adjustment:\n  90000 kB: com.netflix.ninja (pid 12)\n");
    eq(mm.get("com.netflix.ninja"), 100240, "bellek ayristirma");
    eq(Clean.guarded("org.droidtv.playtv") && Clean.guarded("com.google.android.gms") && !Clean.guarded("com.netflix.ninja") && !Clean.guarded("androidx.foo"), true, "korunan paketler");
    eq(Clean.valid("a.b; reboot") || Clean.valid("a.b$(x)"), false, "paket adi enjeksiyonu engellenir");
    File d = new File(x[0]); L.init(d);
    final Adb a = new Adb("127.0.0.1", 15555, d);
    a.connect(5000); eq(a.connected, true, "ADB yeni anahtar + izin"); a.close();
    a.connect(5000); eq(L.dump().split("izin ver").length, 2, "ikinci baglantida izin sorulmaz");
    eq(a.shell("echo merhaba", 3000), "merhaba\n", "kabuk");
    eq(a.shell("head -c 20000 /dev/zero | tr '\\0' a", 5000).length(), 20000, "buyuk cikti");
    try { a.shell("DROP", 2000); } catch (Exception e) { }
    eq(a.shell("echo tekrar", 3000), "tekrar\n", "kopmadan sonra yeniden baglanir");
    a.shell("input text 'gizli'", 3000); eq(L.dump().contains("gizli"), false, "yazi loga girmez");
    eq(a.shell("echo '" + "it'\\''s" + "'", 3000), "it's\n", "tirnak kacisi");
    File big = new File(d, "big"); byte[] rnd = new byte[3000001]; new Random(1).nextBytes(rnd); Files.write(big.toPath(), rnd);
    a.push(big, "/tmp/pushed.bin"); eq(Arrays.equals(rnd, Files.readAllBytes(Paths.get("/tmp/pushed.bin"))), true, "3 MB push birebir"); eq(a.shell("echo sonra", 3000), "sonra\n", "push sonrasi kabuk");
    eq(Arrays.equals(rnd, a.pull("/tmp/pushed.bin", 9000000)), true, "3 MB pull birebir");
    try { a.pull("/tmp/yok.bin", 99); throw new AssertionError("pull hata vermeli"); } catch (java.io.IOException e) { eq(e.getMessage().contains("No such file"), true, "olmayan dosyada anlasilir hata"); }
    final Keys k = new Keys(a, "http://127.0.0.1:11925");
    eq(k.press("volup") == null && k.path.equals("Philips API"), true, "Philips yolu"); 
    Keys k2 = new Keys(a, "http://127.0.0.1:1"); eq(k2.press("ok") == null && k2.path.equals("ADB"), true, "ADB yedek yolu");
    final String[] tg = {""}, off = {""}, fv = {""};
    new Web(18080, "123456", Files.readAllBytes(Paths.get("assets/index.html")), new Web.Api() { public String upload(java.io.InputStream in, long len) throws Exception { byte[] z = new byte[65536]; long t = 0; int n; while (t < len && (n = in.read(z)) > 0) t += n; return "org.example.app 1.0 kuruldu (" + t + ")"; }
     public String call(String path, String b) throws Exception {
      if (path.equals("/key")) { String e = k.press(b); if (e != null) throw new Exception(e); return "ok"; }
      if (path.equals("/status")) return "Bağlantı: sağlam\nSeçili ağ: Ev_5G\nİnternet: var\nSinyal: -61 dBm, 5 GHz, 144 Mbps\nModem ping: 4 ms\nKopma: 2  ·  Onarım: 1  ·  Son kesinti: 14 sn\nADB: " + a.state + "\nKumanda yolu: " + k.path + "\nÇalışma süresi: 3 sa 12 dk";
      if (path.equals("/nets")) return tg[0] + "\nEv_2.4G\nEv_5G";
      if (path.equals("/target")) { tg[0] = b; return b + " seçildi, TV hep bu ağa bağlanmayı deneyecek"; }
      if (path.equals("/log")) { StringBuilder o = new StringBuilder("" + L.seq()); for (String q : L.since(Long.parseLong(b))) o.append('\n').append(q); return o.toString(); }
      if (path.equals("/shell")) return a.shell(b, 5000);
      if (path.equals("/apps")) return "a.f\tFilm Arşivi\na.h\tHava Durumu\na.m\tMüzik Kutusu\na.o\tOyun Salonu\na.t\tTarayıcı\na.y\tYerel Medya Oynatıcı";
      if (path.equals("/icon")) return new String(Files.readAllBytes(Paths.get("/tmp/ic_" + b + ".b64")));
      if (path.equals("/favs")) return fv[0];
      if (path.equals("/setfavs")) { fv[0] = b; return "ok"; }
      if (path.equals("/shot")) return Base64.getEncoder().encodeToString(a.pull("docs/tv-ekrani.png", 9000000));
      if (path.equals("/res")) return "312 1478 3280 11264 0";
      if (path.equals("/open")) return "ok";
      if (path.equals("/clean")) return off[0] + "a.o\tOyun Salonu\t1\t148\na.h\tHava Durumu\t1\t61\na.f\tFilm Arşivi\t1\t0";
      if (path.equals("/change")) { off[0] = "a.m\tMüzik Kutusu\t0\t0\n"; return "Tamam"; }
      return null; } }).start();
    System.out.println("READY"); Thread.sleep(60000); System.exit(0);
  }
}
