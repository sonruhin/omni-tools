package com.example.omni_tools;

import java.util.ArrayList;
import java.util.List;

/** Session 8: anti-xray logic (AcXray) and Invalid Packet State. Pure logic on synthetic data: no chunk, no game. */
public final class AcTests13 {
    static int pass, fail;
    static final List<String> FAILED = new ArrayList<>();

    static void check(String name, boolean ok) {
        if (ok) pass++;
        else { fail++; FAILED.add(name); }
        System.out.println((ok ? "PASS  " : "FAIL  ") + name);
    }

    /** 16x16x16 of stone; ores / air are punched in by the test. 0 stone, 1 ore, 2 air, 3 transparent solid (glass). */
    static AcXray.Section sec(int[] b) {
        return new AcXray.Section() {
            public boolean ore(int x, int y, int z) { return b[x | y << 4 | z << 8] == 1; }

            public boolean opaque(int x, int y, int z) { int v = b[x | y << 4 | z << 8]; return v == 0 || v == 1; }
        };
    }

    static int at(int x, int y, int z) { return x | y << 4 | z << 8; }

    static void ores() {
        int[] b = new int[4096];
        b[at(8, 8, 8)] = 1;
        List<int[]> h = AcXray.hide(sec(b));
        check("xray: an ore buried in stone is hidden", h.size() == 1 && h.get(0)[0] == 8 && h.get(0)[1] == 8 && h.get(0)[2] == 8);
        b[at(8, 9, 8)] = 2;
        check("xray: an ore touching air stays visible", AcXray.hide(sec(b)).isEmpty());
        b[at(8, 9, 8)] = 3;
        check("xray: an ore touching glass / a see-through block stays visible", AcXray.hide(sec(b)).isEmpty());
        b[at(8, 9, 8)] = 0;
        b[at(0, 5, 5)] = 1;
        b[at(15, 5, 5)] = 1;
        b[at(5, 0, 5)] = 1;
        b[at(5, 15, 5)] = 1;
        b[at(5, 5, 0)] = 1;
        b[at(5, 5, 15)] = 1;
        check("xray: ores on a section border are never hidden", AcXray.hide(sec(b)).size() == 1);
        int[] v = new int[4096];
        v[at(4, 4, 4)] = 1;
        v[at(5, 4, 4)] = 1;
        v[at(3, 4, 4)] = 1;
        List<int[]> vein = AcXray.hide(sec(v));
        check("xray: a buried vein is hidden entirely", vein.size() == 3);
        boolean copiesStone = true;
        for (int[] e : vein) {
            int nx = e[0] + AcXray.DIRS[e[3]][0], ny = e[1] + AcXray.DIRS[e[3]][1], nz = e[2] + AcXray.DIRS[e[3]][2];
            copiesStone &= v[at(nx, ny, nz)] == 0;
        }
        check("xray: the replacement is always a non-ore neighbour", copiesStone);
        int[] solid = new int[4096];
        java.util.Arrays.fill(solid, 1);
        check("xray: a section of nothing but ore has nothing to copy: left alone", AcXray.hide(sec(solid)).isEmpty());
        check("xray: an empty section hides nothing", AcXray.hide(sec(new int[4096])).isEmpty());
    }

    static void entities() {
        AcXray.EntityVis x = new AcXray.EntityVis();
        check("esp: starts visible", !x.hidden);
        check("esp: out of sight for less than the delay stays visible", !x.update(false, 30, 12, 1000, 400) && !x.update(false, 30, 12, 1300, 400));
        check("esp: out of sight for the delay is hidden", x.update(false, 30, 12, 1400, 400));
        check("esp: stays hidden while out of sight", x.update(false, 30, 12, 5000, 400));
        check("esp: shown again at once when visible", !x.update(true, 30, 12, 5050, 400));
        AcXray.EntityVis n = new AcXray.EntityVis();
        n.update(false, 5, 12, 1000, 0);
        check("esp: a close player is never hidden", !n.update(false, 5, 12, 2000, 0));
        AcXray.EntityVis f = new AcXray.EntityVis();
        f.update(false, 30, 12, 1000, 400);
        f.update(true, 30, 12, 1200, 400);
        check("esp: a peek resets the delay", !f.update(false, 30, 12, 1500, 400));
    }

    static AcCtx ctx() { return new AcCtx(); }

    static void state() {
        AcCfg.resetAll();
        AcNet.State s = new AcNet.State();
        List<AcFinding> all = new ArrayList<>();
        for (int i = 0; i < 12; i++) all.addAll(AcNet.state(s, 1000 + i * 200L, true, false, ctx()));
        check("state: packets right after death (in flight) are ignored", all.isEmpty());
        for (int i = 0; i < 6; i++) all.addAll(AcNet.state(s, 4000 + i * 200L, true, false, ctx()));
        check("state: 5 action packets later than 1.5 s into death are reported", AcTests.has(all, "packetstate"));
        AcNet.State a = new AcNet.State();
        List<AcFinding> alive = new ArrayList<>();
        for (int i = 0; i < 60; i++) alive.addAll(AcNet.state(a, 1000 + i * 100L, false, false, ctx()));
        check("state: a living player is never reported", alive.isEmpty());
        AcNet.State z = new AcNet.State();
        List<AcFinding> sl = new ArrayList<>();
        for (int i = 0; i < 40; i++) sl.addAll(AcNet.state(z, 1000 + i * 150L, false, true, ctx()));
        check("state: action packets while asleep are reported", AcTests.has(sl, "packetstate"));
        AcNet.State g = new AcNet.State();
        AcCtx c = ctx();
        c.grace = true;
        List<AcFinding> gr = new ArrayList<>();
        for (int i = 0; i < 40; i++) gr.addAll(AcNet.state(g, 1000 + i * 150L, true, false, c));
        check("state: grace period never judges", gr.isEmpty());
        AcNet.State r = new AcNet.State();
        List<AcFinding> res = new ArrayList<>();
        for (int i = 0; i < 12; i++) res.addAll(AcNet.state(r, 1000 + i * 200L, true, false, ctx()));
        AcNet.state(r, 4000, false, false, ctx());
        for (int i = 0; i < 7; i++) res.addAll(AcNet.state(r, 4100 + i * 200L, true, false, ctx()));
        check("state: respawn restarts the 1.5 s allowance", res.isEmpty());
        check("state: the check now has detection logic", AcCheck.get("packetstate").runs());
    }

    public static void main(String[] a) {
        ores();
        entities();
        state();
        System.out.println("\nRESULT: " + pass + " passed, " + fail + " failed");
        if (fail > 0) {
            System.out.println("FAILED: " + FAILED);
            System.exit(1);
        }
    }
}
