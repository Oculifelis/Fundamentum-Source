package com.fundamentum.party;

import com.fundamentum.config.ConfigValue;
import com.fundamentum.config.FConfig;
import com.fundamentum.port.FId;

/**
 * The party tracker's settings, one config {@code fundamentum:party}. Server entries (sent to players) decide what
 * others may see and how parties form; client entries only change how the local tracker is drawn.
 */
public final class PartyConfig {
    private PartyConfig() { }

    public static final FId ID = FId.of("fundamentum", "party");

    /** Who may see a member's distance and compass. */
    public enum Sharing { PARTY, TEAM_AND_PARTY, ALL_GROUPS, NONE }

    /** What happens past {@link #fullRows}: short rows, or full rows in a list that scrolls. */
    public enum LargeParty { COMPACT, SCROLL }

    public enum Sort { NEAREST, LOWEST_HEALTH, NAME, JOINED }

    public enum GroupOrder { PARTY_FIRST, COMPANY_FIRST }

    // server
    public static ConfigValue<Boolean> enabled;
    public static ConfigValue<Integer> maxPartySize;
    public static ConfigValue<Integer> inviteSeconds;
    public static ConfigValue<Integer> detailRange;
    public static ConfigValue<Sharing> sharePosition;
    public static ConfigValue<Boolean> useTeams;
    public static ConfigValue<Boolean> factionCompany;
    public static ConfigValue<Integer> offlineKeepMinutes;
    // client
    public static ConfigValue<LargeParty> largeParty;
    public static ConfigValue<Integer> fullRows;
    public static ConfigValue<Integer> maxRows;
    public static ConfigValue<Boolean> showFar;
    public static ConfigValue<Boolean> showOtherDimension;
    public static ConfigValue<Boolean> showOffline;
    public static ConfigValue<Boolean> showSelf;
    public static ConfigValue<Sort> sort;
    public static ConfigValue<GroupOrder> groupOrder;
    public static ConfigValue<Boolean> showStrips;
    public static ConfigValue<Boolean> showCompass;
    public static ConfigValue<Boolean> showEffects;

    private static boolean made;

    static synchronized void init() {
        if (made) return;
        made = true;
        FConfig c = FConfig.create(ID);
        enabled = c.bool("enabled", true);
        com.fundamentum.system.Systems.ownSwitch(com.fundamentum.system.Systems.PARTIES, enabled, true);
        maxPartySize = c.integer("max_party_size", 8, 2, 64);
        inviteSeconds = c.integer("invite_seconds", 60, 5, 3600);
        detailRange = c.integer("detail_range", 128, 16, 4096);
        sharePosition = c.enumValue("share_position", Sharing.class, Sharing.PARTY);
        useTeams = c.bool("use_teams", true);
        factionCompany = c.bool("faction_company", true);
        offlineKeepMinutes = c.integer("offline_keep_minutes", 10, 0, 1440);
        largeParty = c.enumValue("large_party", LargeParty.class, LargeParty.COMPACT).side(FConfig.Side.CLIENT).category("display");
        fullRows = c.integer("full_rows", 4, 1, 32).side(FConfig.Side.CLIENT).category("display");
        maxRows = c.integer("max_rows", 9, 1, 64).side(FConfig.Side.CLIENT).category("display");
        showFar = c.bool("show_far", true).side(FConfig.Side.CLIENT).category("display");
        showOtherDimension = c.bool("show_other_dimension", true).side(FConfig.Side.CLIENT).category("display");
        showOffline = c.bool("show_offline", true).side(FConfig.Side.CLIENT).category("display");
        showSelf = c.bool("show_self", false).side(FConfig.Side.CLIENT).category("display");
        sort = c.enumValue("sort", Sort.class, Sort.NEAREST).side(FConfig.Side.CLIENT).category("display");
        groupOrder = c.enumValue("group_order", GroupOrder.class, GroupOrder.PARTY_FIRST).side(FConfig.Side.CLIENT).category("display");
        showStrips = c.bool("show_strips", true).side(FConfig.Side.CLIENT).category("display");
        showCompass = c.bool("show_compass", true).side(FConfig.Side.CLIENT).category("display");
        showEffects = c.bool("show_effects", true).side(FConfig.Side.CLIENT).category("display");
    }
}
