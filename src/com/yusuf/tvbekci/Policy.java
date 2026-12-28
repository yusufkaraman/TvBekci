package com.yusuf.tvbekci;

/** Saf karar mantigi: art arda basarisiz kontrole gore hangi onarim yapilacak. */
final class Policy {
    static final int NONE = 0, REASSOCIATE = 1, RECONNECT = 2, TOGGLE = 3;
    private static final long[] BACKOFF = {60000, 120000, 300000, 600000};
    private int fails, toggles;
    private long nextToggle;

    /** linkOk: TV modeme ulasabiliyor mu. Internet kesintisi burada sayilmaz. */
    int next(boolean linkOk, long now) {
        if (linkOk) { fails = 0; toggles = 0; nextToggle = 0; return NONE; }
        fails++;
        if (toggles == 0) {
            if (fails == 2) return REASSOCIATE;
            if (fails == 4) return RECONNECT;
            if (fails < 6) return NONE;
        }
        if (now < nextToggle) return NONE;
        nextToggle = now + BACKOFF[Math.min(toggles, BACKOFF.length - 1)];
        toggles++;
        return TOGGLE;
    }
    /** Secilen aga simdi baglanma denensin mi. Suren bir denemeyi bolmez. */
    static boolean join(boolean onTarget, boolean linkOk, boolean visible, boolean joining, long sinceTry) {
        if (onTarget) return false;
        if (linkOk) return visible && sinceTry >= 60000;   // baska ag calisiyor: hedef gorununce gec
        return sinceTry >= (joining ? 30000 : 10000);      // baglanti yok: surekli dene
    }
    int fails() { return fails; }
}
