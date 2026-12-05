package com.omnitools;

import com.omnitools.progression.Skills;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SkillsTest {
    @Test
    void levelStartsAtZero() {
        assertEquals(0, Skills.levelFor(0));
        assertEquals(0, Skills.levelFor(99));
    }

    @Test
    void levelGrowsWithXp() {
        assertEquals(1, Skills.levelFor(100));
        assertEquals(1, Skills.levelFor(214));
        assertEquals(2, Skills.levelFor(215));
        assertTrue(Skills.levelFor(100_000) >= 20);
    }

    @Test
    void xpForLevelMatchesLevelFor() {
        for (int lv = 0; lv <= 20; lv++) {
            int need = Skills.xpForLevel(lv);
            assertTrue(Skills.levelFor(need) >= lv);
        }
    }

    @Test
    void cappedAtOneHundred() {
        assertEquals(100, Skills.levelFor(Integer.MAX_VALUE));
    }
}
