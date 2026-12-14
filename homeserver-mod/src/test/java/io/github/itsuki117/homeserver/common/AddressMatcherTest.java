package io.github.itsuki117.homeserver.common;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AddressMatcherTest {
    static final List<String> CONFIG = List.of("192.168.11.5", "Home.Example.net:40000", "[fd00::5]:25570");

    @Test
    void lanAddressWithDefaultPort() {
        assertTrue(AddressMatcher.matches("192.168.11.5", 25565, CONFIG));
        assertFalse(AddressMatcher.matches("192.168.11.5", 25566, CONFIG));
    }

    @Test
    void externalAddressIgnoresCaseAndTrailingDot() {
        assertTrue(AddressMatcher.matches("home.example.net.", 40000, CONFIG));
        assertFalse(AddressMatcher.matches("home.example.net", 25565, CONFIG));
    }

    @Test
    void ipv6InBrackets() {
        assertTrue(AddressMatcher.matches("fd00::5", 25570, CONFIG));
    }

    @Test
    void otherServersAreLeftAlone() {
        assertFalse(AddressMatcher.matches("mc.hypixel.net", 25565, CONFIG));
        assertFalse(AddressMatcher.matches("192.168.11.6", 25565, CONFIG));
        assertFalse(AddressMatcher.matches("192.168.11.5", 25565, List.of()));
        assertFalse(AddressMatcher.matches(null, 25565, CONFIG));
    }

    @Test
    void parsing() {
        assertEquals(new AddressMatcher.HostPort("a.b", 25565), AddressMatcher.parse(" A.B "));
        assertEquals(new AddressMatcher.HostPort("a.b", 1), AddressMatcher.parse("a.b:1"));
        assertEquals(new AddressMatcher.HostPort("fd00::1", 25565), AddressMatcher.parse("fd00::1"));
        assertNull(AddressMatcher.parse("a.b:0"));
        assertNull(AddressMatcher.parse("a.b:70000"));
        assertNull(AddressMatcher.parse("a.b:x"));
        assertNull(AddressMatcher.parse("[fd00::1"));
        assertNull(AddressMatcher.parse(""));
        assertNull(AddressMatcher.parse(null));
    }
}
