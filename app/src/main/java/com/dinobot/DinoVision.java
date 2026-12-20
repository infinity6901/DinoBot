package com.dinobot;

import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * Vision + decision logic for Chrome's dino game. Pure Java (no Android classes) so it can be
 * tested on a desktop JVM against a simulated game (see tools/SimTest.java).
 *
 * Input: RGBA frames of the phone screen (any scale). Only the green channel is used.
 * Output: JUMP when an obstacle is about to reach the dino, TAP_START to restart after game over.
 */
public final class DinoVision {
    public static final int NONE = 0, JUMP = 1, TAP_START = 2;

    /** Seconds before contact at which the tap is sent (includes tap latency). Tunable. */
    public double leadSec = 0.28;
    /** Where to tap, in frame pixels, after process()/tick() returned JUMP or TAP_START. */
    public int tapX, tapY;
    public boolean calibrated, gameSeen;
    public double velocity; // px/s, for debugging

    // Game geometry in frame pixels: ground line row, canvas left/right, dino box.
    private int gy, gx0, gx1, dx0, dx1, dTop, dH;
    private int stable, miss;
    private int[] prev = new int[6];

    private ByteBuffer b;
    private int w, h, rs, ps, bg = 200;

    private long lastChangeNs, lastStartTapNs, lastJumpNs;
    private boolean haveSum;
    private int lastSum;
    private boolean trk;
    private int baseX, lastXo;
    private long baseNs;

    public void reset() {
        calibrated = false;
        gameSeen = false;
        stable = 0;
        miss = 0;
        trk = false;
        haveSum = false;
        velocity = 0;
    }

    private int g(int x, int y) {
        return b.get(y * rs + x * ps + 1) & 255;
    }

    private boolean fg(int x, int y) {
        return Math.abs(g(x, y) - bg) > 40;
    }

    private boolean colFg(int x, int ya, int yb) {
        for (int y = Math.max(0, ya); y <= yb && y < h; y++) if (fg(x, y)) return true;
        return false;
    }

    private boolean rowFg(int y, int xa, int xb) {
        for (int x = Math.max(0, xa); x <= xb && x < w; x++) if (fg(x, y)) return true;
        return false;
    }

    private boolean anyFg(int xa, int xb, int ya, int yb) {
        for (int y = Math.max(0, ya); y <= yb && y < h; y++)
            for (int x = Math.max(0, xa); x <= xb && x < w; x += 2) if (fg(x, y)) return true;
        return false;
    }

    /** Feed one frame. Returns NONE or JUMP. */
    public int process(ByteBuffer buf, int width, int height, int rowStride, int pixelStride, long nowNs) {
        b = buf;
        w = width;
        h = height;
        rs = rowStride;
        ps = pixelStride;
        int sum = 1;
        for (int y = 3; y < h; y += 11) for (int x = 3; x < w; x += 11) sum = sum * 31 + g(x, y);
        if (!haveSum || sum != lastSum) {
            haveSum = true;
            lastSum = sum;
            lastChangeNs = nowNs;
        }
        if (!calibrated) {
            calibrate();
            return NONE;
        }
        return run(nowNs);
    }

    /**
     * Call every ~100 ms even when no frame arrived. If a game is on screen and nothing has
     * changed for a while (game over), returns TAP_START to restart it.
     */
    public int tick(long nowNs) {
        if (gameSeen && haveSum && nowNs - lastChangeNs > 900_000_000L && nowNs - lastStartTapNs > 1_300_000_000L) {
            lastStartTapNs = nowNs;
            tapX = dx0 + (dx1 - dx0) / 2;
            tapY = dTop + dH / 2;
            return TAP_START;
        }
        return NONE;
    }

    // ---- calibration: find the ground line and the dino ----

    private void calibrate() {
        int[] c = new int[6];
        if (!locate(c)) {
            gameSeen = false;
            stable = 0;
            return;
        }
        gameSeen = true;
        gy = c[0];
        gx0 = c[1];
        gx1 = c[2];
        dx0 = c[3];
        dx1 = c[4];
        dTop = c[5];
        dH = gy - dTop;
        boolean same = stable > 0 && Math.abs(c[0] - prev[0]) <= 2 && Math.abs(c[2] - prev[2]) <= 3
                && Math.abs(c[3] - prev[3]) <= 2 && Math.abs(c[5] - prev[5]) <= 2;
        stable = same ? stable + 1 : 1;
        prev = c;
        if (stable >= 4) {
            calibrated = true;
            miss = 0;
            trk = false;
        }
    }

    private boolean locate(int[] c) {
        int[] hist = new int[256];
        for (int y = 2; y < h; y += 9) for (int x = 2; x < w; x += 9) hist[g(x, y)]++;
        int m = 0;
        for (int i = 1; i < 256; i++) if (hist[i] > hist[m]) m = i;
        bg = m;

        // The ground line is the row with the most foreground pixels.
        int[] cnt = new int[h];
        int best = -1, bc = 0;
        for (int y = 0; y < h; y++) {
            int k = 0;
            for (int x = 0; x < w; x += 3) if (fg(x, y)) k++;
            cnt[y] = k;
            if (k > bc) {
                bc = k;
                best = y;
            }
        }
        if (best < 0 || bc * 3 < w * 0.3) return false;
        int top = best;
        while (top > 0 && cnt[top - 1] * 10 >= bc * 8) top--;

        int lo = w, hi = -1;
        for (int y = top; y <= Math.min(h - 1, top + 1); y++)
            for (int x = 0; x < w; x++) if (fg(x, y)) {
                if (x < lo) lo = x;
                if (x > hi) hi = x;
            }
        int wc = hi - lo;
        if (hi < 0 || wc < w * 0.3) return false;

        int n = Math.min(top - 2, (int) (wc * 0.2));
        if (n < 12) return false;
        int ya = top - n, yb = top - 2;
        int xlim = lo + (int) (wc * 0.5);
        int x0 = -1;
        for (int x = lo; x < xlim; x++) if (colFg(x, ya, yb)) {
            x0 = x;
            break;
        }
        if (x0 < 0) return false;
        int x1 = x0, gap = 0, maxGap = Math.max(2, n / 30);
        for (int x = x0 + 1; x < xlim; x++) {
            if (colFg(x, ya, yb)) {
                x1 = x;
                gap = 0;
            } else if (++gap > maxGap) break;
        }
        // Walk up from the feet to the top of the head, tolerating small vertical gaps.
        int dtop = yb, rgap = 0, maxRgap = Math.max(2, n / 30);
        for (int y = yb; y >= ya; y--) {
            if (rowFg(y, x0, x1)) {
                dtop = y;
                rgap = 0;
            } else if (++rgap > maxRgap) break;
        }
        int dh = top - dtop, dw = x1 - x0 + 1;
        if (dh < 12 || dh >= n) return false;
        double ratio = dw / (double) dh;
        if (ratio < 0.7 || ratio > 1.3) return false;
        if (x0 - lo > wc * 0.25) return false;
        c[0] = top;
        c[1] = lo;
        c[2] = hi;
        c[3] = x0;
        c[4] = x1;
        c[5] = dtop;
        return true;
    }

    // ---- per-frame play logic ----

    private int run(long now) {
        int wc = gx1 - gx0;
        // Track the background brightness (the game inverts its colours at night).
        int yb = Math.max(0, dTop - dH);
        int[] p = new int[9];
        for (int i = 0; i < 9; i++) p[i] = g(Math.min(w - 1, gx0 + (int) (wc * (0.2 + 0.09 * i))), yb);
        Arrays.sort(p);
        bg = p[4];

        boolean dinoOk = anyFg(dx0, dx1, gy - dH * 3, gy - 1);
        int lineHit = 0;
        for (int i = 0; i < 24; i++) {
            int x = gx0 + (int) (wc * (i + 0.5) / 24);
            if (fg(x, gy) || fg(x, gy + 1)) lineHit++;
        }
        if (!dinoOk || lineHit < 8) {
            if (++miss > 45) {
                calibrated = false;
                gameSeen = false;
                stable = 0;
            }
            return NONE;
        }
        miss = 0;
        gameSeen = true;

        // Nearest obstacle ahead of the dino, in the band between the dino's head and the ground.
        // (High birds fly above the head and are ignored on purpose: the dino runs under them.)
        int xs = dx1 + Math.max(3, dH / 10);
        int xe = Math.min(Math.min(gx1 - 1, w - 1), dx1 + dH * 9);
        int y0 = dTop + Math.max(3, dH / 12), y1 = gy - 2;
        int xo = -1;
        scan:
        for (int x = xs; x <= xe; x++)
            for (int y = y0; y <= y1; y += 2)
                if (fg(x, y)) {
                    xo = x;
                    break scan;
                }
        if (xo < 0) {
            trk = false;
            return NONE;
        }

        // Obstacle speed in px/s, measured from when we first saw this obstacle.
        if (!trk || xo > lastXo + 3) {
            trk = true;
            baseX = xo;
            baseNs = now;
        }
        lastXo = xo;
        double el = (now - baseNs) / 1e9;
        if (el >= 0.08) {
            double est = (baseX - xo) / el;
            if (est > 0) velocity = velocity == 0 ? est : velocity * 0.7 + est * 0.3;
        }
        double v = velocity > 0 ? velocity : 10.2 * dH;

        double ttc = (xo - dx1) / v;
        boolean onGround = anyFg(dx0, dx1, gy - 4, gy - 1);
        if (onGround && ttc <= leadSec && now - lastJumpNs > 350_000_000L) {
            lastJumpNs = now;
            tapX = dx0 + (dx1 - dx0) / 2;
            tapY = dTop + dH / 2;
            return JUMP;
        }
        return NONE;
    }
}
