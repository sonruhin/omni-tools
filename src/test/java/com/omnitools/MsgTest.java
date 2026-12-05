package com.omnitools;

import com.omnitools.core.Msg;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MsgTest {
    @Test
    void stripsLegacyAndTagCodes() {
        assertEquals("Hello World", Msg.strip("&aHello <gradient:#fff>World</gradient>"));
        assertEquals("", Msg.strip(null));
    }

    @Test
    void hexLerp() {
        assertEquals(0x808080, Msg.lerp(0x000000, 0xFFFFFF, 0.5));
        assertEquals(0x000000, Msg.lerp(0x000000, 0xFFFFFF, 0.0));
        assertEquals(0xFFFFFF, Msg.lerp(0x000000, 0xFFFFFF, 1.0));
    }

    @Test
    void placeholders() {
        assertEquals("Steve 3/20 1.5K",
                Msg.placeholders("%player% %online%/%max% %coins%", "Steve", 3, 20, 1500));
    }
}
