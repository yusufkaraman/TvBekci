package com.yusuf.tvbekci;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.util.List;

/** TV ekrani. Kutuphane yok: platform View'lari + Material 3 koyu renkleri. */
public class MainActivity extends Activity {
    private static final int BG = 0xFF101418, CARD = 0xFF1C2024, TEXT = 0xFFE0E2E8, DIM = 0xFFC2C7CF, PRIMARY = 0xFF9CCAFF, ON_PRIMARY = 0xFF003257, TONAL = 0xFF394857;
    private final Handler h = new Handler();
    private TextView head, stat, log; private ImageView qr; private String shown = ""; private long seen = -1; private float dp;
    private final Runnable tick = new Runnable() { public void run() { refresh(); h.postDelayed(this, 1000); } };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        startService(new Intent(this, WatchService.class));
        dp = getResources().getDisplayMetrics().density;
        LinearLayout root = new LinearLayout(this); root.setBackgroundColor(BG); root.setPadding(px(48), px(27), px(48), px(27));
        LinearLayout left = new LinearLayout(this); left.setOrientation(LinearLayout.VERTICAL);
        left.addView(text("TV Bekçi", 26, TEXT));
        head = text("", 17, PRIMARY); head.setPadding(0, px(6), 0, px(8)); left.addView(head);
        stat = text("", 14, DIM); stat.setLineSpacing(0, 1.15f); left.addView(stat);
        left.addView(new Space(this), new LinearLayout.LayoutParams(1, 0, 1));
        Button first = button("Wi-Fi'ı şimdi onar", new Act() { public void go(WatchService s) { s.repairNow(); } });
        left.addView(first, lp());
        left.addView(button("Bağlanılacak ağı seç", new Act() { public void go(WatchService s) { pick(s); } }), lp());
        LinearLayout row = new LinearLayout(this); left.addView(row, lp());
        LinearLayout.LayoutParams a1 = new LinearLayout.LayoutParams(0, -1, 1), a2 = new LinearLayout.LayoutParams(0, -1, 1); a2.leftMargin = px(8);
        row.addView(button("ADB'ye bağlan", new Act() { public void go(WatchService s) { s.connectAdb(); } }), a1);
        row.addView(button("Kalıcı ayar", new Act() { public void go(final WatchService s) {
            new Thread() { @Override public void run() {
                String m; try { m = s.tune(); } catch (Exception e) { m = "Olmadı: ADB " + s.adb.state; }
                final String r = m; h.post(new Runnable() { public void run() { Toast.makeText(MainActivity.this, r, Toast.LENGTH_LONG).show(); } });
            } }.start();
        } }), a2);
        root.addView(left, new LinearLayout.LayoutParams(0, -1, 4));
        log = text("", 11, DIM); log.setTypeface(Typeface.MONOSPACE); log.setGravity(Gravity.BOTTOM);
        log.setPadding(px(14), px(12), px(14), px(12)); log.setBackground(shape(CARD, 16));
        LinearLayout.LayoutParams r = new LinearLayout.LayoutParams(0, -1, 6); r.leftMargin = px(28);
        LinearLayout right = new LinearLayout(this); right.setOrientation(LinearLayout.VERTICAL); root.addView(right, r);
        LinearLayout top = new LinearLayout(this); top.setGravity(Gravity.CENTER_VERTICAL);
        qr = new ImageView(this); qr.setScaleType(ImageView.ScaleType.FIT_XY); top.addView(qr, new LinearLayout.LayoutParams(px(148), px(148)));
        TextView tip = text("Telefonunun kamerasıyla okut.\nKumanda açılır, PIN yazman gerekmez.\nTelefon aynı Wi-Fi'da olmalı.", 16, TEXT); tip.setPadding(px(20), 0, 0, 0); top.addView(tip);
        right.addView(top);
        LinearLayout.LayoutParams lg = new LinearLayout.LayoutParams(-1, 0, 1); lg.topMargin = px(14); right.addView(log, lg);
        setContentView(root); first.requestFocus();
    }
    @Override protected void onResume() { super.onResume(); h.post(tick); }
    @Override protected void onPause() { super.onPause(); h.removeCallbacks(tick); }

    private void refresh() {
        WatchService s = WatchService.self; if (s == null) return;
        head.setText("Telefondan aç: " + s.address() + "\nPIN: " + s.pin);
        stat.setText(s.status());
        String u = s.link();
        if (!u.equals(shown)) { shown = u; boolean net = u.startsWith("http"); qr.setVisibility(net ? View.VISIBLE : View.INVISIBLE); if (net) qr.setImageDrawable(code(u)); }
        long n = L.seq(); if (n == seen) return; seen = n;
        List<String> l = L.since(Math.max(0, n - 40)); StringBuilder b = new StringBuilder();
        for (String x : l) { if (b.length() > 0) b.append('\n'); b.append(x.substring(6)); }
        log.setText(b);
    }
    private Drawable code(String u) {
        try {
            boolean[][] m = Qr.make(u); int q = 4, n = Qr.N + 2 * q; // 4 modul beyaz kenar
            Bitmap b = Bitmap.createBitmap(n, n, Bitmap.Config.RGB_565); b.eraseColor(Color.WHITE);
            for (int y = 0; y < Qr.N; y++) for (int x = 0; x < Qr.N; x++) if (m[y][x]) b.setPixel(x + q, y + q, Color.BLACK);
            BitmapDrawable d = new BitmapDrawable(getResources(), b); d.setFilterBitmap(false); d.setAntiAlias(false); return d;
        } catch (Exception e) { L.e("APP", "QR uretilemedi", e); return null; }
    }
    private void pick(final WatchService s) {
        final List<String> n = s.networks(); n.add(0, "Otomatik (kilit yok)");
        new AlertDialog.Builder(this).setTitle("TV hep hangi ağa bağlansın?")
            .setSingleChoiceItems(n.toArray(new String[0]), s.target == null ? 0 : n.indexOf(s.target), new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface d, int i) { s.setTarget(i == 0 ? null : n.get(i)); d.dismiss(); }
            }).show();
    }
    private interface Act { void go(WatchService s); }
    private Button button(String t, final Act a) {
        Button b = new Button(this); b.setText(t); b.setAllCaps(false); b.setTextSize(15); b.setStateListAnimator(null);
        int[][] st = {{android.R.attr.state_focused}, {}};
        b.setTextColor(new ColorStateList(st, new int[]{ON_PRIMARY, TEXT}));
        StateListDrawable d = new StateListDrawable(); d.addState(st[0], shape(PRIMARY, 24)); d.addState(st[1], shape(TONAL, 24)); b.setBackground(d);
        b.setOnFocusChangeListener(new View.OnFocusChangeListener() { public void onFocusChange(View v, boolean f) { v.animate().scaleX(f ? 1.04f : 1).scaleY(f ? 1.04f : 1).setDuration(120); } });
        b.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { WatchService s = WatchService.self; if (s != null) a.go(s); } });
        return b;
    }
    private LinearLayout.LayoutParams lp() { LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, px(44)); p.topMargin = px(8); return p; }
    private TextView text(String s, int sp, int c) { TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(c); return t; }
    private GradientDrawable shape(int c, int r) { GradientDrawable g = new GradientDrawable(); g.setColor(c); g.setCornerRadius(px(r)); return g; }
    private int px(int v) { return Math.round(v * dp); }
}
