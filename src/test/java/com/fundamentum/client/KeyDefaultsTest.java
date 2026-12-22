package com.fundamentum.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Which hotkeys follow their system and which belong to the player or modpack ({@link KeyDefaults}). */
class KeyDefaultsTest {
    private static final String PARTY = "key.fundamentum.party";
    private static final String HOOK = "key.fundamentum.hook";
    private static final String O = "key.keyboard.o";
    private static final String H = "key.keyboard.h";
    private static final String P = "key.keyboard.p";
    private static final String NONE = KeyDefaults.UNBOUND;

    /** Every hotkey that follows a system, with its default. */
    private static final Map<String, String> DEFAULTS = new LinkedHashMap<>();
    static {
        DEFAULTS.put("key.fundamentum.mount", "key.keyboard.v");
        DEFAULTS.put("key.fundamentum.mount_ability", "key.keyboard.g");
        DEFAULTS.put(HOOK, H);
        DEFAULTS.put("key.fundamentum.dodge", "key.keyboard.left.alt");
        DEFAULTS.put("key.fundamentum.summons", "key.keyboard.k");
        DEFAULTS.put("key.fundamentum.hire_orders", "key.keyboard.j");
        DEFAULTS.put(PARTY, O);
        DEFAULTS.put("key.fundamentum.guide", "key.keyboard.g");
    }

    /** The game over several starts: options.txt and hotkeys.json in a folder, and what each key has now. */
    private static final class Game {
        final Path file;
        final Path options;
        final Map<String, String> bound = new LinkedHashMap<>();
        String pack;
        KeyDefaults keys;

        Game(Path dir) {
            this.file = dir.resolve("hotkeys.json");
            this.options = dir.resolve("options.txt");
        }

        /** Writes options.txt as an older version left it. */
        Game old(Map<String, String> keys) throws Exception {
            this.bound.putAll(keys);
            saveOptions();
            return this;
        }

        void saveOptions() throws Exception {
            List<String> lines = new ArrayList<>(List.of("fov:0.0"));
            this.bound.forEach((name, key) -> lines.add("key_" + name + ":" + key));
            Files.write(this.options, lines);
        }

        /** A new start: each key has its options.txt line, else its default. */
        Game start() throws Exception {
            this.keys = KeyDefaults.load(this.file, this.options);
            this.bound.clear();
            this.bound.putAll(DEFAULTS);
            if (Files.exists(this.options)) {
                for (String line : Files.readAllLines(this.options)) {
                    if (line.startsWith("key_")) this.bound.put(line.substring(4, line.indexOf(':')), line.substring(line.indexOf(':') + 1));
                }
            }
            this.keys.survey(DEFAULTS);
            return this;
        }

        /** Looks at every key once with its system on or off, as the client tick does. */
        Game systems(boolean on) throws Exception {
            boolean moved = move(on);
            this.keys.save();
            if (moved) {
                saveOptions();
                this.keys.settled();
                this.keys.save();
            }
            return this;
        }

        boolean move(boolean on) {
            boolean moved = false;
            for (String name : DEFAULTS.keySet()) {
                String to = this.keys.step(name, this.bound.get(name), true, DEFAULTS.get(name), name.equals(PARTY) ? this.pack : null, on);
                if (to == null) continue;
                this.bound.put(name, to);
                moved = true;
            }
            return moved;
        }

        String party() {
            return this.bound.get(PARTY);
        }

        String hook() {
            return this.bound.get(HOOK);
        }
    }

    private static Map<String, String> all(String key) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String name : DEFAULTS.keySet()) out.put(name, key);
        return out;
    }

    @Test
    void newInstallBindsOnlyWhatIsInUse() {
        KeyDefaults k = new KeyDefaults(null, Map.of(), Map.of());
        assertEquals(NONE, k.step(PARTY, O, true, O, null, false));
        assertNull(k.step(HOOK, H, true, H, null, true));
    }

    @Test
    void followsItsSystemWhileThePlayerLeavesItAlone(@TempDir Path dir) throws Exception {
        Game g = new Game(dir).start();
        assertEquals(NONE, g.systems(false).party());
        assertEquals(O, g.systems(true).party());
        assertEquals(NONE, g.start().systems(false).party());
        assertEquals(O, g.start().systems(true).party());
    }

    @Test
    void aKeySetWhileOffStays(@TempDir Path dir) throws Exception {
        Game g = new Game(dir).start().systems(false);
        g.bound.put(PARTY, P);
        assertEquals(P, g.systems(true).party());
        assertEquals(P, g.start().systems(false).party());
    }

    @Test
    void theDefaultKeySetByHandWhileOffStays(@TempDir Path dir) throws Exception {
        Game g = new Game(dir).start().systems(false);
        g.bound.put(PARTY, O);
        g.saveOptions();
        assertEquals(O, g.start().systems(false).party());
        assertEquals(O, g.systems(true).party());
        assertEquals(O, g.systems(false).party());
    }

    @Test
    void aKeyClearedWhileOnStaysCleared(@TempDir Path dir) throws Exception {
        Game g = new Game(dir).start().systems(true);
        g.bound.put(PARTY, NONE);
        g.saveOptions();
        assertEquals(NONE, g.start().systems(false).party());
        assertEquals(NONE, g.systems(true).party());
        assertEquals(NONE, g.start().systems(true).party());
        assertEquals(H, g.hook());
    }

    @Test
    void resetGoesBackToFollowing(@TempDir Path dir) throws Exception {
        Game g = new Game(dir).start().systems(false);
        g.bound.put(PARTY, P);
        g.systems(true);
        g.bound.put(PARTY, O);
        g.keys.reset(PARTY, O, false);
        assertEquals(NONE, g.systems(false).party());
        assertEquals(O, g.systems(true).party());
    }

    @Test
    void aDeletedOptionsFileStartsOver(@TempDir Path dir) throws Exception {
        Game g = new Game(dir).start().systems(true);
        g.bound.put(PARTY, P);
        g.systems(false);
        Files.delete(g.options);
        assertEquals(NONE, g.start().systems(false).party());
        assertEquals(O, g.systems(true).party());
    }

    // ---- the first start after 2.8.0

    @Test
    void updateWithEveryKeyOnItsDefault(@TempDir Path dir) throws Exception {
        Game g = new Game(dir).old(DEFAULTS).start();
        assertEquals(NONE, g.systems(false).party());
        assertEquals(O, g.start().systems(true).party());
        assertEquals(H, g.hook());
    }

    @Test
    void updateWithEveryKeyLeftUnbound(@TempDir Path dir) throws Exception {
        Game g = new Game(dir).old(all(NONE)).start();
        assertEquals(NONE, g.systems(false).party());
        assertEquals(O, g.start().systems(true).party(), "2.8.0 left it unbound, not the player");
        assertEquals(H, g.hook());
    }

    @Test
    void updateWithEveryKeyLeftUnboundAndSystemsAlreadyOn(@TempDir Path dir) throws Exception {
        Game g = new Game(dir).old(all(NONE)).start();
        assertEquals(O, g.systems(true).party());
    }

    @Test
    void updateWithOneCustomKeyAndTheRestLeftUnbound(@TempDir Path dir) throws Exception {
        Map<String, String> old = all(NONE);
        old.put(PARTY, P);
        Game g = new Game(dir).old(old).start();
        assertEquals(P, g.systems(false).party());
        assertEquals(P, g.systems(true).party());
        assertEquals(H, g.hook());
    }

    @Test
    void updateWithOneCustomKeyAndTheRestOnTheirDefaults(@TempDir Path dir) throws Exception {
        Game g = new Game(dir).old(DEFAULTS);
        g.bound.put(PARTY, P);
        g.saveOptions();
        assertEquals(P, g.start().systems(false).party());
        assertEquals(NONE, g.hook());
        assertEquals(P, g.systems(true).party());
        assertEquals(H, g.hook());
    }

    @Test
    void updateKeepsAKeyThePlayerCleared(@TempDir Path dir) throws Exception {
        Game g = new Game(dir).old(DEFAULTS);
        g.bound.put(PARTY, NONE);
        g.saveOptions();
        assertEquals(NONE, g.start().systems(false).party());
        assertEquals(NONE, g.systems(true).party(), "the others are on their defaults, so the player cleared this one");
        assertEquals(H, g.hook());
    }

    @Test
    void updateFromBeforeKeysCouldBeLeftUnbound() {
        // an old version with two keys always bound them, so these were cleared
        KeyDefaults k = new KeyDefaults(null, Map.of(), Map.of(HOOK, NONE, "key.fundamentum.mount", NONE));
        k.survey(DEFAULTS);
        assertNull(k.step(HOOK, NONE, true, H, null, true));
    }

    @Test
    void theDefaultKeyWithCtrlIsThePlayers() {
        KeyDefaults k = new KeyDefaults(null, Map.of(), Map.of(PARTY, O + ":CONTROL"));
        assertNull(k.step(PARTY, O, false, O, null, false));
    }

    // ---- keys a modpack set

    @Test
    void aPackKeyOnTheFirstStartIsNeverMoved(@TempDir Path dir) throws Exception {
        Game g = new Game(dir).start();
        g.bound.put(PARTY, P);      // set after the game made the key and before the first look, with no default changed
        assertEquals(P, g.systems(false).party());
        assertEquals(P, g.systems(true).party());
        assertEquals(P, g.start().systems(false).party());
    }

    @Test
    void aPackDefaultStaysWhetherOrNotTheSystemIsOn(@TempDir Path dir) throws Exception {
        Game g = new Game(dir).start();
        g.pack = P;
        g.bound.put(PARTY, P);
        assertEquals(P, g.systems(false).party());
        assertEquals(P, g.systems(true).party());
        assertEquals(P, g.start().systems(false).party());
        assertEquals(NONE, g.hook(), "the other keys still follow their systems");
    }

    @Test
    void aPackDefaultAddedLaterReachesAKeyStillOnItsDefault(@TempDir Path dir) throws Exception {
        Game g = new Game(dir).start().systems(true);
        g.pack = P;
        assertEquals(P, g.start().systems(true).party());
        assertEquals(P, g.systems(false).party());

        Path other = Files.createDirectory(dir.resolve("off"));
        g = new Game(other).start().systems(false);
        g.pack = P;
        assertEquals(P, g.start().systems(false).party());
    }

    @Test
    void aPackDefaultLeavesThePlayersKeyAlone(@TempDir Path dir) throws Exception {
        Game g = new Game(dir).start().systems(true);
        g.bound.put(PARTY, "key.keyboard.y");
        g.saveOptions();
        g.pack = P;
        assertEquals("key.keyboard.y", g.start().systems(true).party());
    }

    @Test
    void resetToAPackKeyStays(@TempDir Path dir) throws Exception {
        Game g = new Game(dir).start();
        g.pack = P;
        g.bound.put(PARTY, "key.keyboard.y");
        g.systems(true);
        g.bound.put(PARTY, P);
        g.keys.reset(PARTY, P, true);
        assertEquals(P, g.systems(false).party());
        assertEquals(P, g.systems(true).party());
    }

    // ---- lost and half-written files

    @Test
    void aLostRecordWithEverySystemOffStartsOver(@TempDir Path dir) throws Exception {
        Game g = new Game(dir).start().systems(false);
        Files.delete(g.file);
        assertEquals(NONE, g.start().systems(false).party());
        assertEquals(O, g.systems(true).party());
    }

    @Test
    void aLostRecordKeepsThePlayersKeys(@TempDir Path dir) throws Exception {
        Game g = new Game(dir).start().systems(true);
        g.bound.put(PARTY, P);
        g.bound.put(HOOK, NONE);
        g.saveOptions();
        Files.delete(g.file);
        assertEquals(P, g.start().systems(true).party());
        assertEquals(NONE, g.hook());
        assertEquals("key.keyboard.v", g.bound.get("key.fundamentum.mount"));
    }

    @Test
    void aCrashBeforeOptionsAreSavedKeepsTheKeyDefault(@TempDir Path dir) throws Exception {
        for (boolean on : new boolean[] {true, false}) {
            Game g = new Game(Files.createDirectory(dir.resolve("a" + on))).start().systems(!on);
            g.start().move(on);
            g.keys.save();      // and the game dies here
            assertEquals(on ? NONE : O, g.start().party());
            assertEquals(O, g.systems(true).party());
            assertEquals(NONE, g.systems(false).party());
        }
    }

    @Test
    void aCrashAfterOptionsAreSavedKeepsTheKeyDefault(@TempDir Path dir) throws Exception {
        for (boolean on : new boolean[] {true, false}) {
            Game g = new Game(Files.createDirectory(dir.resolve("b" + on))).start().systems(!on);
            g.start().move(on);
            g.keys.save();
            g.saveOptions();    // and the game dies here
            assertEquals(on ? O : NONE, g.start().party());
            assertEquals(NONE, g.systems(false).party());
            assertEquals(O, g.systems(true).party());
        }
    }

    @Test
    void theRecordIsReplacedWhole(@TempDir Path dir) throws Exception {
        Game g = new Game(dir).start().systems(false);
        assertFalse(Files.exists(dir.resolve("hotkeys.json.tmp")));
        Files.writeString(dir.resolve("hotkeys.json.tmp"), "{\"key.fund");     // cut short while writing
        assertEquals(O, g.start().systems(true).party());
        assertFalse(Files.readString(g.file).contains("["), "nothing is left half done");
    }
}
