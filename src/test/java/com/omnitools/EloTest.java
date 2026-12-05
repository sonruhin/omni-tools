package com.omnitools;

import com.omnitools.combat.Combat;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EloTest {
    @Test
    void evenMatchGivesHalfThePool() {
        assertEquals(16, Combat.eloGain(1000, 1000));
    }

    @Test
    void underdogGainsMoreThanFavorite() {
        int underdog = Combat.eloGain(800, 1200);
        int favorite = Combat.eloGain(1200, 800);
        assertTrue(underdog > favorite);
        assertEquals(29, underdog);
        assertEquals(3, favorite);
    }

    @Test
    void alwaysAtLeastOnePoint() {
        assertEquals(1, Combat.eloGain(5000, 0));
    }
}
