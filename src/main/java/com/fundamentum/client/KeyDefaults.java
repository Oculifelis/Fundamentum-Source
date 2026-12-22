package com.fundamentum.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tells a hotkey still at its default from one a player or modpack set. The game writes every key into options.txt,
 * default or not, so {@code config/fundamentum/fundamentum/hotkeys.json} keeps what Fundamentum last put on each key.
 * While the key still has that, it follows its system; once it differs, someone changed it and it is theirs until Reset.
 *
 * <p>With nothing kept yet (the first run of 2.8.0.2, or a lost file), only options.txt can tell:
 * <ul>
 * <li>A key on its default counts as default. If the player had picked that same key nothing is lost: it comes back
 * whenever its system is on, and does nothing otherwise.</li>
 * <li>An unbound key counts as default only when 2.6.0 to 2.8.0 left it that way ({@link #survey}). Those versions bound
 * every hotkey, or none of them when no mod needed Fundamentum.</li>
 * <li>Anything else is the player's.</li>
 * </ul>
 * The same file on every version.
 */
final class KeyDefaults {
    static final String UNBOUND = "key.keyboard.unknown";
    private static final String PLAYER = "player";
    /** The hotkeys 2.6.0 had, the first version that could leave them all unbound. */
    private static final int KEYS_THEN = 7;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** Made only when there is something to say, so the rules can be tested without the game. */
    private static final class Log {
        static final Logger LOG = LoggerFactory.getLogger("fundamentum/keys");
    }

    private final Path file;
    private final Map<String, String> last = new TreeMap<>();
    /** Keys just moved, with what they had before: options.txt may still have that until {@link #settled}. */
    private final Map<String, String> moving = new HashMap<>();
    private final Set<String> looked = new HashSet<>();
    private final Map<String, String> saved;
    private boolean leftUnbound;
    private boolean dirty;

    /**
     * @param last  what Fundamentum last put on each key
     * @param saved the key lines of options.txt, by key name
     */
    KeyDefaults(Path file, Map<String, String> last, Map<String, String> saved) {
        this.file = file;
        this.last.putAll(last);
        this.saved = saved;
    }

    static KeyDefaults load(Path file, Path options) {
        Map<String, String> last = new TreeMap<>();
        Map<String, String> moving = new HashMap<>();
        Map<String, String> saved = new HashMap<>();
        try {
            if (Files.isRegularFile(file)) {
                for (Map.Entry<String, JsonElement> e : JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8))
                    .getAsJsonObject().entrySet()) {
                    if (e.getValue().isJsonArray()) {
                        moving.put(e.getKey(), e.getValue().getAsJsonArray().get(0).getAsString());
                        last.put(e.getKey(), e.getValue().getAsJsonArray().get(1).getAsString());
                    } else {
                        last.put(e.getKey(), e.getValue().getAsString());
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            Log.LOG.warn("{} could not be read: {}", file, e.toString());
        }
        try {
            if (Files.isRegularFile(options)) {
                for (String line : new String(Files.readAllBytes(options), StandardCharsets.UTF_8).split("\\R")) {
                    int colon = line.indexOf(':');
                    if (line.startsWith("key_") && colon > 0) saved.put(line.substring(4, colon), line.substring(colon + 1).trim());
                }
            }
        } catch (IOException e) {
            Log.LOG.warn("{} could not be read: {}", options, e.toString());
        }
        KeyDefaults out = new KeyDefaults(file, last, saved);
        out.moving.putAll(moving);
        return out;
    }

    /**
     * Works out whether an older version left the hotkeys unbound. With a mod that needs Fundamentum it bound every one
     * of them, so a player who cleared a few still has others on their defaults. Without one it bound none, so no key is on
     * its default and most are unbound. Call once with every hotkey's default, before the first {@link #step}, and only
     * while no installed mod needs Fundamentum: otherwise a player or a pack's options.txt may have cleared them all.
     */
    void survey(Map<String, String> defaults) {
        this.leftUnbound = false;
        if (!this.last.isEmpty()) return;
        int lines = 0;
        int unbound = 0;
        for (Map.Entry<String, String> e : defaults.entrySet()) {
            String key = this.saved.get(e.getKey());
            if (key == null) continue;
            if (key.equals(e.getValue())) return;
            lines++;
            if (key.equals(UNBOUND)) unbound++;
        }
        this.leftUnbound = lines >= KEYS_THEN && unbound * 2 > lines;
    }

    /**
     * What to put on a key whose system was just looked at, or null to leave it.
     *
     * @param current what the key is bound to now
     * @param plain   true with no Ctrl, Shift or Alt
     * @param bound   Fundamentum's own default key, bound while the system is in use
     * @param pack    the default another mod gave the key (a modpack's), or null. It is bound whether or not the system is
     *                in use, and is never moved once it is on the key.
     */
    String step(String name, String current, boolean plain, String bound, String pack, boolean inUse) {
        String before = this.last.get(name);
        String moved = this.moving.remove(name);
        if (moved != null) this.dirty = true;
        boolean first = this.looked.add(name) && !this.saved.containsKey(name);
        boolean isDefault;
        if (!plain) isDefault = false;
        else if (first) isDefault = current.equals(bound);     // the game made it with its default, unless a pack set it
        else if (before == null) isDefault = pack == null && (current.equals(bound) || this.leftUnbound && current.equals(UNBOUND));
        else isDefault = current.equals(before) || current.equals(moved);
        String to = !isDefault ? null : pack != null ? pack : inUse ? bound : UNBOUND;
        String now = to == null || pack != null ? PLAYER : to;
        if (!now.equals(before)) {
            this.last.put(name, now);
            this.dirty = true;
        }
        if (to == null || to.equals(current)) return null;
        this.moving.put(name, current);
        return to;
    }

    /** The player pressed Reset, which put {@code key} on it. A {@code pack}'s key stays where it is from then on. */
    void reset(String name, String key, boolean pack) {
        this.last.put(name, pack ? PLAYER : key);
        this.moving.remove(name);
        this.dirty = true;
    }

    /** options.txt now has every key moved so far. */
    void settled() {
        if (this.moving.isEmpty()) return;
        this.moving.clear();
        this.dirty = true;
    }

    /**
     * Writes the file if anything changed. A moved key is written with both its old and new value until {@link #settled}, so
     * call this before options.txt is saved and again after: whichever of the two files a crash leaves behind, the key
     * is still known as default.
     */
    void save() {
        if (!this.dirty || this.file == null) return;
        this.dirty = false;
        JsonObject o = new JsonObject();
        this.last.forEach((name, key) -> {
            String from = this.moving.get(name);
            if (from == null) {
                o.addProperty(name, key);
            } else {
                JsonArray both = new JsonArray();
                both.add(from);
                both.add(key);
                o.add(name, both);
            }
        });
        Path temp = this.file.resolveSibling(this.file.getFileName() + ".tmp");
        try {
            Files.createDirectories(this.file.getParent());
            Files.writeString(temp, GSON.toJson(o), StandardCharsets.UTF_8);
            try {
                Files.move(temp, this.file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, this.file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            Log.LOG.warn("{} could not be written: {}", this.file, e.toString());
        }
    }
}
