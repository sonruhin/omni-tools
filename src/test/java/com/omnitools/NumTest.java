package com.omnitools;

import com.omnitools.core.Num;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NumTest {
    @Test
    void formatsCompactNumbers() {
        assertEquals("0", Num.fmt(0));
        assertEquals("999", Num.fmt(999));
        assertEquals("1.5K", Num.fmt(1500));
        assertEquals("23.4K", Num.fmt(23400));
        assertEquals("2.3M", Num.fmt(2_300_000));
        assertEquals("1.2B", Num.fmt(1_200_000_000L));
        assertEquals("-1.5K", Num.fmt(-1500));
    }

    @Test
    void parsesSuffixes() {
        assertEquals(1500, Num.parse("1.5k"));
        assertEquals(2_000_000, Num.parse("2m"));
        assertEquals(1234, Num.parse("1234"));
        assertEquals(-1, Num.parse("nope"));
    }

    @Test
    void durations() {
        assertTrue(Num.duration(3661).contains("1h"));
        assertEquals("45s", Num.duration(45));
    }
}
