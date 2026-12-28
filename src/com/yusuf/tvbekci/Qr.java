package com.yusuf.tvbekci;

/** Kutuphanesiz QR uretici: surum 3 (29x29), hata duzeltme L, bayt modu, en fazla 53 bayt. */
final class Qr {
    static final int N = 29;
    static boolean[][] make(String text) throws Exception {
        byte[] t = text.getBytes("UTF-8"); if (t.length > 53) throw new IllegalArgumentException("QR icin uzun");
        int[] cw = new int[70]; int[] pos = {0};
        put(cw, pos, 4, 4); put(cw, pos, t.length, 8); for (byte b : t) put(cw, pos, b & 255, 8);
        put(cw, pos, 0, Math.min(4, 440 - pos[0]));
        int p = (pos[0] + 7) / 8; for (int i = 0; p < 55; i++) cw[p++] = i % 2 == 0 ? 0xEC : 0x11;
        // Reed-Solomon, 15 denetim baytı
        int[] g = {1};
        for (int i = 0, r = 1; i < 15; i++, r = mul(r, 2)) {
            int[] h = new int[g.length + 1];
            for (int j = 0; j < g.length; j++) { h[j] ^= g[j]; h[j + 1] ^= mul(g[j], r); }
            g = h;
        }
        int[] rem = new int[70]; System.arraycopy(cw, 0, rem, 0, 55);
        for (int i = 0; i < 55; i++) { int f = rem[i]; for (int j = 0; j < 16; j++) rem[i + j] ^= mul(g[j], f); }
        System.arraycopy(rem, 55, cw, 55, 15);

        boolean[][] m = new boolean[N][N], fix = new boolean[N][N];
        for (int i = 0; i < N; i++) { set(m, fix, 6, i, i % 2 == 0); set(m, fix, i, 6, i % 2 == 0); }
        finder(m, fix, 3, 3); finder(m, fix, 3, N - 4); finder(m, fix, N - 4, 3);
        for (int r = -2; r <= 2; r++) for (int c = -2; c <= 2; c++) set(m, fix, 22 + r, 22 + c, Math.max(Math.abs(r), Math.abs(c)) != 1);
        int f = 0x77C4; // L + maske 0
        for (int i = 0; i < 15; i++) {
            boolean b = (f >> i & 1) == 1;
            set(m, fix, i < 6 ? i : i < 8 ? i + 1 : N - 15 + i, 8, b);
            set(m, fix, 8, i < 8 ? N - 1 - i : i == 8 ? 7 : 14 - i, b);
        }
        set(m, fix, N - 8, 8, true);
        int bit = 0;
        for (int c = N - 1; c > 0; c -= 2) {
            if (c == 6) c--;
            boolean up = ((c + 1) & 2) == 0;
            for (int i = 0; i < N; i++) for (int k = 0; k < 2; k++) {
                int r = up ? N - 1 - i : i, x = c - k;
                if (fix[r][x]) continue;
                boolean b = bit < 560 && (cw[bit >> 3] >> (7 - (bit & 7)) & 1) == 1; bit++;
                m[r][x] = b ^ (r + x) % 2 == 0;
            }
        }
        return m;
    }
    private static void put(int[] cw, int[] p, int v, int n) { while (n-- > 0) { cw[p[0] >> 3] |= (v >> n & 1) << (7 - (p[0] & 7)); p[0]++; } }
    private static int mul(int a, int b) { int r = 0; for (; b > 0; b >>= 1) { if ((b & 1) == 1) r ^= a; a <<= 1; if (a > 255) a ^= 0x11D; } return r; }
    private static void set(boolean[][] m, boolean[][] f, int r, int c, boolean v) { m[r][c] = v; f[r][c] = true; }
    private static void finder(boolean[][] m, boolean[][] f, int r, int c) {
        for (int y = -4; y <= 4; y++) for (int x = -4; x <= 4; x++) {
            int a = r + y, b = c + x, d = Math.max(Math.abs(y), Math.abs(x));
            if (a >= 0 && b >= 0 && a < N && b < N) set(m, f, a, b, d != 2 && d != 4);
        }
    }
}
