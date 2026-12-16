package checkengine.core.crash;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Set;
import org.junit.jupiter.api.Test;

/** 0.30: only the kick reasons mods cause are explained; the game's own clear ones are left alone. */
class KickReasonsTest {
    private static final Set<String> MODS = Set.of("demomachines", "demolib");

    @Test
    void aMessageOverTheSizeLimit() {
        KickReasons.Result r = KickReasons.of("Connection Lost\nInternal Exception: io.netty.handler.codec.DecoderException: "
                + "java.io.IOException: Payload may not be larger than 1048576 bytes", MODS);
        assertEquals(KickReasons.Kind.TOO_BIG, r.kind());
        assertNull(r.mod());
        assertEquals(KickReasons.Kind.TOO_BIG, KickReasons.of("Internal Exception: io.netty.handler.codec.DecoderException: "
                + "Badly compressed packet - size of 2101842 is larger than protocol maximum of 2097152", MODS).kind());
        assertEquals(KickReasons.Kind.TOO_BIG, KickReasons.of("Tried to read NBT tag that was too big; tried to allocate: "
                + "2097161 bytes where max allowed: 2097152", MODS).kind());
    }

    @Test
    void aMessageTheGameCouldntRead() {
        KickReasons.Result r = KickReasons.of("Internal Exception: io.netty.handler.codec.DecoderException: "
                + "Failed to decode packet 'clientbound/minecraft:custom_payload'", MODS);
        assertEquals(KickReasons.Kind.UNREADABLE, r.kind());
        assertNull(r.mod(), "minecraft is not a mod");
    }

    @Test
    void theModIsNamedOnlyWhenTheTextNamesItsMessageAndItIsInstalled() {
        assertEquals("demomachines", KickReasons.of("Internal Exception: io.netty.handler.codec.DecoderException: "
                + "Packet demomachines:sync_recipes was larger than I expected, found 12 bytes extra", MODS).mod());
        assertNull(KickReasons.of("io.netty.handler.codec.DecoderException: Packet othermod:sync was larger than I expected",
                MODS).mod(), "not in this game: not named");
        assertNull(KickReasons.of("java.io.IOException: Payload may not be larger than 1048576 bytes", null).mod());
    }

    @Test
    void theGamesOwnClearReasonsAreNotTouched() {
        for (String own : new String[] {"You are banned from this server", "The server is full!", "You are not white-listed on this server!",
                "Timed out", "Disconnected", "Invalid player data", "Kicked by an operator", "Connection refused: no further information",
                "Failed to verify username!", "Outdated client! Please use 1.21.1", "", "demomachines:sync"}) {
            assertNull(KickReasons.of(own, MODS), own);
        }
        assertNull(KickReasons.of(null, MODS));
    }
}
