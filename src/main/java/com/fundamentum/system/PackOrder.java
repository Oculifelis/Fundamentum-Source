package com.fundamentum.system;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Where Fundamentum's built-in datapacks sit in a world's pack order: at the very bottom, so a world's own datapacks and
 * every mod's data win over them.
 *
 * <p>None of them has to win over a file of the game or of a mod:
 * <ul>
 * <li>{@code elements_default}, {@code bestiary}, {@code spartan_traits}, {@code slot_*}: files in the fundamentum
 * namespace that neither the game nor Fundamentum's own data folder has. A mod that ships one of them, or a data map
 * entry for the same mob, means to change ours.</li>
 * <li>{@code enchantments_*}, {@code soul_fire}: tags that only add values, and tags add up over all packs. A pack that sets
 * "replace" means to own the whole list.</li>
 * </ul>
 *
 * <p>A world saves its pack order by pack id. Up to 2.8.0.2 the packs were called {@code packs/<name>} and new worlds saved
 * them above their own datapacks. That order can't be told from one a player chose, so the packs have new ids: the old
 * ones are taken out of a saved list once, and the game then places the new ones as it does any new pack. A pack the
 * player turned off stays off under its new id, and an order set after that is kept.
 */
public final class PackOrder {
    private PackOrder() { }

    /** The folder of the built-in packs in the jar, which is part of their ids. */
    static final String FOLDER = "datapacks/";
    public static final String ID = "mod/fundamentum:" + FOLDER;
    private static final String OLD_ID = "mod/fundamentum:packs/";

    /** Whether a saved pack list still has ids from 2.8.0.2 or older. */
    public static boolean outdated(Collection<String> packs) {
        for (String id : packs) if (id.startsWith(OLD_ID)) return true;
        return false;
    }

    /** The saved list of enabled packs without the old ids. The rest keeps its order. */
    public static List<String> enabled(Collection<String> packs) {
        List<String> out = new ArrayList<>(packs);
        out.removeIf(id -> id.startsWith(OLD_ID));
        return out;
    }

    /** The saved list of disabled packs with the old ids turned into the new ones. */
    public static List<String> disabled(Collection<String> packs) {
        List<String> out = new ArrayList<>();
        for (String id : packs) {
            String now = id.startsWith(OLD_ID) ? ID + id.substring(OLD_ID.length()) : id;
            if (!out.contains(now)) out.add(now);
        }
        return out;
    }

    /**
     * The selected packs with those of ours that are new to the world moved to the bottom. NeoForge does this for every pack
     * with {@code Pack.Position.BOTTOM}. Forge 1.20.1 puts all new packs on top in the order of their ids.
     */
    public static List<String> place(Collection<String> selected, Collection<String> before) {
        List<String> added = new ArrayList<>(), rest = new ArrayList<>();
        for (String id : selected) (id.startsWith(ID) && !before.contains(id) ? added : rest).add(id);
        added.addAll(rest);
        return added;
    }
}
