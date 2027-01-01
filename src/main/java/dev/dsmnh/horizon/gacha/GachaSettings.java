package dev.dsmnh.horizon.gacha;

import org.bukkit.configuration.file.FileConfiguration;

/** 从 config.yml 读取的配置快照。 */
public final class GachaSettings {

    public final String defaultTarget;
    public final int intervalSeconds;
    public final int durationSeconds;
    public final int roundSeconds;
    public final int defaultExtendMinutes;
    public final boolean firstStartEnabled;
    public final int selfCooldownSeconds;
    public final int dailyLimit;
    public final int lotteryPeriodHours;
    public final int remindHalfSeconds;
    public final int remindLastSeconds;
    public final int lotteryMinSlots;
    public final int lotterySlotsPerEntry;
    public final int lotterySpecialThreshold;
    public final int redDefaultShares;
    public final int redMaxShares;
    public final int redExpireMinutes;
    public final int redMaxItems;
    public final int redMaxHistory;
    public final boolean redAllowCreatorClaim;
    public final boolean redBroadcastCreate;
    public final boolean redBroadcastClaim;
    public final int poolMaxItems;
    public final int poolMaxTypes;
    public final boolean giftEnabled;
    public final int giftMaxStacks;
    public final int giftCooldownSeconds;
    public final int giftHistoryKeep;

    public final boolean groupEnabled;
    public final String groupId;
    public final String serverId;
    /** BungeeCord 中该后端的服务器名；空则回退 server-id。 */
    public final String groupBungeeServer;
    public final String groupHost;
    public final int groupPort;
    public final String groupDatabase;
    public final String groupUsername;
    public final String groupPassword;
    public final String groupTablePrefix;
    public final int groupPoolSize;
    public final int groupPollIntervalTicks;
    public final boolean groupSharedDailyLimit;
    public final String messageStyle;

    public GachaSettings(FileConfiguration c) {
        defaultTarget = c.getString("gacha.target-player", "");
        intervalSeconds = positive(c.getInt("gacha.interval-seconds", 60), 60);
        durationSeconds = positive(c.getInt("gacha.duration-seconds", 600), 600);
        roundSeconds = positive(c.getInt("gacha.round-seconds", 900), 900);
        defaultExtendMinutes = positive(c.getInt("gacha.default-extend-minutes", 15), 15);
        firstStartEnabled = c.getBoolean("gacha.first-start-enabled", false);
        selfCooldownSeconds = Math.max(0, c.getInt("gacha.self-draw.cooldown-seconds", 30));
        dailyLimit = Math.max(0, c.getInt("gacha.self-draw.daily-limit", 5));
        lotteryPeriodHours = positive(c.getInt("gacha.lottery.period-hours", 6), 6);
        remindHalfSeconds = Math.max(0, c.getInt("gacha.lottery.remind-half-seconds", 10800));
        remindLastSeconds = Math.max(0, c.getInt("gacha.lottery.remind-last-seconds", 600));
        lotteryMinSlots = Math.max(1, c.getInt("gacha.lottery.min-slots", 10));
        lotterySlotsPerEntry = Math.max(1, c.getInt("gacha.lottery.slots-per-entry", 2));
        lotterySpecialThreshold = Math.max(1, c.getInt("gacha.lottery.special-threshold", 30));

        redDefaultShares = Math.max(1, c.getInt("redpacket.default-shares", 5));
        redMaxShares = Math.min(36, Math.max(1, c.getInt("redpacket.max-shares", 20)));
        redExpireMinutes = positive(c.getInt("redpacket.expire-minutes", 30), 30);
        redMaxItems = Math.max(1, c.getInt("redpacket.max-items", 1728));
        redMaxHistory = Math.max(10, c.getInt("redpacket.max-history", 200));
        redAllowCreatorClaim = c.getBoolean("redpacket.allow-creator-claim", false);
        redBroadcastCreate = c.getBoolean("redpacket.broadcast-create", true);
        redBroadcastClaim = c.getBoolean("redpacket.broadcast-claim", true);

        poolMaxItems = positive(c.getInt("pool-items.max-items-per-player", 2048), 2048);
        poolMaxTypes = positive(c.getInt("pool-items.max-types-per-player", 64), 64);
        giftEnabled = c.getBoolean("gift.enabled", true);
        giftMaxStacks = Math.max(1, Math.min(27, c.getInt("gift.max-stacks", 27)));
        giftCooldownSeconds = Math.max(0, c.getInt("gift.cooldown-seconds", 3));
        giftHistoryKeep = Math.max(0, c.getInt("gift.history-keep", 50));

        groupEnabled = c.getBoolean("group.enabled", false);
        String gid = c.getString("group.group-id", "main");
        groupId = gid == null || gid.trim().isEmpty() ? "main" : gid.trim();
        String sid = c.getString("group.server-id", "");
        serverId = sid == null || sid.trim().isEmpty() ? "server-1" : sid.trim();
        String bgs = c.getString("group.bungee-server-name", "");
        groupBungeeServer = bgs == null || bgs.trim().isEmpty() ? serverId : bgs.trim();
        String gh = c.getString("group.mysql.host", "localhost");
        groupHost = gh == null || gh.trim().isEmpty() ? "localhost" : gh.trim();
        groupPort = positive(c.getInt("group.mysql.port", 3306), 3306);
        groupDatabase = c.getString("group.mysql.database", "horizon_gacha");
        groupUsername = c.getString("group.mysql.username", "");
        groupPassword = c.getString("group.mysql.password", "");
        String pfx = c.getString("group.mysql.table-prefix", "hg_");
        groupTablePrefix = pfx == null ? "hg_" : pfx.trim();
        groupPoolSize = positive(c.getInt("group.mysql.pool-size", 4), 4);
        groupPollIntervalTicks = positive(c.getInt("group.poll-interval-ticks", 20), 20);
        groupSharedDailyLimit = c.getBoolean("group.shared-daily-limit", true);
        String ms = c.getString("messages.style", "whale");
        messageStyle = ms == null || ms.trim().isEmpty() ? "whale" : ms.trim();
    }

    private static int positive(int value, int def) {
        return value > 0 ? value : def;
    }

    public long intervalMillis() {
        return intervalSeconds * 1000L;
    }

    public long roundMillis() {
        return roundSeconds * 1000L;
    }

    public long lotteryPeriodMillis() {
        return lotteryPeriodHours * 3600L * 1000L;
    }

    public long redExpireMillis() {
        return redExpireMinutes * 60L * 1000L;
    }
}
