package com.omnitools.ported;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * QR code encoder (ISO 18004), byte mode only, versions 1..40. Pure Java, no Minecraft classes.
 * ecc: 0 = L, 1 = M, 2 = Q, 3 = H. dark[y][x] == true means a black module.
 */
final class Qr {
    final int version, size, mask;
    final boolean[][] dark;
    private final boolean[][] fn; // function modules (never masked)

    private static final int[][] ECC_PER_BLOCK = {
            { -1, 7, 10, 15, 20, 26, 18, 20, 24, 30, 18, 20, 24, 26, 30, 22, 24, 28, 30, 28, 28, 28, 28, 30, 30, 26, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30 },
            { -1, 10, 16, 26, 18, 24, 16, 18, 22, 22, 26, 30, 22, 22, 24, 24, 28, 28, 26, 26, 26, 26, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28, 28 },
            { -1, 13, 22, 18, 26, 18, 24, 18, 22, 20, 24, 28, 26, 24, 20, 30, 24, 28, 28, 26, 30, 28, 30, 30, 30, 30, 28, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30 },
            { -1, 17, 28, 22, 16, 22, 28, 26, 26, 24, 28, 24, 28, 22, 24, 24, 30, 28, 28, 26, 28, 30, 24, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30, 30 } };
    private static final int[][] BLOCKS = {
            { -1, 1, 1, 1, 1, 1, 2, 2, 2, 2, 4, 4, 4, 4, 4, 6, 6, 6, 6, 7, 8, 8, 9, 9, 10, 12, 12, 12, 13, 14, 15, 16, 17, 18, 19, 19, 20, 21, 22, 24, 25 },
            { -1, 1, 1, 1, 2, 2, 4, 4, 4, 5, 5, 5, 8, 9, 9, 10, 10, 11, 13, 14, 16, 17, 17, 18, 20, 21, 23, 25, 26, 28, 29, 31, 33, 35, 37, 38, 40, 43, 45, 47, 49 },
            { -1, 1, 1, 2, 2, 4, 4, 6, 6, 8, 8, 8, 10, 12, 16, 12, 17, 16, 18, 21, 20, 23, 23, 25, 27, 29, 34, 34, 35, 38, 40, 43, 45, 48, 51, 53, 56, 59, 62, 65, 68 },
            { -1, 1, 1, 2, 4, 4, 4, 5, 6, 8, 8, 11, 11, 16, 16, 18, 16, 19, 21, 25, 25, 25, 34, 30, 32, 35, 37, 40, 42, 45, 48, 51, 54, 57, 60, 63, 66, 70, 74, 77, 81 } };
    private static final int[] FORMAT_BITS = { 1, 0, 3, 2 };

    private Qr(int version, int ecc, byte[] codewords) {
        this.version = version;
        this.size = version * 4 + 17;
        this.dark = new boolean[size][size];
        this.fn = new boolean[size][size];
        drawFunctionPatterns(ecc);
        drawCodewords(addEccAndInterleave(codewords, version, ecc));
        int best = 0;
        long bestPen = Long.MAX_VALUE;
        for (int m = 0; m < 8; m++) {
            applyMask(m);
            drawFormatBits(ecc, m);
            long pen = penalty();
            if (pen < bestPen) {
                bestPen = pen;
                best = m;
            }
            applyMask(m); // undo (xor)
        }
        applyMask(best);
        drawFormatBits(ecc, best);
        this.mask = best;
    }

    /** Largest byte payload that fits at this ecc level (version 40). */
    static int maxBytes(int ecc) { return dataCodewords(40, ecc) - 3; }

    /** Smallest version that holds n bytes, or -1. */
    static int versionFor(int n, int ecc) {
        for (int v = 1; v <= 40; v++) {
            int cc = v <= 9 ? 8 : 16;
            if (4 + cc + 8 * n <= dataCodewords(v, ecc) * 8) return v;
        }
        return -1;
    }

    static Qr encode(String text, int ecc) {
        byte[] data = text.getBytes(StandardCharsets.UTF_8);
        int v = versionFor(data.length, ecc);
        if (v < 0) throw new IllegalArgumentException("text too long for a QR code");
        List<Boolean> bits = new ArrayList<>();
        put(bits, 4, 4); // byte mode
        put(bits, data.length, v <= 9 ? 8 : 16);
        for (byte b : data) put(bits, b & 0xFF, 8);
        int cap = dataCodewords(v, ecc) * 8;
        put(bits, 0, Math.min(4, cap - bits.size()));
        while (bits.size() % 8 != 0) bits.add(false);
        for (int pad = 0xEC; bits.size() < cap; pad ^= 0xEC ^ 0x11) put(bits, pad, 8);
        byte[] cw = new byte[bits.size() / 8];
        for (int i = 0; i < bits.size(); i++) if (bits.getValue(i)) cw[i >>> 3] |= 1 << (7 - (i & 7));
        return new Qr(v, ecc, cw);
    }

    private static void put(List<Boolean> b, int val, int len) {
        for (int i = len - 1; i >= 0; i--) b.add(((val >>> i) & 1) != 0);
    }

    // ---------- capacity ----------
    private static int rawModules(int ver) {
        int r = (16 * ver + 128) * ver + 64;
        if (ver >= 2) {
            int na = ver / 7 + 2;
            r -= (25 * na - 10) * na - 55;
            if (ver >= 7) r -= 36;
        }
        return r;
    }

    static int dataCodewords(int ver, int ecc) {
        return rawModules(ver) / 8 - ECC_PER_BLOCK[ecc][ver] * BLOCKS[ecc][ver];
    }

    // ---------- reed solomon ----------
    private static int mul(int x, int y) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = (z << 1) ^ ((z >>> 7) * 0x11D);
            z ^= ((y >>> i) & 1) * x;
        }
        return z & 0xFF;
    }

    private static byte[] divisor(int degree) {
        byte[] r = new byte[degree];
        r[degree - 1] = 1;
        int root = 1;
        for (int i = 0; i < degree; i++) {
            for (int j = 0; j < degree; j++) {
                r[j] = (byte) mul(r[j] & 0xFF, root);
                if (j + 1 < degree) r[j] ^= r[j + 1];
            }
            root = mul(root, 0x02);
        }
        return r;
    }

    private static byte[] remainder(byte[] data, byte[] div) {
        byte[] r = new byte[div.length];
        for (byte b : data) {
            int factor = (b ^ r[0]) & 0xFF;
            System.arraycopy(r, 1, r, 0, r.length - 1);
            r[r.length - 1] = 0;
            for (int i = 0; i < r.length; i++) r[i] ^= mul(div[i] & 0xFF, factor);
        }
        return r;
    }

    private static byte[] addEccAndInterleave(byte[] data, int ver, int ecc) {
        int nb = BLOCKS[ecc][ver], el = ECC_PER_BLOCK[ecc][ver];
        int raw = rawModules(ver) / 8;
        int nShort = nb - raw % nb, shortLen = raw / nb;
        byte[][] blocks = new byte[nb][];
        byte[] div = divisor(el);
        for (int i = 0, k = 0; i < nb; i++) {
            int dl = shortLen - el + (i < nShort ? 0 : 1);
            byte[] dat = java.util.Arrays.copyOfRange(data, k, k + dl);
            k += dl;
            byte[] e = remainder(dat, div);
            byte[] blk = new byte[shortLen + 1];
            System.arraycopy(dat, 0, blk, 0, dat.length);
            System.arraycopy(e, 0, blk, blk.length - el, el);
            blocks[i] = blk;
        }
        byte[] out = new byte[raw];
        int n = 0;
        for (int i = 0; i < blocks[0].length; i++) {
            for (int j = 0; j < nb; j++) {
                if (i != shortLen - el || j >= nShort) out[n++] = blocks[j][i];
            }
        }
        return out;
    }

    // ---------- drawing ----------
    private void setFn(int x, int y, boolean d) {
        dark[y][x] = d;
        fn[y][x] = true;
    }

    private void drawFunctionPatterns(int ecc) {
        for (int i = 0; i < size; i++) {
            setFn(6, i, i % 2 == 0);
            setFn(i, 6, i % 2 == 0);
        }
        finder(3, 3);
        finder(size - 4, 3);
        finder(3, size - 4);
        int[] al = alignPositions();
        int n = al.length;
        for (int i = 0; i < n; i++) {
            for (int j = 0; j < n; j++) {
                if (!(i == 0 && j == 0 || i == 0 && j == n - 1 || i == n - 1 && j == 0)) align(al[i], al[j]);
            }
        }
        drawFormatBits(ecc, 0);
        drawVersion();
    }

    private void finder(int cx, int cy) {
        for (int dy = -4; dy <= 4; dy++) {
            for (int dx = -4; dx <= 4; dx++) {
                int d = Math.max(Math.abs(dx), Math.abs(dy));
                int x = cx + dx, y = cy + dy;
                if (x >= 0 && x < size && y >= 0 && y < size) setFn(x, y, d != 2 && d != 4);
            }
        }
    }

    private void align(int cx, int cy) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dx = -2; dx <= 2; dx++) setFn(cx + dx, cy + dy, Math.max(Math.abs(dx), Math.abs(dy)) != 1);
        }
    }

    private int[] alignPositions() {
        if (version == 1) return new int[0];
        int n = version / 7 + 2;
        int step = version == 32 ? 26 : (version * 4 + n * 2 + 1) / (n * 2 - 2) * 2;
        int[] r = new int[n];
        r[0] = 6;
        for (int i = n - 1, pos = size - 7; i >= 1; i--, pos -= step) r[i] = pos;
        return r;
    }

    private static boolean bit(int x, int i) { return ((x >>> i) & 1) != 0; }

    private void drawFormatBits(int ecc, int m) {
        int data = FORMAT_BITS[ecc] << 3 | m;
        int rem = data;
        for (int i = 0; i < 10; i++) rem = (rem << 1) ^ ((rem >>> 9) * 0x537);
        int bits = (data << 10 | rem) ^ 0x5412;
        for (int i = 0; i <= 5; i++) setFn(8, i, bit(bits, i));
        setFn(8, 7, bit(bits, 6));
        setFn(8, 8, bit(bits, 7));
        setFn(7, 8, bit(bits, 8));
        for (int i = 9; i < 15; i++) setFn(14 - i, 8, bit(bits, i));
        for (int i = 0; i < 8; i++) setFn(size - 1 - i, 8, bit(bits, i));
        for (int i = 8; i < 15; i++) setFn(8, size - 15 + i, bit(bits, i));
        setFn(8, size - 8, true);
    }

    private void drawVersion() {
        if (version < 7) return;
        int rem = version;
        for (int i = 0; i < 12; i++) rem = (rem << 1) ^ ((rem >>> 11) * 0x1F25);
        int bits = version << 12 | rem;
        for (int i = 0; i < 18; i++) {
            boolean b = bit(bits, i);
            int a = size - 11 + i % 3, c = i / 3;
            setFn(a, c, b);
            setFn(c, a, b);
        }
    }

    private void drawCodewords(byte[] data) {
        int i = 0;
        for (int right = size - 1; right >= 1; right -= 2) {
            if (right == 6) right = 5;
            for (int vert = 0; vert < size; vert++) {
                for (int j = 0; j < 2; j++) {
                    int x = right - j;
                    boolean up = ((right + 1) & 2) == 0;
                    int y = up ? size - 1 - vert : vert;
                    if (!fn[y][x] && i < data.length * 8) {
                        dark[y][x] = bit(data[i >>> 3], 7 - (i & 7));
                        i++;
                    }
                }
            }
        }
    }

    private void applyMask(int m) {
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                boolean inv;
                switch (m) {
                    case 0: inv = (x + y) % 2 == 0; break;
                    case 1: inv = y % 2 == 0; break;
                    case 2: inv = x % 3 == 0; break;
                    case 3: inv = (x + y) % 3 == 0; break;
                    case 4: inv = (x / 3 + y / 2) % 2 == 0; break;
                    case 5: inv = x * y % 2 + x * y % 3 == 0; break;
                    case 6: inv = (x * y % 2 + x * y % 3) % 2 == 0; break;
                    default: inv = ((x + y) % 2 + x * y % 3) % 2 == 0; break;
                }
                if (inv && !fn[y][x]) dark[y][x] = !dark[y][x];
            }
        }
    }

    private long penalty() {
        long res = 0;
        for (int y = 0; y < size; y++) { // rows: runs and finder-like patterns
            res += runs(true, y);
        }
        for (int x = 0; x < size; x++) res += runs(false, x);
        for (int y = 0; y < size - 1; y++) {
            for (int x = 0; x < size - 1; x++) {
                boolean c = dark[y][x];
                if (c == dark[y][x + 1] && c == dark[y + 1][x] && c == dark[y + 1][x + 1]) res += 3;
            }
        }
        int total = size * size, d = 0;
        for (boolean[] row : dark) for (boolean b : row) if (b) d++;
        int k = (int) ((Math.abs(d * 20L - total * 10L) + total - 1) / total) - 1;
        return res + Math.max(0, k) * 10L;
    }

    private long runs(boolean row, int idx) {
        long res = 0;
        int run = 0;
        boolean prev = false;
        int hist = 0; // last 7 modules as bits
        for (int i = 0; i < size; i++) {
            boolean c = row ? dark[idx][i] : dark[i][idx];
            if (i > 0 && c == prev) {
                run++;
                if (run == 5) res += 3;
                else if (run > 5) res++;
            } else {
                run = 1;
            }
            prev = c;
            hist = ((hist << 1) | (c ? 1 : 0)) & 0x7F;
            if (i >= 6 && (hist == 0b1011101)) {
                boolean before = true, after = true;
                for (int t = 1; t <= 4; t++) {
                    int a = i - 6 - t, b = i + t;
                    if (a >= 0 && (row ? dark[idx][a] : dark[a][idx])) before = false;
                    if (b < size && (row ? dark[idx][b] : dark[b][idx])) after = false;
                }
                if (before || after) res += 40;
            }
        }
        return res;
    }
}
