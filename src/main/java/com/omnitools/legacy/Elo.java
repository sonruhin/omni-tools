package com.example.omni_tools;

/** Elo rating (K=32, floor 100). Pure Java. */
final class Elo {
    static final int START = 1000, FLOOR = 100, K = 32;

    private Elo() {}

    static double expected(int a, int b) { return 1.0 / (1.0 + Math.pow(10.0, (b - a) / 400.0)); }

    /** Change for rating a against b. score: 1 win, 0.5 draw, 0 loss. mult scales K (anti-farm). */
    static int delta(int a, int b, double score, double mult) {
        return (int) Math.round(K * mult * (score - expected(a, b)));
    }

    static int apply(int rating, int delta) { return Math.max(FLOOR, rating + delta); }

    /** Free-for-all: winner is an index (or -1 for a draw). Each player is compared with the average expectation against the rest. */
    static int[] multi(int[] r, int winner) {
        int n = r.length;
        int[] out = new int[n];
        for (int i = 0; i < n; i++) {
            double exp = 0;
            for (int j = 0; j < n; j++) if (j != i) exp += expected(r[i], r[j]);
            exp = n > 1 ? exp / (n - 1) : 0.5;
            double score = winner < 0 ? 0.5 : (i == winner ? 1 : 0);
            out[i] = apply(r[i], (int) Math.round(K * (score - exp)));
        }
        return out;
    }
}
