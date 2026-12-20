import com.dinobot.DinoVision;

import java.nio.ByteBuffer;
import java.util.*;

/**
 * Closed-loop test: a simulation of Chrome's dino game (real physics constants and collision
 * boxes) is rendered to RGBA pixels, fed to DinoVision, and its JUMP/TAP_START answers are
 * applied back to the game after a realistic tap latency.
 *
 * Run: javac -d out app/src/main/java/com/dinobot/DinoVision.java tools/SimTest.java && java -cp out SimTest [lead] [latencyMs] [minutes]
 */
public class SimTest {
    static final int W = 900, H = 240, CX = 75, CY = 30, RS = W * 4 + 8;
    static final double S = 1.25;
    static int BG = 247;
    static int FGV = 83, CLOUDV = 225;
    static final int[][] DINO = {{22, 0, 17, 16}, {1, 18, 30, 9}, {10, 35, 14, 8}, {1, 24, 29, 5}, {5, 30, 21, 4}, {9, 34, 15, 4}};
    static final int[][] CACT_S = {{0, 7, 5, 27}, {4, 0, 6, 34}, {10, 4, 7, 14}};
    static final int[][] CACT_L = {{0, 12, 7, 38}, {8, 0, 7, 49}, {13, 10, 10, 38}};
    static final int[][] BIRD = {{15, 15, 16, 5}, {18, 21, 24, 6}, {2, 14, 4, 3}, {6, 10, 10, 9}, {10, 8, 6, 9}};

    static class Ob {
        double x, off;
        int y, w, n, unit, gap, kind;
        int[][] boxes;
    }

    static class Game {
        final Random r;
        double speed = 6, vy;
        int yTop = 93, frame, overFrames, crashes, flap;
        boolean jumping, reachedMin, over;
        List<Ob> obs = new ArrayList<>();
        String lastCrash = "";

        Game(Random r) { this.r = r; }

        void restart() {
            speed = 6; yTop = 93; vy = 0; jumping = false; reachedMin = false; over = false;
            obs.clear(); frame = 0; overFrames = 0;
        }

        void tap() {
            if (over) { if (overFrames > 72) restart(); return; }
            if (!jumping) { jumping = true; vy = -(10 + speed / 10); reachedMin = false; }
        }

        void spawn() {
            Ob o = new Ob();
            int t = r.nextInt(3);
            if (t == 2 && speed < 8.5) t = r.nextInt(2);
            o.kind = t;
            int minGap;
            if (t == 2) {
                o.unit = 46; o.n = 1; o.w = 46; o.boxes = BIRD; minGap = 150;
                o.y = new int[]{100, 75, 50}[r.nextInt(3)];
                o.off = r.nextBoolean() ? 0.8 : -0.8;
            } else {
                o.unit = t == 0 ? 17 : 25;
                o.boxes = t == 0 ? CACT_S : CACT_L;
                o.y = t == 0 ? 105 : 90;
                int multiple = t == 0 ? 4 : 7;
                o.n = 1 + r.nextInt(3);
                if (o.n > 1 && speed < multiple) o.n = 1;
                o.w = o.unit * o.n;
                minGap = 120;
            }
            o.x = 600;
            int mg = (int) Math.round(o.w * speed + minGap * 0.6);
            o.gap = mg + r.nextInt((int) Math.round(mg * 0.5) + 1);
            obs.add(o);
        }

        void step() {
            frame++;
            if (over) { overFrames++; return; }
            flap++;
            if (jumping) {
                yTop += Math.round(vy);
                vy += 0.6;
                if (yTop < 63) reachedMin = true;
                if (yTop < 30 && reachedMin && vy < -5) vy = -5;
                if (yTop > 93) { yTop = 93; jumping = false; vy = 0; }
            }
            speed = Math.min(13, speed + 0.001);
            for (Ob o : obs) o.x -= Math.floor(speed + o.off);
            obs.removeIf(o -> o.x + o.w < 0);
            if (frame > 100) {
                if (obs.isEmpty() || obs.get(obs.size() - 1).x + obs.get(obs.size() - 1).w + obs.get(obs.size() - 1).gap < 600) spawn();
            }
            for (Ob o : obs) if (hit(o)) {
                over = true; overFrames = 0; crashes++;
                lastCrash = (o.kind == 2 ? "bird@" + o.y : o.kind == 0 ? "smallcactus x" + o.n : "largecactus x" + o.n)
                        + (jumping ? " (airborne)" : " (on ground)") + " speed " + (int) speed;
                break;
            }
        }

        boolean hit(Ob o) {
            if (o.x > 50 + 45 || o.x + o.w < 50) return false;
            for (int[] d : DINO)
                for (int i = 0; i < o.n; i++)
                    for (int[] bx : o.boxes) {
                        int ox = (int) o.x + i * o.unit + bx[0], oy = o.y + bx[1];
                        int dx = 50 + d[0], dy = yTop + d[1];
                        if (dx < ox + bx[2] && dx + d[2] > ox && dy < oy + bx[3] && dy + d[3] > oy) return true;
                    }
            return false;
        }
    }

    static void rect(byte[] a, double x, double y, double w, double h, int v) {
        int x0 = CX + (int) Math.round(x * S), y0 = CY + (int) Math.round(y * S);
        int x1 = Math.max(x0 + 1, CX + (int) Math.round((x + w) * S)), y1 = Math.max(y0 + 1, CY + (int) Math.round((y + h) * S));
        for (int yy = Math.max(0, y0); yy < Math.min(H, y1); yy++)
            for (int xx = Math.max(0, x0); xx < Math.min(W, x1); xx++) {
                int i = yy * RS + xx * 4;
                a[i] = a[i + 1] = a[i + 2] = (byte) v;
                a[i + 3] = (byte) 255;
            }
    }

    static void render(Game g, byte[] a, byte[] tmpl, int[] bumps, boolean night) {
        System.arraycopy(tmpl, 0, a, 0, a.length);
        int fgv = FGV;
        rect(a, 0, 138, 600, 2, fgv);
        double scroll = g.frame * g.speed;
        for (int i = 0; i < bumps.length; i += 2) {
            double bx = ((bumps[i] - scroll) % 1200 + 1200) % 1200;
            if (bx < 600) rect(a, bx, 142 + (bumps[i + 1] % 4) * 2, 3 + bumps[i + 1] % 6, 1, fgv);
        }
        for (int i = 0; i < 3; i++) {
            double cx = ((i * 260 + 60 - g.frame * 0.5) % 800 + 800) % 800;
            if (cx < 560) rect(a, cx, 25 + i * 15, 46, 12, CLOUDV);
        }
        rect(a, 480, 5, 12, 10, fgv); rect(a, 498, 5, 12, 10, fgv); rect(a, 516, 5, 12, 10, fgv);
        rect(a, 534, 5, 12, 10, fgv); rect(a, 552, 5, 12, 10, fgv);
        for (int i = 0; i < DINO.length; i++) {
            if (i == 2) continue;
            int[] d = DINO[i];
            rect(a, 50 + d[0], g.yTop + d[1], d[2], d[3], fgv);
        }
        int ph = (g.flap / 6) % 2;
        if (g.jumping) {
            rect(a, 60, g.yTop + 35, 6, 10, fgv); rect(a, 68, g.yTop + 35, 6, 10, fgv);
        } else {
            rect(a, 60, g.yTop + 35, 6, ph == 0 ? 10 : 6, fgv); rect(a, 68, g.yTop + 35, 6, ph == 0 ? 6 : 10, fgv);
        }
        for (Ob o : g.obs) {
            for (int i = 0; i < o.n; i++)
                for (int[] b : o.boxes) rect(a, o.x + i * o.unit + b[0], o.y + b[1], b[2], b[3], fgv);
            if (o.kind == 2) {
                if ((g.flap / 8) % 2 == 0) rect(a, o.x + 18, o.y + 0, 12, 10, fgv);
                else rect(a, o.x + 18, o.y + 28, 12, 10, fgv);
            }
        }
    }

    static long[] run(long seed, double lead, int latMs, int frames, boolean verbose) {
        Random r = new Random(seed);
        Game g = new Game(r);
        DinoVision v = new DinoVision();
        v.leadSec = lead;
        byte[] fb = new byte[RS * H], tmpl = new byte[RS * H];
        for (int i = 0; i < tmpl.length; i += 4) { tmpl[i] = tmpl[i + 1] = tmpl[i + 2] = (byte) BG; tmpl[i + 3] = (byte) 255; }
        int[] bumps = new int[80];
        for (int i = 0; i < bumps.length; i += 2) { bumps[i] = r.nextInt(1200); bumps[i + 1] = r.nextInt(100); }
        long dueTap = -1;
        long jumps = 0, restarts = 0;
        Map<String, Integer> causes = new TreeMap<>();
        int firstCal = -1;
        for (int f = 0; f < frames; f++) {
            long now = f * 16_666_667L;
            if (dueTap >= 0 && now >= dueTap) { g.tap(); dueTap = -1; }
            boolean was = g.over;
            int cr = g.crashes;
            g.step();
            if (g.crashes > cr) causes.merge(g.lastCrash, 1, Integer::sum);
            int act;
            if (!g.over || !was) {
                render(g, fb, tmpl, bumps, false);
                act = v.process(ByteBuffer.wrap(fb), W, H, RS, 4, now);
                if (firstCal < 0 && v.calibrated) firstCal = f;
            } else act = v.tick(now);
            if (act != 0 && dueTap < 0) {
                dueTap = now + (latMs + r.nextInt(40) - 20) * 1_000_000L;
                if (act == DinoVision.JUMP) jumps++; else restarts++;
            }
        }
        if (verbose) { System.out.println("  causes: " + causes); }
        return new long[]{g.crashes, jumps, restarts, firstCal};
    }

    public static void main(String[] a) {
        double lead = a.length > 0 ? Double.parseDouble(a[0]) : 0.28;
        int lat = a.length > 1 ? Integer.parseInt(a[1]) : 70;
        int minutes = a.length > 2 ? Integer.parseInt(a[2]) : 5;
        int frames = minutes * 3600;
        if (a.length > 3 && a[3].equals("dark")) { BG = 33; FGV = 172; CLOUDV = 55; }
        long crashes = 0;
        for (long seed = 1; seed <= 4; seed++) {
            long[] res = run(seed, lead, lat, frames, true);
            System.out.println("seed " + seed + ": crashes=" + res[0] + " jumps=" + res[1] + " restartTaps=" + res[2] + " calibratedAtFrame=" + res[3]);
            crashes += res[0];
        }
        System.out.println("lead=" + lead + " latency=" + lat + "ms  total crashes over " + (4 * minutes) + " min of play: " + crashes);
    }
}
