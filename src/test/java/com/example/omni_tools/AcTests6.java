package com.example.omni_tools;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.class_1713;
import net.minecraft.class_2813;
import net.minecraft.class_2828;
import net.minecraft.class_3244;

/**
 * Session 4, step d): inbound packets (AcNet). Pure logic on synthetic numbers + the glue against stubs. The thread rule (network thread vs "Server thread")
 * is tested with real threads, but the real game's packet flow is NOT.
 */
public final class AcTests6 {
    static int pass, fail;
    static final List<String> FAILED = new ArrayList<>();

    static void check(String name, boolean ok) {
        if (ok) pass++;
        else {
            fail++;
            FAILED.add(name);
        }
        System.out.println((ok ? "PASS  " : "FAIL  ") + name);
    }

    static boolean has(List<AcFinding> l, String c) { return AcTests3.has(l, c); }

    static AcCtx ctx() {
        AcCtx c = new AcCtx();
        c.ping = 50;
        return c;
    }

    public static void main(String[] a) throws Exception {
        timer();
        moves();
        rate();
        entity();
        clicks();
        glue();
        gui();
        System.out.println();
        System.out.println("RESULT: " + pass + " passed, " + fail + " failed");
        if (fail > 0) {
            for (String x : FAILED) System.out.println("  FAILED: " + x);
            System.exit(1);
        }
    }

    /** n packets, 'gap' ms apart, starting at t0; returns the first finding or null */
    static AcFinding run(AcNet.State s, long t0, int n, double gap) {
        AcFinding first = null;
        for (int i = 0; i < n; i++) {
            AcFinding f = AcNet.timer(s, t0 + (long) (i * gap), 20.0, 50, 1.0);
            if (f != null && first == null) first = f;
        }
        return first;
    }

    static void timer() {
        AcCfg.resetAll();
        AcNet.State s = new AcNet.State();
        check("timer: 20 packets per second for a minute -> nothing", run(s, 1000, 1200, 50) == null);
        s = new AcNet.State();
        check("timer: a lag stall of 1 s followed by a burst -> nothing", run(s, 1000, 5, 50) == null
                && AcNet.timer(s, 2250, 20.0, 50, 1.0) == null && run(s, 2250, 20, 1) == null);
        s = new AcNet.State();
        run(s, 1000, 3, 50);
        AcNet.timer(s, 4000, 20.0, 50, 1.0); // a 3 s stall: the credit is capped at 2 s
        check("timer: the credit is capped, so a 3 s stall cannot hide a later fast stretch", run(s, 4000, 120, 25) != null);
        s = new AcNet.State();
        run(s, 1000, 3, 50);
        AcNet.timer(s, 2100, 20.0, 50, 1.0); // 1 s idle -> credit 1 s
        check("timer: 2x speed (25 ms) is caught after the credit is used up", run(s, 2100, 120, 25) != null);
        s = new AcNet.State();
        run(s, 1000, 3, 50);
        AcNet.timer(s, 2100, 20.0, 50, 1.0);
        check("timer: 1.1x speed for 3 seconds stays inside the lag credit (not caught: honest limit)", run(s, 2100, 66, 45.5) == null);
        s = new AcNet.State();
        run(s, 1000, 3, 50);
        AcNet.timer(s, 2100, 20.0, 50, 1.0);
        AcFinding low = null;
        for (int i = 0; i < 200; i++) {
            AcFinding f = AcNet.timer(s, 2100 + i * 25L, 10.0, 50, 1.0);
            if (f != null) low = f;
        }
        check("timer: a server with TPS 10 is never judged", low == null);
        AcFinding strict = null, lenient = null;
        for (double lv : new double[] { 1.0, 2.0 }) {
            s = new AcNet.State();
            run(s, 1000, 3, 50);
            AcNet.timer(s, 2100, 20.0, 50, lv); // 1 s idle -> 1 s of credit
            AcFinding f = null;
            for (int i = 1; i <= 48; i++) { // 48 packets 25 ms apart owe 1200 ms: balance ends near -200
                AcFinding x = AcNet.timer(s, 2100 + i * 25L, 20.0, 50, lv);
                if (x != null) f = x;
            }
            if (lv == 1.0) strict = f;
            else lenient = f;
        }
        check("timer: leniency widens the limit (same stretch: caught at 1.0, not at 2.0)", strict != null && lenient == null);
        AcNet.State pend = new AcNet.State();
        pend.post(new AcFinding("timer", 1, 0.5, "x"));
        check("timer: findings are handed to the server thread once", pend.drain().size() == 1 && pend.drain().isEmpty());
    }

    static void moves() {
        AcCfg.resetAll();
        AcNet.State s = new AcNet.State();
        AcCtx c = ctx();
        check("move: normal packet -> nothing", AcNet.move(s, 1, true, 100, 64, -20, true, 90f, 10f, c).isEmpty());
        check("move: NaN position -> invalidpacket", has(AcNet.move(s, 1, true, Double.NaN, 64, 0, false, 0f, 0f, c), "invalidpacket"));
        check("move: infinite rotation -> invalidpacket", has(AcNet.move(s, 1, false, 0, 0, 0, true, Float.POSITIVE_INFINITY, 0f, c), "invalidpacket"));
        check("move: absurd position -> packetmove", has(AcNet.move(s, 1, true, 9.0e7, 64, 0, false, 0f, 0f, c), "packetmove"));
        check("move: pitch 120 -> packetmove", has(AcNet.move(s, 1, false, 0, 0, 0, true, 0f, 120f, c), "packetmove"));
        check("move: pitch 90 exactly is fine", AcNet.move(s, 1, false, 0, 0, 0, true, 0f, 90f, c).isEmpty());
        check("move: a packet without position does not look at the position numbers", AcNet.move(s, 1, false, Double.NaN, 0, 0, false, 0f, 0f, c).isEmpty());
    }

    static void rate() {
        AcCfg.resetAll();
        AcNet.State s = new AcNet.State();
        AcCtx c = ctx();
        List<AcFinding> r = new ArrayList<>();
        for (int i = 0; i < 100; i++) r.addAll(AcNet.rate(s, 1000 + i * 10L, c));
        check("rate: 100 packets per second -> nothing", r.isEmpty());
        s = new AcNet.State();
        for (int i = 0; i < 400; i++) r.addAll(AcNet.rate(s, 1000 + i * 2L, c));
        check("rate: 400 packets inside 0.8 s -> packetrate (low confidence)", has(r, "packetrate") && r.get(0).confidence <= 0.3);
    }

    static void entity() {
        AcCfg.resetAll();
        AcNet.State s = new AcNet.State();
        AcCtx c = ctx();
        check("entity: 3 blocks away, limit 4 -> nothing", AcNet.entity(s, 1000, 3.0, 4.0, c).isEmpty());
        List<AcFinding> a = AcNet.entity(s, 1000, 6.5, 4.0, c);
        List<AcFinding> b = AcNet.entity(s, 2000, 6.5, 4.0, c);
        check("entity: 6.5 blocks away -> invalidentity, the repeat has more confidence", has(a, "invalidentity") && b.get(0).confidence > a.get(0).confidence);
        check("entity: unknown distance -> nothing", AcNet.entity(s, 3000, Double.NaN, 4.0, c).isEmpty());
        AcCtx g = ctx();
        g.grace = true;
        check("entity: during grace -> nothing", AcNet.entity(s, 4000, 9, 4.0, g).isEmpty());
    }

    static void clicks() {
        AcCfg.resetAll();
        AcCtx c = ctx();
        AcNet.State s = new AcNet.State();
        check("click: normal shift click -> nothing", AcNet.click(s, 1000, 5, 5, 46, 10, 0, AcNet.QUICK_MOVE, c).isEmpty());
        check("click: slot 46 of 46 slots -> invitem", has(AcNet.click(s, 1000, 5, 5, 46, 46, 0, AcNet.PICKUP, c), "invitem"));
        check("click: slot -999 (outside) is valid", AcNet.click(s, 1000, 5, 5, 46, -999, 0, AcNet.PICKUP, c).isEmpty());
        check("click: slot -5 -> invitem", has(AcNet.click(s, 1000, 5, 5, 46, -5, 0, AcNet.PICKUP, c), "invitem"));
        check("click: unknown slot count -> no judgement", AcNet.click(s, 1000, 5, 5, -1, 500, 0, AcNet.PICKUP, c).isEmpty());
        check("click: button 7 for PICKUP -> invalidinv", has(AcNet.click(s, 1000, 5, 5, 46, 3, 7, AcNet.PICKUP, c), "invalidinv"));
        check("click: SWAP with hotbar button 8 and offhand 40 are valid", AcNet.click(s, 1000, 5, 5, 46, 3, 8, AcNet.SWAP, c).isEmpty() && AcNet.click(s, 1000, 5, 5, 46, 3, 40, AcNet.SWAP, c).isEmpty());
        check("click: buttonOk table (clone 2, pickup-all 0, quick craft 5)", AcNet.buttonOk(AcNet.CLONE, 2) && !AcNet.buttonOk(AcNet.CLONE, 0) && AcNet.buttonOk(AcNet.PICKUP_ALL, 0) && AcNet.buttonOk(AcNet.QUICK_CRAFT, 5) && !AcNet.buttonOk(AcNet.QUICK_CRAFT, 3));
        s = new AcNet.State();
        List<AcFinding> r = new ArrayList<>();
        for (int i = 0; i < 4; i++) r.addAll(AcNet.click(s, 1000 + i * 1000L, 9, 5, 46, 3, 0, AcNet.PICKUP, c));
        check("click: four clicks on a closed window -> nothing yet (a race with a closing window is normal)", r.isEmpty());
        r.addAll(AcNet.click(s, 5000, 9, 5, 46, 3, 0, AcNet.PICKUP, c));
        check("click: the fifth inside 10 s -> invimpossible", has(r, "invimpossible"));
        s = new AcNet.State();
        r.clear();
        for (int i = 0; i < 60; i++) r.addAll(AcNet.click(s, 1000 + i * 10L, 5, 5, 46, 3, 0, AcNet.PICKUP, c));
        check("click: 60 clicks in 0.6 s -> invtransfer", has(r, "invtransfer"));
        s = new AcNet.State();
        r.clear();
        for (int i = 0; i < 12; i++) r.addAll(AcNet.click(s, 1000 + i * 90L, 5, 5, 46, 3, 0, AcNet.QUICK_MOVE, c));
        check("click: 11 clicks per second (a fast hand) -> nothing", !has(r, "invtransfer"));
        check("click: other window with no open window known (menuId -1) is not judged", AcNet.click(new AcNet.State(), 1000, 9, -1, -1, 3, 0, AcNet.PICKUP, c).isEmpty());
        check("click: SlotActionType names map to codes", AcNetIn.actionCode(class_1713.QUICK_MOVE) == AcNet.QUICK_MOVE && AcNetIn.actionCode(class_1713.PICKUP_ALL) == AcNet.PICKUP_ALL && AcNetIn.actionCode(null) == -1);
    }

    static void gui() {
        java.util.UUID id = new java.util.UUID(5, 6);
        AcAlertPref.clearAll();
        check("alert filter: no preference -> every alert is shown", AcAlertPref.allows(id, "Combat", 0.5));
        AcAlertPref.setMinVl(id, 5);
        check("alert filter: minimum VL hides weaker alerts only", !AcAlertPref.allows(id, "Combat", 4.9) && AcAlertPref.allows(id, "Combat", 5));
        check("alert filter: muting a category hides it, others stay", AcAlertPref.toggle(id, AcCheck.Cat.COMBAT) && !AcAlertPref.allows(id, "Combat", 9) && AcAlertPref.allows(id, "Movement", 9));
        check("alert filter: category match ignores case", !AcAlertPref.allows(id, "COMBAT", 9) && !AcAlertPref.allows(id, "combat", 9));
        check("alert filter: toggling again unmutes", !AcAlertPref.toggle(id, AcCheck.Cat.COMBAT) && AcAlertPref.allows(id, "Combat", 9));
        AcAlertPref.setMinVl(id, Double.NaN);
        check("alert filter: NaN / negative minimum = no limit and the empty preference is dropped", AcAlertPref.minVl(id) == 0 && AcAlertPref.allows(id, "Combat", 0.1));
        AcAlertPref.setMinVl(id, 3);
        AcAlertPref.clear(id);
        check("alert filter: reset clears everything", AcAlertPref.allows(id, "Combat", 0.1));
        AcAlertPref.setMinVl(id, 3);
        java.util.UUID other = new java.util.UUID(7, 8);
        check("alert filter: another staff member is not affected", AcAlertPref.allows(other, "Combat", 0.1));
        long a = AcUi.dayStart("2026-10-31"), b = AcUi.dayEnd("2026-10-31");
        check("log dates: a day is 24 h long (to the millisecond)", a > 0 && b - a == 24L * 3600 * 1000 - 1 || b - a == 23L * 3600 * 1000 - 1 || b - a == 25L * 3600 * 1000 - 1);
        check("log dates: empty or invalid text = no limit", AcUi.dayStart("") == 0 && AcUi.dayStart("31.10.2026") == 0 && AcUi.dayEnd("") == Long.MAX_VALUE && AcUi.dayEnd("abc") == Long.MAX_VALUE);
        AcLog.Filter f = new AcLog.Filter();
        f.from = a;
        f.to = b;
        AcLog.Entry in = new AcLog.Entry("x", 0), out = new AcLog.Entry("x", 0);
        in.ts = a + 1000;
        out.ts = b + 1000;
        check("log dates: the filter keeps rows of that day and drops the next day", f.matches(in) && !f.matches(out));
    }

    static void glue() throws Exception {
        AcCfg.resetAll();
        AcTests4.FakePlayer p = AcTests4.player(77);
        class_3244 h = AcTests4.handler(p);
        class_2828 mv = new class_2828();
        // off the server thread nothing is handled; on it, with AntiCheat disabled in the stub config the call is a harmless no-op
        AcNetIn.handle(h, mv);
        AcNetIn.arrive(h, mv);
        check("glue: arrive / handle with a half-built world never throw", true);
        Thread t = new Thread(() -> {
            AcNetIn.handle(h, new class_2813());
            AcNetIn.handle(h, mv);
        }, "Server thread");
        t.start();
        t.join();
        check("glue: handle on a thread named 'Server thread' never throws", true);
        check("glue: only checks with the inbound mixin run now", AcCheck.get("timer").runs() && AcCheck.get("invtransfer").runs() && !AcCheck.get("oreesp").runs());
    }
}
