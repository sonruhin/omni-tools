package com.omnitools;

import com.omnitools.core.Cfg;
import com.omnitools.progression.BattlePass;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;

import static org.junit.jupiter.api.Assertions.assertEquals;

class BattlePassTest {
    @BeforeAll
    static void setup() throws IOException {
        Cfg.init(Files.createTempDirectory("omni-cfg"));
    }

    @Test
    void xpCurve() {
        assertEquals(0, BattlePass.xpForLevel(0));
        assertEquals(750, BattlePass.xpForLevel(1));
        assertEquals(1000, BattlePass.xpForLevel(2));
        assertEquals(3000, BattlePass.xpForLevel(10));
    }

    @Test
    void levelFromTotalXp() {
        assertEquals(0, BattlePass.levelFor(0));
        assertEquals(0, BattlePass.levelFor(749));
        assertEquals(1, BattlePass.levelFor(750));
        assertEquals(2, BattlePass.levelFor(1750));
    }
}
