package io.github.itsuki117.homeserver.common;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class ServerListCacheTest {
    @TempDir
    Path dir;

    static ServerListCache.Entry entry(long ping) {
        return new ServerListCache.Entry("{\"text\":\"DeceasedCraft\"}", "{\"text\":\"1.20.1\"}", 763, 10, ping,
                new ServerListCache.Forge("FML3", true, 250, null, false));
    }

    @Test
    void roundTripsThroughTheFile() throws Exception {
        Path f = dir.resolve("config/cache.json");
        ServerListCache c = ServerListCache.load(f);
        assertNull(c.get("192.168.11.5:25565"));
        assertTrue(c.remember("192.168.11.5:25565", entry(12)));
        assertFalse(c.remember("192.168.11.5:25565", entry(12))); // 同じなら書かない
        assertTrue(c.remember("192.168.11.5:25565", entry(15)));

        ServerListCache again = ServerListCache.load(f);
        assertEquals(entry(15), again.get("192.168.11.5:25565"));
    }

    @Test
    void brokenFileStartsEmpty() throws Exception {
        Path f = dir.resolve("cache.json");
        Files.writeString(f, "{ not json");
        assertNull(ServerListCache.load(f).get("x:1"));
    }

    @Test
    void keyUsesNormalizedHostAndPort() {
        assertEquals("home.example.net:40000", ServerListCache.key(AddressMatcher.parse("Home.Example.net.:40000")));
        assertEquals("192.168.11.5:25565", ServerListCache.key(AddressMatcher.parse("192.168.11.5")));
    }
}
