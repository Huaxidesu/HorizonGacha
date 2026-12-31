package dev.dsmnh.horizon.gacha.group;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.PoolItem;
import dev.dsmnh.horizon.gacha.data.SpecialItem;
import dev.dsmnh.horizon.gacha.model.BuffPick;
import dev.dsmnh.horizon.gacha.model.BuffPool;
import dev.dsmnh.horizon.gacha.model.DrawOutcome;
import dev.dsmnh.horizon.gacha.model.Tier;
import dev.dsmnh.horizon.gacha.service.PoolItemService;
import dev.dsmnh.horizon.gacha.util.ChatButtons;
import dev.dsmnh.horizon.gacha.util.ItemCodec;
import dev.dsmnh.horizon.gacha.util.ItemText;
import dev.dsmnh.horizon.gacha.util.Messages;
import dev.dsmnh.horizon.gacha.util.TimeText;

/** 群组模式：MySQL 共享奖池、群组大乐透、跨服公告与发奖队列。 */
public final class GroupService {

    public static final class LotteryRound {
        public int roundNo;
        public String status = "open";
        public long startAt;
        public long endAt;
        public boolean announced;
        public boolean remindHalf;
        public boolean remindTen;
    }

    public static final class SelfDrawReservation {
        public boolean ok;
        public long waitSeconds;
        public int used;
    }

    public static final class AwardRow {
        public long id;
        public String awardType = "";
        public String playerUuid = "";
        public String playerName = "";
        public byte[] itemBlob;
        public String typeKey = "";
        public String tier = "";
        public int totalUnits;
        public int buffId;
        public int amplifier;
        public String buffName = "";
        public String buffAction = "";
        public String extra = "";
        public String reason = "";
        public long createdAt;
    }

    private final HorizonGachaPlugin plugin;
    private final Set<Long> warnedAwardDecode = Collections.synchronizedSet(new HashSet<Long>());
    private final GroupDatabase db;
    private final Random random = new Random();
    private final boolean enabled;
    private volatile boolean connected;
    private long lastHeartbeat;
    private long lastPoll;
    private long lastConnectAttempt;
    private long lastErrorLog;
    private long lastEventId;
    private boolean started;

    public GroupService(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
        this.db = new GroupDatabase(plugin);
        this.enabled = plugin.getSettings().groupEnabled;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public boolean isActive() {
        return enabled && connected && db.isConnected();
    }

    public boolean isConnected() {
        return connected;
    }

    public GroupDatabase getDatabase() {
        return db;
    }

    public String getGroupId() {
        return plugin.getSettings().groupId;
    }

    public String getServerId() {
        return plugin.getSettings().serverId;
    }

    public synchronized void start() {
        if (!enabled || started) {
            return;
        }
        started = true;
        lastConnectAttempt = System.currentTimeMillis();
        try {
            db.connect();
            connected = true;
            lastEventId = currentMaxEventId();
            registerNode();
            lastHeartbeat = System.currentTimeMillis();
            lastPoll = lastHeartbeat;
            plugin.getLogger().info("群组模式已启用：group=" + getGroupId() + " server=" + getServerId());
        } catch (Throwable t) {
            connected = false;
            plugin.getLogger().severe("群组模式数据库连接失败，群组奖池功能暂停（不会退回本地数据）: " + t.getMessage());
        }
    }

    public synchronized void stop() {
        started = false;
        connected = false;
        db.closeAll();
    }

    public synchronized void reconnect() {
        lastConnectAttempt = System.currentTimeMillis();
        try {
            db.connect();
            connected = true;
            lastEventId = currentMaxEventId();
            registerNode();
            lastHeartbeat = System.currentTimeMillis();
            lastPoll = lastHeartbeat;
            plugin.getLogger().info("群组数据库已重新连接");
        } catch (Throwable t) {
            connected = false;
            plugin.getLogger().severe("群组数据库重连失败: " + t.getMessage());
        }
    }

    private void logError(String msg, Throwable t) {
        long now = System.currentTimeMillis();
        if (now - lastErrorLog > 10000L) {
            lastErrorLog = now;
            plugin.getLogger().warning(msg + ": " + t);
        }
    }

    public void tick(long now) {
        if (!enabled) {
            return;
        }
        if (!connected) {
            if (now - lastConnectAttempt >= 15000L) {
                lastConnectAttempt = now;
                reconnect();
            }
            return;
        }
        try {
            long interval = Math.max(1, plugin.getSettings().groupPollIntervalTicks) * 50L;
            if (now - lastHeartbeat >= 5000L) {
                heartbeat(now);
                lastHeartbeat = now;
            }
            if (now - lastPoll >= interval) {
                pollEvents(now);
                pollAwards(now);
                notifyLotteryResults(now);
                lastPoll = now;
            }
        } catch (Throwable t) {
            logError("群组模式轮询失败", t);
            if (t instanceof SQLException) {
                connected = false;
                db.closeAll();
                lastConnectAttempt = now;
            }
        }
    }

    /** 立即刷新本节点心跳与在线快照；失败返回 false，由提交任务等调用方决定错误码。 */
    public boolean refreshPresenceNow(long now) {
        if (!isActive()) {
            return false;
        }
        try {
            heartbeat(now);
            lastHeartbeat = now;
            return true;
        } catch (Throwable t) {
            logError("更新群组在线状态失败", t);
            return false;
        }
    }

    public void heartbeatNow() {
        refreshPresenceNow(System.currentTimeMillis());
    }

    // ------------------------------------------------------------------ 节点与事件

    private void registerNode() throws Exception {
        long now = System.currentTimeMillis();
        db.transaction(new GroupDatabase.SqlFunction<Void>() {
            @Override
            public Void apply(Connection c) throws Exception {
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + db.table("nodes")
                        + "(group_id, server_id, plugin_version, started_at, last_heartbeat, online_count, last_event_id) VALUES(?,?,?,?,?,?,?) "
                        + "ON DUPLICATE KEY UPDATE plugin_version=VALUES(plugin_version), started_at=VALUES(started_at), last_heartbeat=VALUES(last_heartbeat), online_count=VALUES(online_count), last_event_id=VALUES(last_event_id)")) {
                    ps.setString(1, getGroupId());
                    ps.setString(2, getServerId());
                    ps.setString(3, plugin.getDescription().getVersion());
                    ps.setLong(4, now);
                    ps.setLong(5, now);
                    ps.setInt(6, Bukkit.getOnlinePlayers().size());
                    ps.setLong(7, lastEventId);
                    ps.executeUpdate();
                }
                updatePresence(c, now);
                return null;
            }
        });
    }

    private void updatePresence(Connection c, long now) throws Exception {
        try (PreparedStatement del = c.prepareStatement("DELETE FROM " + db.table("presence") + " WHERE group_id=? AND server_id=?")) {
            del.setString(1, getGroupId());
            del.setString(2, getServerId());
            del.executeUpdate();
        }
        try (PreparedStatement ins = c.prepareStatement("INSERT INTO " + db.table("presence")
                + "(group_id, player_uuid, player_name, server_id, updated_at) VALUES(?,?,?,?,?)")) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                ins.setString(1, getGroupId());
                ins.setString(2, p.getUniqueId().toString());
                ins.setString(3, p.getName());
                ins.setString(4, getServerId());
                ins.setLong(5, now);
                ins.addBatch();
            }
            ins.executeBatch();
        }
        try (PreparedStatement known = c.prepareStatement("INSERT INTO " + db.table("known_players") + " (group_id, player_uuid, player_name, last_seen, server_id) VALUES(?,?,?,?,?) ON DUPLICATE KEY UPDATE player_name=VALUES(player_name), last_seen=VALUES(last_seen), server_id=VALUES(server_id)")) {
            for (Player p : Bukkit.getOnlinePlayers()) {
                known.setString(1, getGroupId());
                known.setString(2, p.getUniqueId().toString());
                known.setString(3, p.getName());
                known.setLong(4, now);
                known.setString(5, getServerId());
                known.addBatch();
            }
            known.executeBatch();
        }
    }

    private void heartbeat(long now) throws Exception {
        db.transaction(new GroupDatabase.SqlFunction<Void>() {
            @Override
            public Void apply(Connection c) throws Exception {
                try (PreparedStatement ps = c.prepareStatement("UPDATE " + db.table("nodes")
                        + " SET last_heartbeat=?, online_count=?, plugin_version=?, last_event_id=? WHERE group_id=? AND server_id=?")) {
                    ps.setLong(1, now);
                    ps.setInt(2, Bukkit.getOnlinePlayers().size());
                    ps.setString(3, plugin.getDescription().getVersion());
                    ps.setLong(4, lastEventId);
                    ps.setString(5, getGroupId());
                    ps.setString(6, getServerId());
                    ps.executeUpdate();
                }
                updatePresence(c, now);
                return null;
            }
        });
    }

    private long currentMaxEventId() throws Exception {
        return db.query(new GroupDatabase.SqlFunction<Long>() {
            @Override
            public Long apply(Connection c) throws Exception {
                try (PreparedStatement ps = c.prepareStatement("SELECT COALESCE(MAX(id),0) FROM " + db.table("events") + " WHERE group_id=?")) {
                    ps.setString(1, getGroupId());
                    try (ResultSet rs = ps.executeQuery()) {
                        return rs.next() ? rs.getLong(1) : 0L;
                    }
                }
            }
        });
    }

    private void writeEvent(Connection c, String type, String payload) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + db.table("events")
                + "(group_id, event_type, payload, origin_server, created_at) VALUES(?,?,?,?,?)")) {
            ps.setString(1, getGroupId());
            ps.setString(2, type);
            ps.setString(3, payload);
            ps.setString(4, getServerId());
            ps.setLong(5, System.currentTimeMillis());
            ps.executeUpdate();
        }
    }

    /** 附属公告专用内部事件；不接受任意外部事件类型或任意 RichText 负载。 */
    public static final String EVENT_ADDON_ANNOUNCEMENT = "gacha_addon_announcement";

    /** 只为通过校验的纯文本附属公告写远端事件；来源节点由 writeEvent 自动记录并在回读时跳过。 */
    public boolean enqueueAddonAnnouncement(final String payload) {
        if (!isActive() || payload == null || payload.isEmpty()) {
            return false;
        }
        try {
            db.transaction(new GroupDatabase.SqlFunction<Void>() {
                @Override
                public Void apply(Connection c) throws Exception {
                    writeEvent(c, EVENT_ADDON_ANNOUNCEMENT, payload);
                    return null;
                }
            });
            return true;
        } catch (Throwable failure) {
            plugin.getLogger().warning("写入附属纯文本公告事件失败: " + failure);
            return false;
        }
    }

    private void emitBroadcast(final String... lines) {
        if (!isActive()) {
            return;
        }
        try {
            db.transaction(new GroupDatabase.SqlFunction<Void>() {
                @Override
                public Void apply(Connection c) throws Exception {
                    writeEvent(c, "broadcast", joinLines(lines));
                    return null;
                }
            });
        } catch (Throwable t) {
            logError("写入跨服公告失败", t);
        }
    }

    private static String joinLines(String... lines) {
        StringBuilder sb = new StringBuilder();
        for (String line : lines) {
            if (line == null) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(line);
        }
        return sb.toString();
    }

    private void pollEvents(long now) throws Exception {
        final long[] newCursor = new long[] { lastEventId };
        db.transaction(new GroupDatabase.SqlFunction<Void>() {
            @Override
            public Void apply(Connection c) throws Exception {
                List<String[]> payloads = new ArrayList<String[]>();
                try (PreparedStatement ps = c.prepareStatement("SELECT id, event_type, payload, origin_server FROM " + db.table("events")
                        + " WHERE group_id=? AND id>? ORDER BY id ASC LIMIT 200")) {
                    ps.setString(1, getGroupId());
                    ps.setLong(2, lastEventId);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            long id = rs.getLong(1);
                            payloads.add(new String[] { rs.getString(2), rs.getString(3), rs.getString(4) });
                            if (id > newCursor[0]) {
                                newCursor[0] = id;
                            }
                        }
                    }
                }
                if (newCursor[0] > lastEventId) {
                    try (PreparedStatement upd = c.prepareStatement("UPDATE " + db.table("nodes") + " SET last_event_id=? WHERE group_id=? AND server_id=?")) {
                        upd.setLong(1, newCursor[0]);
                        upd.setString(2, getGroupId());
                        upd.setString(3, getServerId());
                        upd.executeUpdate();
                    }
                }
                for (String[] event : payloads) {
                    String type = event[0] == null ? "" : event[0];
                    String payload = event[1];
                    if (payload == null || payload.isEmpty()) {
                        continue;
                    }
                    if ("tellraw".equals(type)) {
                        ChatButtons.broadcastJson(payload);
                        continue;
                    }
                    if (EVENT_ADDON_ANNOUNCEMENT.equals(type)) {
                        String origin = event.length > 2 ? event[2] : null;
                        if (origin != null && !origin.equals(getServerId())) {
                            try {
                                plugin.getAddonApi().handleRemoteAnnouncement(payload);
                            } catch (Throwable failure) {
                                plugin.getLogger().warning("处理远端附属纯文本公告失败: " + failure);
                            }
                        }
                        continue;
                    }
                    // 只广播旧有已知的纯文本/受控事件类型；未知或带命名空间的事件一律安全忽略，绝不兜底当聊天。
                    if (!"broadcast".equals(type) && !"pool_won".equals(type) && !"lottery_draw".equals(type)) {
                        continue;
                    }
                    for (String line : payload.split("\n")) {
                        if (!line.isEmpty()) {
                            Bukkit.broadcastMessage(line);
                        }
                    }
                }
                return null;
            }
        });
        lastEventId = newCursor[0];
    }

    // ------------------------------------------------------------------ 天选之人奖项与最低参加人数

    private static final String SETTING_SPECIAL_THRESHOLD = "lottery_special_threshold";

    private int readSpecialThreshold(Connection c, boolean forUpdate) throws Exception {
        try (PreparedStatement ps = c.prepareStatement("SELECT setting_value FROM " + db.table("settings")
                + " WHERE group_id=? AND setting_key=?" + (forUpdate ? " FOR UPDATE" : ""))) {
            ps.setString(1, getGroupId());
            ps.setString(2, SETTING_SPECIAL_THRESHOLD);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    try {
                        int value = Integer.parseInt(rs.getString(1).trim());
                        return Math.max(1, Math.min(10000, value));
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
        }
        return Math.max(1, Math.min(10000, plugin.getSettings().lotterySpecialThreshold));
    }

    public int getSpecialThreshold() {
        if (!isActive()) {
            return Math.max(1, plugin.getSettings().lotterySpecialThreshold);
        }
        try {
            return db.query(new GroupDatabase.SqlFunction<Integer>() {
                @Override
                public Integer apply(Connection c) throws Exception {
                    return readSpecialThreshold(c, false);
                }
            });
        } catch (Throwable t) {
            logError("读取天选之人最低参加人数失败", t);
            return Math.max(1, plugin.getSettings().lotterySpecialThreshold);
        }
    }

    /** 调整最低参加人数并持久化到群组设置表；失败返回 -1。 */
    public int adjustSpecialThreshold(final int delta) {
        if (!isActive()) {
            return -1;
        }
        try {
            return db.transaction(new GroupDatabase.SqlFunction<Integer>() {
                @Override
                public Integer apply(Connection c) throws Exception {
                    int current = readSpecialThreshold(c, true);
                    int next = Math.max(1, Math.min(10000, current + delta));
                    long now = System.currentTimeMillis();
                    try (PreparedStatement upd = c.prepareStatement("UPDATE " + db.table("settings")
                            + " SET setting_value=?, updated_at=? WHERE group_id=? AND setting_key=?")) {
                        upd.setString(1, String.valueOf(next));
                        upd.setLong(2, now);
                        upd.setString(3, getGroupId());
                        upd.setString(4, SETTING_SPECIAL_THRESHOLD);
                        if (upd.executeUpdate() == 0) {
                            try (PreparedStatement ins = c.prepareStatement("INSERT INTO " + db.table("settings")
                                    + " (group_id, setting_key, setting_value, updated_at) VALUES (?,?,?,?)")) {
                                ins.setString(1, getGroupId());
                                ins.setString(2, SETTING_SPECIAL_THRESHOLD);
                                ins.setString(3, String.valueOf(next));
                                ins.setLong(4, now);
                                ins.executeUpdate();
                            }
                        }
                    }
                    return next;
                }
            });
        } catch (Throwable t) {
            logError("保存天选之人最低参加人数失败", t);
            return -1;
        }
    }

    private SpecialItem readSpecialItem(ResultSet rs) {
        try {
            SpecialItem item = new SpecialItem();
            item.id = rs.getLong("id");
            item.donorId = rs.getString("donor_uuid");
            item.donorName = rs.getString("donor_name");
            item.createdAt = rs.getLong("created_at");
            byte[] blob = rs.getBytes("item_blob");
            if (blob == null) {
                return null;
            }
            item.item = ItemCodec.decode(new String(blob, StandardCharsets.UTF_8));
            return item.item == null ? null : item;
        } catch (Throwable t) {
            plugin.getLogger().warning("读取群组天选之人奖项物品失败: " + t);
            return null;
        }
    }

    public List<SpecialItem> listSpecialItems() {
        if (!isActive()) {
            return new ArrayList<SpecialItem>();
        }
        try {
            return db.query(new GroupDatabase.SqlFunction<List<SpecialItem>>() {
                @Override
                public List<SpecialItem> apply(Connection c) throws Exception {
                    List<SpecialItem> out = new ArrayList<SpecialItem>();
                    try (PreparedStatement ps = c.prepareStatement("SELECT id,donor_uuid,donor_name,created_at,item_blob FROM "
                            + db.table("special_items") + " WHERE group_id=? ORDER BY id ASC")) {
                        ps.setString(1, getGroupId());
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                SpecialItem item = readSpecialItem(rs);
                                if (item != null) {
                                    out.add(item);
                                }
                            }
                        }
                    }
                    return out;
                }
            });
        } catch (Throwable t) {
            logError("查询天选之人奖项物品失败", t);
            return new ArrayList<SpecialItem>();
        }
    }

    public List<SpecialItem> addSpecialItems(final Player donor, final List<ItemStack> content) {
        final List<ItemStack> clean = new ArrayList<ItemStack>();
        if (content != null) {
            for (ItemStack stack : content) {
                if (stack != null && stack.getType() != org.bukkit.Material.AIR && stack.getAmount() > 0) {
                    clean.add(stack.clone());
                }
            }
        }
        if (clean.isEmpty()) {
            throw new IllegalArgumentException(plugin.getMessages().get("special.msg.empty"));
        }
        if (!isActive()) {
            throw new IllegalStateException(plugin.getMessages().get("special.msg.db_failed"));
        }
        final long now = System.currentTimeMillis();
        try {
            List<SpecialItem> created = db.transaction(new GroupDatabase.SqlFunction<List<SpecialItem>>() {
                @Override
                public List<SpecialItem> apply(Connection c) throws Exception {
                    List<SpecialItem> created = new ArrayList<SpecialItem>();
                    for (ItemStack stack : clean) {
                        try (PreparedStatement ins = c.prepareStatement("INSERT INTO " + db.table("special_items")
                                + " (group_id, donor_uuid, donor_name, item_blob, type_key, total_units, created_at) VALUES (?,?,?,?,?,?,?)",
                                Statement.RETURN_GENERATED_KEYS)) {
                            ins.setString(1, getGroupId());
                            ins.setString(2, donor.getUniqueId().toString());
                            ins.setString(3, donor.getName());
                            ins.setBytes(4, ItemCodec.encode(stack).getBytes(StandardCharsets.UTF_8));
                            ins.setString(5, plugin.getPoolItems().typeKey(stack));
                            ins.setInt(6, stack.getAmount());
                            ins.setLong(7, now);
                            ins.executeUpdate();
                            SpecialItem item = new SpecialItem();
                            try (ResultSet keys = ins.getGeneratedKeys()) {
                                if (keys.next()) {
                                    item.id = keys.getLong(1);
                                }
                            }
                            item.donorId = donor.getUniqueId().toString();
                            item.donorName = donor.getName();
                            item.createdAt = now;
                            item.item = stack.clone();
                            created.add(item);
                        }
                    }
                    return created;
                }
            });
            Messages msg = plugin.getMessages();
            emitBroadcast(msg.get("special.broadcast.added", "player", donor.getName(),
                    "slots", created.size(), "items", specialSummary(created, msg),
                    "threshold", getSpecialThreshold(), "total", listSpecialItems().size()));
            return created;
        } catch (Throwable t) {
            logError("保存天选之人奖项物品失败", t);
            throw new IllegalStateException(plugin.getMessages().get("special.msg.db_failed"));
        }
    }

    /** 管理员取回全部已存入的天选之人奖项物品，并清空奖项。 */
    public List<ItemStack> withdrawSpecialItems() {
        if (!isActive()) {
            throw new IllegalStateException(plugin.getMessages().get("special.msg.db_failed"));
        }
        try {
            return db.transaction(new GroupDatabase.SqlFunction<List<ItemStack>>() {
                @Override
                public List<ItemStack> apply(Connection c) throws Exception {
                    List<ItemStack> out = new ArrayList<ItemStack>();
                    try (PreparedStatement ps = c.prepareStatement("SELECT id, item_blob FROM " + db.table("special_items")
                            + " WHERE group_id=? ORDER BY id ASC FOR UPDATE")) {
                        ps.setString(1, getGroupId());
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                ItemStack item = decodeBlob(rs.getLong(1), "special_withdraw", rs.getBytes(2));
                                if (item != null) {
                                    out.add(item);
                                }
                            }
                        }
                    }
                    try (PreparedStatement del = c.prepareStatement("DELETE FROM " + db.table("special_items") + " WHERE group_id=?")) {
                        del.setString(1, getGroupId());
                        del.executeUpdate();
                    }
                    return out;
                }
            });
        } catch (Throwable t) {
            logError("取回天选之人奖项物品失败", t);
            throw new IllegalStateException(plugin.getMessages().get("special.msg.db_failed"));
        }
    }

    /** 开奖事务内调用：把当前全部天选之人奖项物品转为中奖者的待发奖记录。 */
    private List<SpecialItem> consumeSpecialItems(Connection c, String playerId, String playerName, String reason, long now) throws Exception {
        List<SpecialItem> out = new ArrayList<SpecialItem>();
        try (PreparedStatement ps = c.prepareStatement("SELECT id, donor_uuid, donor_name, created_at, item_blob, type_key, total_units FROM "
                + db.table("special_items") + " WHERE group_id=? ORDER BY id ASC FOR UPDATE")) {
            ps.setString(1, getGroupId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    SpecialItem item = new SpecialItem();
                    item.id = rs.getLong("id");
                    item.donorId = rs.getString("donor_uuid");
                    item.donorName = rs.getString("donor_name");
                    item.createdAt = rs.getLong("created_at");
                    item.item = decodeBlob(item.id, "special_prize", rs.getBytes("item_blob"));
                    if (item.item != null) {
                        out.add(item);
                    }
                }
            }
        }
        if (out.isEmpty()) {
            return out;
        }
        try (PreparedStatement del = c.prepareStatement("DELETE FROM " + db.table("special_items") + " WHERE group_id=?")) {
            del.setString(1, getGroupId());
            del.executeUpdate();
        }
        for (SpecialItem item : out) {
            try (PreparedStatement ins = c.prepareStatement("INSERT INTO " + db.table("awards")
                    + " (group_id, award_type, player_uuid, player_name, item_blob, type_key, total_units, extra, reason, status, created_at) VALUES (?, 'lottery_special_item', ?,?,?,?,?,?,?, 'pending', ?)")) {
                ins.setString(1, getGroupId());
                ins.setString(2, playerId);
                ins.setString(3, playerName);
                ins.setBytes(4, ItemCodec.encode(item.item).getBytes(StandardCharsets.UTF_8));
                ins.setString(5, plugin.getPoolItems().typeKey(item.item));
                ins.setInt(6, item.item.getAmount());
                ins.setString(7, item.donorName == null ? "" : item.donorName);
                ins.setString(8, reason);
                ins.setLong(9, now);
                ins.executeUpdate();
            }
        }
        return out;
    }

    private String specialSummary(List<SpecialItem> items, Messages msg) {
        StringBuilder sb = new StringBuilder();
        int shown = Math.min(4, items.size());
        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                sb.append(msg.get("common.list_sep"));
            }
            sb.append(items.get(i).describe());
        }
        if (items.size() > shown) {
            sb.append(msg.get("common.more_items", "count", items.size() - shown));
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ 奖池物品

    private PoolItem readPoolItem(ResultSet rs) {
        try {
            PoolItem item = new PoolItem();
            item.id = rs.getLong("id");
            item.channel = rs.getString("channel");
            item.donorId = rs.getString("donor_uuid");
            item.donorName = rs.getString("donor_name");
            item.tier = Tier.valueOf(rs.getString("tier"));
            item.createdAt = rs.getLong("created_at");
            item.guaranteed = rs.getBoolean("guaranteed");
            byte[] blob = rs.getBytes("item_blob");
            if (blob == null) {
                return null;
            }
            item.item = ItemCodec.decode(new String(blob, StandardCharsets.UTF_8));
            return item.item == null ? null : item;
        } catch (Throwable t) {
            plugin.getLogger().warning("读取群组奖池物品失败: " + t);
            return null;
        }
    }

    public List<PoolItem> listAll() {
        if (!isActive()) {
            return new ArrayList<PoolItem>();
        }
        try {
            return db.query(new GroupDatabase.SqlFunction<List<PoolItem>>() {
                @Override
                public List<PoolItem> apply(Connection c) throws Exception {
                    List<PoolItem> out = new ArrayList<PoolItem>();
                    try (PreparedStatement ps = c.prepareStatement("SELECT id,channel,donor_uuid,donor_name,tier,created_at,item_blob,guaranteed FROM " + db.table("pool_items") + " WHERE group_id=? AND status='active' ORDER BY id DESC")) {
                        ps.setString(1, getGroupId());
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                PoolItem item = readPoolItem(rs);
                                if (item != null) {
                                    out.add(item);
                                }
                            }
                        }
                    }
                    return out;
                }
            });
        } catch (Throwable t) {
            logError("查询群组奖池失败", t);
            return new ArrayList<PoolItem>();
        }
    }

    public List<PoolItem> listChannel(final String channel) {
        if (!isActive()) {
            return new ArrayList<PoolItem>();
        }
        try {
            return db.query(new GroupDatabase.SqlFunction<List<PoolItem>>() {
                @Override
                public List<PoolItem> apply(Connection c) throws Exception {
                    List<PoolItem> out = new ArrayList<PoolItem>();
                    try (PreparedStatement ps = c.prepareStatement("SELECT id,channel,donor_uuid,donor_name,tier,created_at,item_blob,guaranteed FROM " + db.table("pool_items") + " WHERE group_id=? AND channel=? AND status='active' ORDER BY id DESC")) {
                        ps.setString(1, getGroupId());
                        ps.setString(2, channel);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                PoolItem item = readPoolItem(rs);
                                if (item != null) {
                                    out.add(item);
                                }
                            }
                        }
                    }
                    return out;
                }
            });
        } catch (Throwable t) {
            logError("查询群组奖池列表失败", t);
            return new ArrayList<PoolItem>();
        }
    }

    public List<PoolItem> listByDonor(final UUID donor) {
        if (!isActive() || donor == null) {
            return new ArrayList<PoolItem>();
        }
        try {
            return db.query(new GroupDatabase.SqlFunction<List<PoolItem>>() {
                @Override
                public List<PoolItem> apply(Connection c) throws Exception {
                    List<PoolItem> out = new ArrayList<PoolItem>();
                    try (PreparedStatement ps = c.prepareStatement("SELECT id,channel,donor_uuid,donor_name,tier,created_at,item_blob,guaranteed FROM " + db.table("pool_items") + " WHERE group_id=? AND donor_uuid=? AND status='active' ORDER BY id DESC")) {
                        ps.setString(1, getGroupId());
                        ps.setString(2, donor.toString());
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                PoolItem item = readPoolItem(rs);
                                if (item != null) {
                                    out.add(item);
                                }
                            }
                        }
                    }
                    return out;
                }
            });
        } catch (Throwable t) {
            logError("查询玩家群组投稿失败", t);
            return new ArrayList<PoolItem>();
        }
    }

    public List<PoolItem> listChannelForDonor(final UUID donor, final String channel) {
        List<PoolItem> all = listByDonor(donor);
        List<PoolItem> out = new ArrayList<PoolItem>();
        for (PoolItem item : all) {
            if (channel == null ? item.channel == null : channel.equals(item.channel)) {
                out.add(item);
            }
        }
        return out;
    }

    public int countChannel(final String channel) {
        if (!isActive()) {
            return 0;
        }
        try {
            return db.query(new GroupDatabase.SqlFunction<Integer>() {
                @Override
                public Integer apply(Connection c) throws Exception {
                    try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM " + db.table("pool_items") + " WHERE group_id=? AND channel=? AND status='active'")) {
                        ps.setString(1, getGroupId());
                        ps.setString(2, channel);
                        try (ResultSet rs = ps.executeQuery()) {
                            return rs.next() ? rs.getInt(1) : 0;
                        }
                    }
                }
            });
        } catch (Throwable t) {
            logError("统计群组奖池失败", t);
            return 0;
        }
    }

    public int countChannelTier(final String channel, final Tier tier) {
        if (!isActive() || tier == null) {
            return 0;
        }
        try {
            return db.query(new GroupDatabase.SqlFunction<Integer>() {
                @Override
                public Integer apply(Connection c) throws Exception {
                    try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM " + db.table("pool_items") + " WHERE group_id=? AND channel=? AND tier=? AND status='active'")) {
                        ps.setString(1, getGroupId());
                        ps.setString(2, channel);
                        ps.setString(3, tier.name());
                        try (ResultSet rs = ps.executeQuery()) {
                            return rs.next() ? rs.getInt(1) : 0;
                        }
                    }
                }
            });
        } catch (Throwable t) {
            logError("统计群组档位失败", t);
            return 0;
        }
    }

    public List<PoolItem> cardsForTier(final String channel, final Tier tier) {
        if (!isActive() || tier == null) {
            return new ArrayList<PoolItem>();
        }
        try {
            return db.query(new GroupDatabase.SqlFunction<List<PoolItem>>() {
                @Override
                public List<PoolItem> apply(Connection c) throws Exception {
                    List<PoolItem> out = new ArrayList<PoolItem>();
                    try (PreparedStatement ps = c.prepareStatement("SELECT id,channel,donor_uuid,donor_name,tier,created_at,item_blob,guaranteed FROM " + db.table("pool_items") + " WHERE group_id=? AND channel=? AND tier=? AND status='active' ORDER BY id ASC")) {
                        ps.setString(1, getGroupId());
                        ps.setString(2, channel);
                        ps.setString(3, tier.name());
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                PoolItem item = readPoolItem(rs);
                                if (item != null) {
                                    out.add(item);
                                }
                            }
                        }
                    }
                    return out;
                }
            });
        } catch (Throwable t) {
            logError("查询群组档位失败", t);
            return new ArrayList<PoolItem>();
        }
    }

    public String checkQuotaForChannel(Player player, final String channel, List<ItemStack> content) {
        if (!isActive()) {
            return plugin.getMessages().get("pool.error.db_unavailable");
        }
        if (plugin.getPoolItems().isAdmin(player)) {
            return null;
        }
        try {
            final String uuid = player.getUniqueId().toString();
            final int[] count = new int[] { 0 };
            final Set<String> types = new HashSet<String>();
            db.query(new GroupDatabase.SqlFunction<Void>() {
                @Override
                public Void apply(Connection c) throws Exception {
                    try (PreparedStatement ps = c.prepareStatement("SELECT type_key FROM " + db.table("pool_items") + " WHERE group_id=? AND donor_uuid=? AND channel=? AND status='active'")) {
                        ps.setString(1, getGroupId());
                        ps.setString(2, uuid);
                        ps.setString(3, channel);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                count[0]++;
                                types.add(rs.getString(1));
                            }
                        }
                    }
                    return null;
                }
            });
            return plugin.getPoolItems().checkQuota(player, count[0], types, content, plugin.getPoolItems().channelLabel(channel));
        } catch (Throwable t) {
            logError("检查群组投稿额度失败", t);
            return plugin.getMessages().get("pool.error.db_failed");
        }
    }

    public List<PoolItem> submitPoolItem(final Player donor, final String channel, final Tier tier, final List<ItemStack> clean, final boolean guaranteed) {
        if (!isActive()) {
            throw new IllegalStateException(plugin.getMessages().get("pool.error.db_unavailable"));
        }
        final List<PoolItem> created = new ArrayList<PoolItem>();
        try {
            db.transaction(new GroupDatabase.SqlFunction<Void>() {
                @Override
                public Void apply(Connection c) throws Exception {
                    String uuid = donor.getUniqueId().toString();
                    try (PreparedStatement lock = c.prepareStatement("INSERT IGNORE INTO " + db.table("quota_locks") + "(group_id, donor_uuid, channel) VALUES(?,?,?)")) {
                        lock.setString(1, getGroupId());
                        lock.setString(2, uuid);
                        lock.setString(3, channel);
                        lock.executeUpdate();
                    }
                    try (PreparedStatement sel = c.prepareStatement("SELECT donor_uuid FROM " + db.table("quota_locks") + " WHERE group_id=? AND donor_uuid=? AND channel=? FOR UPDATE")) {
                        sel.setString(1, getGroupId());
                        sel.setString(2, uuid);
                        sel.setString(3, channel);
                        try (ResultSet rs = sel.executeQuery()) {
                            rs.next();
                        }
                    }
                    if (!plugin.getPoolItems().isAdmin(donor)) {
                        int existing = 0;
                        Set<String> types = new HashSet<String>();
                        try (PreparedStatement ps = c.prepareStatement("SELECT type_key FROM " + db.table("pool_items") + " WHERE group_id=? AND donor_uuid=? AND channel=? AND status='active'")) {
                            ps.setString(1, getGroupId());
                            ps.setString(2, uuid);
                            ps.setString(3, channel);
                            try (ResultSet rs = ps.executeQuery()) {
                                while (rs.next()) {
                                    existing++;
                                    types.add(rs.getString(1));
                                }
                            }
                        }
                        String err = plugin.getPoolItems().checkQuota(donor, existing, types, clean, plugin.getPoolItems().channelLabel(channel));
                        if (err != null) {
                            throw new IllegalArgumentException(err);
                        }
                    }
                    long now = System.currentTimeMillis();
                    String insert = "INSERT INTO " + db.table("pool_items") + "(group_id,channel,donor_uuid,donor_name,donor_server,tier,total_units,item_blob,type_key,status,guaranteed,created_at) VALUES(?,?,?,?,?,?,?,?,?, 'active', ?, ?)";
                    try (PreparedStatement ins = c.prepareStatement(insert, Statement.RETURN_GENERATED_KEYS)) {
                        for (ItemStack stack : clean) {
                            PoolItem item = new PoolItem();
                            item.channel = channel;
                            item.donorId = uuid;
                            item.donorName = donor.getName();
                            item.tier = tier;
                            item.createdAt = now;
                            item.guaranteed = guaranteed;
                            item.item = stack.clone();
                            String encoded = ItemCodec.encode(item.item);
                            byte[] blob = encoded.getBytes(StandardCharsets.UTF_8);
                            String key = plugin.getPoolItems().typeKey(item.item);
                            ins.setString(1, getGroupId());
                            ins.setString(2, channel);
                            ins.setString(3, uuid);
                            ins.setString(4, donor.getName());
                            ins.setString(5, getServerId());
                            ins.setString(6, tier.name());
                            ins.setInt(7, item.item.getAmount());
                            ins.setBytes(8, blob);
                            ins.setString(9, key);
                            ins.setBoolean(10, guaranteed);
                            ins.setLong(11, now);
                            ins.executeUpdate();
                            try (ResultSet keys = ins.getGeneratedKeys()) {
                                if (keys.next()) {
                                    item.id = keys.getLong(1);
                                }
                            }
                            created.add(item);
                        }
                    }
                    Messages msg = plugin.getMessages();
                    StringBuilder names = new StringBuilder();
                    int shown = Math.min(4, created.size());
                    for (int i = 0; i < shown; i++) {
                        if (i > 0) {
                            names.append(msg.get("common.list_sep"));
                        }
                        names.append(created.get(i).describe());
                    }
                    if (created.size() > shown) {
                        names.append(msg.get("common.more_items", "count", created.size() - shown));
                    }
                    boolean lottery = PoolItemService.isLotteryChannel(channel);
                    String broadcastKey = lottery ? (guaranteed ? "pool.broadcast.lottery_current" : "pool.broadcast.lottery") : "pool.broadcast.gacha";
                    String text = msg.get(broadcastKey,
                            "player", donor.getName(), "channel", plugin.getPoolItems().channelLabel(channel),
                            "slots", created.size(), "tier", tier.getDisplay(), "items", names.toString());
                    String payload = ChatButtons.json(text, msg.get(lottery ? "button.join" : "button.draw"),
                            lottery ? "/参加" : "/抽卡");
                    writeEvent(c, "tellraw", payload);
                    return null;
                }
            });
        } catch (IllegalArgumentException ex) {
            throw ex;
        } catch (Throwable t) {
            plugin.getLogger().warning("群组投稿失败: " + t);
            throw new IllegalStateException(plugin.getMessages().get("pool.error.db_failed"), t);
        }
        return created;
    }

    private PoolItem readActiveForUpdate(Connection c, long id) throws Exception {
        try (PreparedStatement ps = c.prepareStatement("SELECT id,channel,donor_uuid,donor_name,tier,created_at,item_blob,status,guaranteed FROM " + db.table("pool_items") + " WHERE group_id=? AND id=? FOR UPDATE")) {
            ps.setString(1, getGroupId());
            ps.setLong(2, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next() || !"active".equals(rs.getString("status"))) {
                    return null;
                }
                return readPoolItem(rs);
            }
        }
    }

    private void insertRefundAward(Connection c, PoolItem item, String reason, long now) throws Exception {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + db.table("awards")
                + "(group_id, award_type, player_uuid, player_name, preferred_server, item_blob, type_key, tier, total_units, extra, reason, status, created_at, source_id) VALUES(?, 'refund', ?,?,?,?,?,?,?,?,?, 'pending', ?, ?)")) {
            ps.setString(1, getGroupId());
            ps.setString(2, item.donorId);
            ps.setString(3, item.donorName);
            ps.setString(4, null);
            ps.setBytes(5, ItemCodec.encode(item.item).getBytes(StandardCharsets.UTF_8));
            ps.setString(6, plugin.getPoolItems().typeKey(item.item));
            ps.setString(7, item.tier.name());
            ps.setInt(8, item.item.getAmount());
            ps.setString(9, item.describe());
            ps.setString(10, reason);
            ps.setLong(11, now);
            ps.setLong(12, item.id);
            ps.executeUpdate();
        }
    }

    public String withdrawPoolItem(Player player, long id) {
        Messages msg = plugin.getMessages();
        if (!isActive()) {
            return msg.get("pool.error.db_unavailable");
        }
        try {
            final PoolItem[] removed = new PoolItem[1];
            String error = db.transaction(new GroupDatabase.SqlFunction<String>() {
                @Override
                public String apply(Connection c) throws Exception {
                    PoolItem item = readActiveForUpdate(c, id);
                    if (item == null) {
                        return msg.get("pool.error.not_found");
                    }
                    if (!player.getUniqueId().toString().equals(item.donorId)) {
                        return msg.get("pool.error.not_yours");
                    }
                    try (PreparedStatement upd = c.prepareStatement("UPDATE " + db.table("pool_items") + " SET status='withdrawn', claimed_at=? WHERE group_id=? AND id=? AND status='active'")) {
                        upd.setLong(1, System.currentTimeMillis());
                        upd.setString(2, getGroupId());
                        upd.setLong(3, id);
                        if (upd.executeUpdate() != 1) {
                            return msg.get("pool.error.not_found");
                        }
                    }
                    insertRefundAward(c, item, msg.get("pool.reason.withdraw"), System.currentTimeMillis());
                    removed[0] = item;
                    return null;
                }
            });
            if (error != null) {
                return error;
            }
            deliverPendingAwards(player);
            PoolItem item = removed[0];
            player.sendMessage(msg.get("pool.withdraw.success", "tier", item.tier.getDisplay(), "item", item.describe()));
            return null;
        } catch (Throwable t) {
            logError("群组撤回投稿失败", t);
            return msg.get("pool.error.db_failed");
        }
    }

    public PoolItem adminRemovePoolItem(long id) {
        if (!isActive()) {
            return null;
        }
        try {
            final PoolItem[] removed = new PoolItem[1];
            PoolItem item = db.transaction(new GroupDatabase.SqlFunction<PoolItem>() {
                @Override
                public PoolItem apply(Connection c) throws Exception {
                    PoolItem item = readActiveForUpdate(c, id);
                    if (item == null) {
                        return null;
                    }
                    try (PreparedStatement upd = c.prepareStatement("UPDATE " + db.table("pool_items") + " SET status='removed', claimed_at=? WHERE group_id=? AND id=? AND status='active'")) {
                        upd.setLong(1, System.currentTimeMillis());
                        upd.setString(2, getGroupId());
                        upd.setLong(3, id);
                        if (upd.executeUpdate() != 1) {
                            return null;
                        }
                    }
                    insertRefundAward(c, item, plugin.getMessages().get("pool.reason.admin_remove"), System.currentTimeMillis());
                    return item;
                }
            });
            if (item != null) {
                Player donor = Bukkit.getPlayerExact(item.donorName);
                if (donor != null) {
                    deliverPendingAwards(donor);
                }
            }
            return item;
        } catch (Throwable t) {
            logError("群组下架投稿失败", t);
            return null;
        }
    }

    public boolean claimGachaCard(final PoolItem card, final Player winner) {
        return claimGachaCard(card, winner, false);
    }

    /** quiet=true 时同样原子锁定领取，但静默跳过群组 pool_won 中奖播报（附属赠抽专用）。 */
    public boolean claimGachaCard(final PoolItem card, final Player winner, final boolean quiet) {
        if (!isActive()) {
            return false;
        }
        try {
            return db.transaction(new GroupDatabase.SqlFunction<Boolean>() {
                @Override
                public Boolean apply(Connection c) throws Exception {
                    try (PreparedStatement upd = c.prepareStatement("UPDATE " + db.table("pool_items") + " SET status='claimed', claimed_by_uuid=?, claimed_by_name=?, claimed_server=?, claimed_at=?, claim_token=? WHERE group_id=? AND id=? AND channel='gacha' AND status='active'")) {
                        upd.setString(1, winner.getUniqueId().toString());
                        upd.setString(2, winner.getName());
                        upd.setString(3, getServerId());
                        upd.setLong(4, System.currentTimeMillis());
                        upd.setString(5, UUID.randomUUID().toString());
                        upd.setString(6, getGroupId());
                        upd.setLong(7, card.id);
                        if (upd.executeUpdate() != 1) {
                            return false;
                        }
                    }
                    if (!quiet) {
                        String payload = plugin.getMessages().get("pool.broadcast.won", "winner", winner.getName(),
                                "donor", card.donorName, "tier", card.tier.getDisplay(), "item", card.describe());
                        writeEvent(c, "pool_won", payload);
                    }
                    return true;
                }
            });
        } catch (Throwable t) {
            logError("群组领取投稿物品失败", t);
            return false;
        }
    }

    // ------------------------------------------------------------------ 发奖队列

    public void deliverPendingAwards(Player player) {
        if (!isActive() || player == null || !player.isOnline() || !plugin.isPendingDeliveryReady(player)) {
            return;
        }
        try {
            final List<AwardRow> rows = db.query(new GroupDatabase.SqlFunction<List<AwardRow>>() {
                @Override
                public List<AwardRow> apply(Connection c) throws Exception {
                    List<AwardRow> out = new ArrayList<AwardRow>();
                    try (PreparedStatement ps = c.prepareStatement("SELECT * FROM " + db.table("awards") + " WHERE group_id=? AND status='pending' AND player_uuid=? ORDER BY id ASC")) {
                        ps.setString(1, getGroupId());
                        ps.setString(2, player.getUniqueId().toString());
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                out.add(readAward(rs));
                            }
                        }
                    }
                    return out;
                }
            });
            for (AwardRow row : rows) {
                tryDeliverAward(row, player);
            }
            notifyLotteryResults(System.currentTimeMillis());
        } catch (Throwable t) {
            logError("读取待发奖励失败", t);
        }
    }

    private void pollAwards(long now) throws Exception {
        final List<AwardRow> rows = db.query(new GroupDatabase.SqlFunction<List<AwardRow>>() {
            @Override
            public List<AwardRow> apply(Connection c) throws Exception {
                List<AwardRow> out = new ArrayList<AwardRow>();
                try (PreparedStatement ps = c.prepareStatement("SELECT a.* FROM " + db.table("awards") + " a JOIN " + db.table("presence") + " p ON p.group_id=a.group_id AND p.player_uuid=a.player_uuid WHERE a.group_id=? AND a.status='pending' AND p.server_id=? ORDER BY a.id ASC LIMIT 200")) {
                    ps.setString(1, getGroupId());
                    ps.setString(2, getServerId());
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            out.add(readAward(rs));
                        }
                    }
                }
                return out;
            }
        });
        for (AwardRow row : rows) {
            Player p = null;
            try {
                p = Bukkit.getPlayer(UUID.fromString(row.playerUuid));
            } catch (Throwable ignored) {
            }
            if (p != null && p.isOnline()) {
                tryDeliverAward(row, p);
            }
        }
    }

    private AwardRow readAward(ResultSet rs) throws SQLException {
        AwardRow row = new AwardRow();
        row.id = rs.getLong("id");
        row.awardType = rs.getString("award_type");
        row.playerUuid = rs.getString("player_uuid");
        row.playerName = rs.getString("player_name");
        row.itemBlob = rs.getBytes("item_blob");
        row.typeKey = rs.getString("type_key");
        row.tier = rs.getString("tier");
        row.totalUnits = rs.getInt("total_units");
        row.buffId = rs.getInt("buff_id");
        row.amplifier = rs.getInt("amplifier");
        row.buffName = rs.getString("buff_name");
        row.buffAction = rs.getString("buff_action");
        row.extra = rs.getString("extra");
        row.reason = rs.getString("reason");
        row.createdAt = rs.getLong("created_at");
        return row;
    }

    private void tryDeliverAward(final AwardRow row, final Player player) {
        if (player == null || !player.isOnline() || !plugin.isPendingDeliveryReady(player)) {
            return;
        }
        // 物品类奖励必须先解码校验再标记已送达：解码失败或投递异常时保留 pending 以便重试，避免静默丢件。
        ItemStack decoded = null;
        boolean itemAward = "refund".equals(row.awardType) || "lottery_item".equals(row.awardType) || "lottery_special_item".equals(row.awardType);
        if (itemAward) {
            if (row.itemBlob == null || row.itemBlob.length == 0) {
                if (warnedAwardDecode.add(Long.valueOf(row.id))) {
                    plugin.getLogger().warning("待发奖励 #" + row.id + "（" + row.awardType + "，玩家 " + player.getName() + "）物品数据为空，保留 pending 等待修复");
                }
                return;
            }
            try {
                decoded = ItemCodec.decode(new String(row.itemBlob, StandardCharsets.UTF_8));
            } catch (Throwable t) {
                if (warnedAwardDecode.add(Long.valueOf(row.id))) {
                    plugin.getLogger().warning("待发奖励 #" + row.id + "（" + row.awardType + "，玩家 " + player.getName() + "）物品数据解码异常，blob=" + row.itemBlob.length + " 字节，保留 pending 等待修复: " + t);
                }
                return;
            }
            if (decoded == null) {
                if (warnedAwardDecode.add(Long.valueOf(row.id))) {
                    plugin.getLogger().warning("待发奖励 #" + row.id + "（" + row.awardType + "，玩家 " + player.getName() + "）解码结果为空，blob=" + row.itemBlob.length + " 字节，保留 pending 等待修复");
                }
                return;
            }
        }
        final boolean[] claimed = new boolean[] { false };
        try {
            db.transaction(new GroupDatabase.SqlFunction<Void>() {
                @Override
                public Void apply(Connection c) throws Exception {
                    try (PreparedStatement upd = c.prepareStatement("UPDATE " + db.table("awards") + " SET status='delivered', delivered_at=?, delivered_by=? WHERE group_id=? AND id=? AND status='pending'")) {
                        upd.setLong(1, System.currentTimeMillis());
                        upd.setString(2, getServerId());
                        upd.setString(3, getGroupId());
                        upd.setLong(4, row.id);
                        claimed[0] = upd.executeUpdate() == 1;
                    }
                    return null;
                }
            });
        } catch (Throwable t) {
            logError("领取待发奖励 #" + row.id + " 失败，保留 pending", t);
            return;
        }
        if (!claimed[0]) {
            return;
        }
        try {
            deliverAwardPayload(row, player, decoded);
            warnedAwardDecode.remove(Long.valueOf(row.id));
        } catch (Throwable t) {
            logError("投递奖励 #" + row.id + " 失败", t);
            if (itemAward) {
                // giveItem 仅会在物品未能加入背包时抛出；此时回滚为 pending 等待下次重试，避免奖励永久丢失。
                revertAwardToPending(row.id);
            }
        }
    }

    private void revertAwardToPending(final long id) {
        try {
            db.transaction(new GroupDatabase.SqlFunction<Void>() {
                @Override
                public Void apply(Connection c) throws Exception {
                    try (PreparedStatement upd = c.prepareStatement("UPDATE " + db.table("awards") + " SET status='pending', delivered_at=NULL, delivered_by=NULL WHERE group_id=? AND id=? AND status='delivered' AND delivered_by=?")) {
                        upd.setString(1, getGroupId());
                        upd.setLong(2, id);
                        upd.setString(3, getServerId());
                        upd.executeUpdate();
                    }
                    return null;
                }
            });
        } catch (Throwable t) {
            logError("回滚待发奖励 #" + id + " 为 pending 失败", t);
        }
    }

    private void deliverAwardPayload(AwardRow row, Player player, ItemStack decoded) throws Exception {
        Messages msg = plugin.getMessages();
        if ("refund".equals(row.awardType)) {
            plugin.getPoolItems().giveItem(player, decoded);
            try {
                player.sendMessage(msg.get("pool.refund.delivered", "item", ItemText.describe(decoded)));
            } catch (Throwable t) {
                logError("发送退回提示失败 #" + row.id, t);
            }
            return;
        }
        if ("lottery_item".equals(row.awardType)) {
            plugin.getPoolItems().giveItem(player, decoded);
            try {
                Tier tier = Tier.valueOf(row.tier);
                plugin.getGacha().recordGroupCardAward(player, tier, decoded, row.extra == null ? "" : row.extra, msg.get("lottery.reason.normal"));
                player.sendMessage(msg.get("lottery.award.item", "tier", tier.getDisplay(), "item", ItemText.describe(decoded),
                        "donor", row.extra == null ? "" : row.extra));
            } catch (Throwable t) {
                logError("物品奖励 #" + row.id + " 已发放但记录或提示失败", t);
            }
            return;
        }
        if ("lottery_buff".equals(row.awardType)) {
            Tier tier = Tier.valueOf(row.tier);
            BuffPick.Action action = BuffPick.Action.valueOf(row.buffAction);
            BuffPick pick = new BuffPick(row.buffId, row.amplifier, row.buffName, tier, action);
            plugin.getGacha().grantOutcome(player, new DrawOutcome(pick, null), msg.get("lottery.reason.normal"), false, false);
            return;
        }
        if ("lottery_warp".equals(row.awardType)) {
            plugin.getGacha().dispatch("thaumcraft warp " + player.getName() + " set 0 ALL");
            player.sendMessage(msg.get("lottery.reward.warp_private"));
            return;
        }
        if ("lottery_special_item".equals(row.awardType)) {
            plugin.getPoolItems().giveItem(player, decoded);
            try {
                player.sendMessage(msg.get("lottery.award.special_item", "item", ItemText.describe(decoded)));
            } catch (Throwable t) {
                logError("发送天选之人奖项提示失败 #" + row.id, t);
            }
        }
    }

    private ItemStack decodeBlob(long awardId, String type, byte[] blob) {
        if (blob == null || blob.length == 0) {
            plugin.getLogger().warning("待发奖励 #" + awardId + "（" + type + "）物品数据为空");
            return null;
        }
        try {
            ItemStack item = ItemCodec.decode(new String(blob, StandardCharsets.UTF_8));
            if (item == null) {
                plugin.getLogger().warning("待发奖励 #" + awardId + "（" + type + "）解码结果为空，blob=" + blob.length + " 字节");
            }
            return item;
        } catch (Throwable t) {
            plugin.getLogger().warning("待发奖励 #" + awardId + "（" + type + "）解码异常，blob=" + blob.length + " 字节: " + t);
            return null;
        }
    }

    // ------------------------------------------------------------------ 自助抽卡共享额度

    public int usedToday(UUID uuid) {
        if (!isActive() || uuid == null) {
            return 0;
        }
        try {
            return db.query(new GroupDatabase.SqlFunction<Integer>() {
                @Override
                public Integer apply(Connection c) throws Exception {
                    try (PreparedStatement ps = c.prepareStatement("SELECT used FROM " + db.table("player_daily") + " WHERE group_id=? AND player_uuid=? AND day=?")) {
                        ps.setString(1, getGroupId());
                        ps.setString(2, uuid.toString());
                        ps.setString(3, LocalDate.now().toString());
                        try (ResultSet rs = ps.executeQuery()) {
                            return rs.next() ? rs.getInt(1) : 0;
                        }
                    }
                }
            });
        } catch (Throwable t) {
            logError("读取群组每日次数失败", t);
            return 0;
        }
    }

    public long cooldownLeftMillis(UUID uuid) {
        if (!isActive() || uuid == null) {
            return 0L;
        }
        try {
            final long[] until = new long[] { 0L };
            db.query(new GroupDatabase.SqlFunction<Void>() {
                @Override
                public Void apply(Connection c) throws Exception {
                    try (PreparedStatement ps = c.prepareStatement("SELECT COALESCE(MAX(cooldown_until),0) FROM " + db.table("player_daily") + " WHERE group_id=? AND player_uuid=?")) {
                        ps.setString(1, getGroupId());
                        ps.setString(2, uuid.toString());
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                until[0] = rs.getLong(1);
                            }
                        }
                    }
                    return null;
                }
            });
            return Math.max(0L, until[0] - System.currentTimeMillis());
        } catch (Throwable t) {
            logError("读取群组冷却失败", t);
            return 0L;
        }
    }

    public SelfDrawReservation tryReserveSelfDraw(final UUID uuid, final long now, final int limit, final long cooldownMillis) {
        final SelfDrawReservation res = new SelfDrawReservation();
        if (!isActive()) {
            return res;
        }
        try {
            db.transaction(new GroupDatabase.SqlFunction<Void>() {
                @Override
                public Void apply(Connection c) throws Exception {
                    String day = LocalDate.now().toString();
                    try (PreparedStatement ins = c.prepareStatement("INSERT IGNORE INTO " + db.table("player_daily") + "(group_id, player_uuid, day, used, cooldown_until) VALUES(?,?,?,0,0)")) {
                        ins.setString(1, getGroupId());
                        ins.setString(2, uuid.toString());
                        ins.setString(3, day);
                        ins.executeUpdate();
                    }
                    int used = 0;
                    long until = 0L;
                    try (PreparedStatement sel = c.prepareStatement("SELECT used, cooldown_until FROM " + db.table("player_daily") + " WHERE group_id=? AND player_uuid=? AND day=? FOR UPDATE")) {
                        sel.setString(1, getGroupId());
                        sel.setString(2, uuid.toString());
                        sel.setString(3, day);
                        try (ResultSet rs = sel.executeQuery()) {
                            if (rs.next()) {
                                used = rs.getInt(1);
                                until = rs.getLong(2);
                            }
                        }
                    }
                    if (until > now) {
                        res.ok = false;
                        res.waitSeconds = (until - now + 999L) / 1000L;
                        res.used = used;
                        return null;
                    }
                    if (used >= limit) {
                        res.ok = false;
                        res.used = used;
                        return null;
                    }
                    try (PreparedStatement upd = c.prepareStatement("UPDATE " + db.table("player_daily") + " SET used=?, cooldown_until=? WHERE group_id=? AND player_uuid=? AND day=?")) {
                        upd.setInt(1, used + 1);
                        upd.setLong(2, now + cooldownMillis);
                        upd.setString(3, getGroupId());
                        upd.setString(4, uuid.toString());
                        upd.setString(5, day);
                        upd.executeUpdate();
                    }
                    res.ok = true;
                    res.used = used + 1;
                    return null;
                }
            });
        } catch (Throwable t) {
            logError("群组自助抽卡预占失败", t);
            res.ok = false;
        }
        return res;
    }

    // ------------------------------------------------------------------ 群组大乐透

    private LotteryRound readRound(ResultSet rs) throws SQLException {
        LotteryRound r = new LotteryRound();
        r.roundNo = rs.getInt("round_no");
        r.status = rs.getString("status");
        r.startAt = rs.getLong("start_at");
        r.endAt = rs.getLong("end_at");
        r.announced = rs.getInt("announced") != 0;
        r.remindHalf = rs.getInt("remind_half") != 0;
        r.remindTen = rs.getInt("remind_ten") != 0;
        return r;
    }

    public LotteryRound getCurrentRound(long now) {
        if (!isActive()) {
            return null;
        }
        try {
            LotteryRound r = db.query(new GroupDatabase.SqlFunction<LotteryRound>() {
                @Override
                public LotteryRound apply(Connection c) throws Exception {
                    try (PreparedStatement ps = c.prepareStatement("SELECT round_no,status,start_at,end_at,announced,remind_half,remind_ten FROM " + db.table("lottery_rounds") + " WHERE group_id=? ORDER BY round_no DESC LIMIT 1")) {
                        ps.setString(1, getGroupId());
                        try (ResultSet rs = ps.executeQuery()) {
                            return rs.next() ? readRound(rs) : null;
                        }
                    }
                }
            });
            if (r == null) {
                initLotteryRound(now, true);
                r = getCurrentRound(now);
            }
            return r;
        } catch (Throwable t) {
            logError("读取群组大乐透轮次失败", t);
            return null;
        }
    }

    private int createNextRound(Connection c, int prevRound, long prevStart, long now) throws SQLException {
        long period = plugin.getSettings().lotteryPeriodMillis();
        long start = prevStart + period;
        if (start < now - 60000L) {
            start = now + 1000L;
        }
        long end = start + period;
        int next = prevRound + 1;
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + db.table("lottery_rounds")
                + "(group_id, round_no, status, start_at, end_at, announced, remind_half, remind_ten) VALUES(?,?, 'open', ?,?,0,0,0)")) {
            ps.setString(1, getGroupId());
            ps.setInt(2, next);
            ps.setLong(3, start);
            ps.setLong(4, end);
            ps.executeUpdate();
        }
        return next;
    }

    public void initLotteryRound(final long now, final boolean first) {
        if (!isActive()) {
            return;
        }
        try {
            db.transaction(new GroupDatabase.SqlFunction<Void>() {
                @Override
                public Void apply(Connection c) throws Exception {
                    int maxRound = 0;
                    try (PreparedStatement ps = c.prepareStatement("SELECT COALESCE(MAX(round_no),0) FROM " + db.table("lottery_rounds") + " WHERE group_id=? FOR UPDATE")) {
                        ps.setString(1, getGroupId());
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                maxRound = rs.getInt(1);
                            }
                        }
                    }
                    long start = now;
                    long end = now + plugin.getSettings().lotteryPeriodMillis();
                    if (!first && maxRound > 0) {
                        start = now + 1000L;
                        end = start + plugin.getSettings().lotteryPeriodMillis();
                    }
                    try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + db.table("lottery_rounds")
                            + "(group_id, round_no, status, start_at, end_at, announced, remind_half, remind_ten) VALUES(?,?, 'open', ?,?,0,0,0)")) {
                        ps.setString(1, getGroupId());
                        ps.setInt(2, maxRound + 1);
                        ps.setLong(3, start);
                        ps.setLong(4, end);
                        ps.executeUpdate();
                    }
                    return null;
                }
            });
        } catch (Throwable t) {
            logError("初始化群组大乐透失败", t);
        }
    }

    public String lotteryPhase(long now) {
        Messages msg = plugin.getMessages();
        LotteryRound r = getCurrentRound(now);
        if (r == null) {
            return msg.get("lottery.phase.uninit");
        }
        if (now >= r.endAt) {
            return msg.get("lottery.phase.pending");
        }
        if (now < r.startAt) {
            return msg.get("lottery.phase.waiting");
        }
        return msg.get("lottery.phase.signup");
    }

    public int lotterySlotCount(long now) {
        LotteryRound r = getCurrentRound(now);
        if (r == null) {
            return plugin.getSettings().lotteryMinSlots;
        }
        int joined = lotteryEnteredCount(r.roundNo);
        return plugin.getSettings().lotteryMinSlots + joined * plugin.getSettings().lotterySlotsPerEntry;
    }

    public int lotteryEnteredCount(final int roundNo) {
        if (!isActive()) {
            return 0;
        }
        try {
            return db.query(new GroupDatabase.SqlFunction<Integer>() {
                @Override
                public Integer apply(Connection c) throws Exception {
                    try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM " + db.table("lottery_entries") + " WHERE group_id=? AND round_no=?")) {
                        ps.setString(1, getGroupId());
                        ps.setInt(2, roundNo);
                        try (ResultSet rs = ps.executeQuery()) {
                            return rs.next() ? rs.getInt(1) : 0;
                        }
                    }
                }
            });
        } catch (Throwable t) {
            logError("统计群组大乐透报名失败", t);
            return 0;
        }
    }

    public int currentLotteryRoundNo() {
        LotteryRound r = getCurrentRound(System.currentTimeMillis());
        return r == null ? 0 : r.roundNo;
    }

    public int currentLotteryEnteredCount() {
        LotteryRound r = getCurrentRound(System.currentTimeMillis());
        return r == null ? 0 : lotteryEnteredCount(r.roundNo);
    }

    public long currentLotteryStart() {
        LotteryRound r = getCurrentRound(System.currentTimeMillis());
        return r == null ? 0L : r.startAt;
    }

    public long currentLotteryEnd() {
        LotteryRound r = getCurrentRound(System.currentTimeMillis());
        return r == null ? 0L : r.endAt;
    }

    public List<String> currentLotteryEnteredNames() {
        List<String> out = new ArrayList<String>();
        if (!isActive()) {
            return out;
        }
        final LotteryRound r = getCurrentRound(System.currentTimeMillis());
        if (r == null) {
            return out;
        }
        try {
            return db.query(new GroupDatabase.SqlFunction<List<String>>() {
                @Override
                public List<String> apply(Connection c) throws Exception {
                    List<String> names = new ArrayList<String>();
                    try (PreparedStatement ps = c.prepareStatement("SELECT player_name FROM " + db.table("lottery_entries") + " WHERE group_id=? AND round_no=? ORDER BY entered_at ASC")) {
                        ps.setString(1, getGroupId());
                        ps.setInt(2, r.roundNo);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                names.add(rs.getString(1));
                            }
                        }
                    }
                    return names;
                }
            });
        } catch (Throwable t) {
            logError("读取群组大乐透报名名单失败", t);
            return out;
        }
    }

    public long lotteryNextStart(long now) {
        LotteryRound r = getCurrentRound(now);
        if (r == null) {
            return now;
        }
        return r.startAt > now ? r.startAt : r.startAt + plugin.getSettings().lotteryPeriodMillis();
    }

    public String lotteryStatusLine(long now) {
        Messages msg = plugin.getMessages();
        LotteryRound r = getCurrentRound(now);
        if (r == null) {
            return msg.get("lottery.admin.uninit");
        }
        int entered = lotteryEnteredCount(r.roundNo);
        int slots = plugin.getSettings().lotteryMinSlots + entered * plugin.getSettings().lotterySlotsPerEntry;
        return msg.get("lottery.status_line", "round", r.roundNo, "phase", lotteryPhase(now), "joined", entered,
                "end", TimeText.clock(r.endAt), "slots", slots, "min", plugin.getSettings().lotteryMinSlots,
                "next", TimeText.clockShort(lotteryNextStart(now)));
    }

    public boolean hasJoinedLottery(final Player player) {
        final LotteryRound r = getCurrentRound(System.currentTimeMillis());
        if (r == null) {
            return false;
        }
        try {
            return db.query(new GroupDatabase.SqlFunction<Boolean>() {
                @Override
                public Boolean apply(Connection c) throws Exception {
                    try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM " + db.table("lottery_entries") + " WHERE group_id=? AND round_no=? AND player_uuid=?")) {
                        ps.setString(1, getGroupId());
                        ps.setInt(2, r.roundNo);
                        ps.setString(3, player.getUniqueId().toString());
                        try (ResultSet rs = ps.executeQuery()) {
                            return rs.next();
                        }
                    }
                }
            });
        } catch (Throwable t) {
            logError("查询群组大乐透报名失败", t);
            return false;
        }
    }

    public boolean joinLottery(final Player player) {
        Messages msg = plugin.getMessages();
        if (!isActive()) {
            player.sendMessage(msg.get("lottery.join.db_unavailable"));
            return false;
        }
        long now = System.currentTimeMillis();
        final LotteryRound r = getCurrentRound(now);
        if (r == null) {
            player.sendMessage(msg.get("lottery.join.uninit"));
            return false;
        }
        if (now < r.startAt || now >= r.endAt) {
            long nxt = r.startAt > now ? r.startAt : r.startAt + plugin.getSettings().lotteryPeriodMillis();
            player.sendMessage(msg.get("lottery.join.not_open", "next", TimeText.clockShort(nxt)));
            return false;
        }
        try {
            int rows = db.transaction(new GroupDatabase.SqlFunction<Integer>() {
                @Override
                public Integer apply(Connection c) throws Exception {
                    try (PreparedStatement ins = c.prepareStatement("INSERT IGNORE INTO " + db.table("lottery_entries") + "(group_id, round_no, player_uuid, player_name, server_id, entered_at) VALUES(?,?,?,?,?,?)")) {
                        ins.setString(1, getGroupId());
                        ins.setInt(2, r.roundNo);
                        ins.setString(3, player.getUniqueId().toString());
                        ins.setString(4, player.getName());
                        ins.setString(5, getServerId());
                        ins.setLong(6, now);
                        return ins.executeUpdate();
                    }
                }
            });
            if (rows == 0) {
                player.sendMessage(msg.get("lottery.join.already"));
                return false;
            }
            player.sendMessage(msg.get("lottery.join.success", "left", TimeText.mmss(r.endAt - now)));
            plugin.getGacha().dispatch("title " + player.getName() + " title " + msg.get("lottery.join.title.json"));
            plugin.getGacha().dispatch("title " + player.getName() + " subtitle "
                    + msg.get("lottery.join.subtitle.json", "round", r.roundNo));
            return true;
        } catch (Throwable t) {
            logError("群组大乐透报名失败", t);
            player.sendMessage(msg.get("lottery.join.failed"));
            return false;
        }
    }



    public void tickLottery(long now) {
        if (!isActive()) {
            return;
        }
        try {
            LotteryRound r = getCurrentRound(now);
            if (r == null || now < r.startAt) {
                return;
            }
            Messages msg = plugin.getMessages();
            int joined = lotteryEnteredCount(r.roundNo);
            int slots = plugin.getSettings().lotteryMinSlots + joined * plugin.getSettings().lotterySlotsPerEntry;
            if (!r.announced) {
                final int roundNo = r.roundNo;
                boolean won = tryFlag(roundNo, "announced");
                if (won) {
                    emitBroadcast(msg.get("lottery.open.title"), msg.get("lottery.open.body",
                            "prefix", msg.get("gacha.prefix"), "round", roundNo,
                            "hours", plugin.getSettings().lotteryPeriodHours, "joined", joined, "slots", slots));
                }
            }
            long left = r.endAt - now;
            if (left <= 0L) {
                drawLottery(now);
                return;
            }
            if (!r.remindHalf && left <= plugin.getSettings().remindHalfSeconds * 1000L) {
                if (tryFlag(r.roundNo, "remind_half")) {
                    emitBroadcast(msg.get("lottery.remind.half.body", "prefix", msg.get("gacha.prefix"),
                            "round", r.roundNo, "label", msg.get("lottery.remind.half.label"), "joined", joined, "slots", slots));
                }
                if (left <= plugin.getSettings().remindLastSeconds * 1000L && !r.remindTen) {
                    if (tryFlag(r.roundNo, "remind_ten")) {
                        emitBroadcast(msg.get("lottery.remind.ten.body", "prefix", msg.get("gacha.prefix"),
                                "round", r.roundNo, "label", msg.get("lottery.remind.ten.label"), "joined", joined, "slots", slots));
                    }
                }
            } else if (!r.remindTen && left <= plugin.getSettings().remindLastSeconds * 1000L) {
                if (tryFlag(r.roundNo, "remind_ten")) {
                    emitBroadcast(msg.get("lottery.remind.ten.body", "prefix", msg.get("gacha.prefix"),
                            "round", r.roundNo, "label", msg.get("lottery.remind.ten.label"), "joined", joined, "slots", slots));
                }
            }
        } catch (Throwable t) {
            logError("群组大乐透巡检失败", t);
        }
    }

    private boolean tryFlag(final int roundNo, final String column) throws Exception {
        return db.transaction(new GroupDatabase.SqlFunction<Boolean>() {
            @Override
            public Boolean apply(Connection c) throws Exception {
                try (PreparedStatement upd = c.prepareStatement("UPDATE " + db.table("lottery_rounds") + " SET " + column + "=1 WHERE group_id=? AND round_no=? AND " + column + "=0")) {
                    upd.setString(1, getGroupId());
                    upd.setInt(2, roundNo);
                    return upd.executeUpdate() == 1;
                }
            }
        });
    }

    /** 按正常档位概率抽取一份基础奖励：先按档位权重抽档，再在该档内置 buff 与直接进奖池投稿中等概率抽取。 */
    private DrawOutcome drawLotteryBaseReward(List<PoolItem> normalPool) {
        for (int attempt = 0; attempt < 200; attempt++) {
            Tier tier = Tier.draw(random);
            List<BuffPick> builtins = BuffPool.forTier(tier);
            List<PoolItem> cards = new ArrayList<PoolItem>();
            for (PoolItem card : normalPool) {
                if (card.tier == tier) {
                    cards.add(card);
                }
            }
            int total = builtins.size() + cards.size();
            if (total == 0) {
                continue;
            }
            int idx = random.nextInt(total);
            if (idx < builtins.size()) {
                return new DrawOutcome(builtins.get(idx), null);
            }
            PoolItem chosen = cards.get(idx - builtins.size());
            normalPool.remove(chosen);
            return new DrawOutcome(null, chosen);
        }
        List<BuffPick> fallback = BuffPool.highTierPool();
        return new DrawOutcome(fallback.get(random.nextInt(fallback.size())), null);
    }

    private void insertClaimedItemAward(Connection c, PoolItem card, String who, String whoName, long now, Messages msg) throws Exception {
        try (PreparedStatement upd = c.prepareStatement("UPDATE " + db.table("pool_items") + " SET status='claimed', claimed_by_uuid=?, claimed_by_name=?, claimed_server=?, claimed_at=?, claim_token=? WHERE group_id=? AND id=? AND status='active'")) {
            upd.setString(1, who);
            upd.setString(2, whoName);
            upd.setString(3, getServerId());
            upd.setLong(4, now);
            upd.setString(5, UUID.randomUUID().toString());
            upd.setString(6, getGroupId());
            upd.setLong(7, card.id);
            if (upd.executeUpdate() != 1) {
                throw new SQLException("大乐透池投稿领取状态更新失败: id=" + card.id);
            }
        }
        try (PreparedStatement ins = c.prepareStatement("INSERT INTO " + db.table("awards")
                + "(group_id, award_type, player_uuid, player_name, item_blob, type_key, tier, total_units, extra, reason, status, created_at, source_id) VALUES(?, 'lottery_item', ?,?,?,?,?,?,?,?, 'pending', ?, ?)")) {
            ins.setString(1, getGroupId());
            ins.setString(2, who);
            ins.setString(3, whoName);
            ins.setBytes(4, ItemCodec.encode(card.item).getBytes(StandardCharsets.UTF_8));
            ins.setString(5, plugin.getPoolItems().typeKey(card.item));
            ins.setString(6, card.tier.name());
            ins.setInt(7, card.item.getAmount());
            ins.setString(8, card.donorName);
            ins.setString(9, msg.get("lottery.reason.normal"));
            ins.setLong(10, now);
            ins.setLong(11, card.id);
            ins.executeUpdate();
        }
    }

    private String outcomeText(DrawOutcome outcome) {
        Messages msg = plugin.getMessages();
        if (outcome.isCard()) {
            return msg.get("lottery.outcome.card", "tier", outcome.card.tier.getDisplay(),
                    "item", outcome.card.describe(), "donor", outcome.card.donorName);
        }
        return msg.get("lottery.outcome.buff", "tier", outcome.pick.tier.getDisplay(), "name", outcome.pick.name);
    }

    public boolean drawLottery(final long now) {
        if (!isActive()) {
            return false;
        }
        final Messages msg = plugin.getMessages();
        try {
            boolean ok = db.transaction(new GroupDatabase.SqlFunction<Boolean>() {
                @Override
                public Boolean apply(Connection c) throws Exception {
                    LotteryRound r = null;
                    try (PreparedStatement ps = c.prepareStatement("SELECT round_no,status,start_at,end_at,announced,remind_half,remind_ten FROM " + db.table("lottery_rounds") + " WHERE group_id=? ORDER BY round_no DESC LIMIT 1 FOR UPDATE")) {
                        ps.setString(1, getGroupId());
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                r = readRound(rs);
                            }
                        }
                    }
                    if (r == null || !"open".equals(r.status)) {
                        return false;
                    }
                    try (PreparedStatement upd = c.prepareStatement("UPDATE " + db.table("lottery_rounds") + " SET status='drawing', drawn_by=?, drawn_at=? WHERE group_id=? AND round_no=? AND status='open'")) {
                        upd.setString(1, getServerId());
                        upd.setLong(2, now);
                        upd.setString(3, getGroupId());
                        upd.setInt(4, r.roundNo);
                        if (upd.executeUpdate() != 1) {
                            return false;
                        }
                    }
                    final int roundNo = r.roundNo;
                    final int specialThreshold = readSpecialThreshold(c, false);
                    List<Map.Entry<String, String>> entries = new ArrayList<Map.Entry<String, String>>();
                    try (PreparedStatement ps = c.prepareStatement("SELECT player_uuid, player_name FROM " + db.table("lottery_entries") + " WHERE group_id=? AND round_no=? ORDER BY entered_at ASC")) {
                        ps.setString(1, getGroupId());
                        ps.setInt(2, roundNo);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                entries.add(new java.util.AbstractMap.SimpleEntry<String, String>(rs.getString(1), rs.getString(2)));
                            }
                        }
                    }
                    int joined = entries.size();
                    if (joined == 0) {
                        emitBroadcastIn(c, msg.get("lottery.draw.empty", "prefix", msg.get("gacha.prefix"),
                                "round", roundNo, "threshold", specialThreshold));
                        try (PreparedStatement ps = c.prepareStatement("UPDATE " + db.table("lottery_rounds") + " SET status='drawn', result_summary='流局' WHERE group_id=? AND round_no=?")) {
                            ps.setString(1, getGroupId());
                            ps.setInt(2, roundNo);
                            ps.executeUpdate();
                        }
                        createNextRound(c, roundNo, r.startAt, now);
                        return false;
                    }
                    List<BuffPick> hiPool = BuffPool.highTierPool();
                    int slots = plugin.getSettings().lotteryMinSlots + joined * plugin.getSettings().lotterySlotsPerEntry;
                    String[] drawn = new String[slots];
                    for (int i = 0; i < slots; i++) {
                        drawn[i] = entries.get(random.nextInt(entries.size())).getKey();
                    }
                    Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
                    for (String who : drawn) {
                        Integer old = counts.get(who);
                        counts.put(who, old == null ? 1 : old + 1);
                    }
                    Map<String, String> nameById = new LinkedHashMap<String, String>();
                    for (Map.Entry<String, String> e : entries) {
                        nameById.put(e.getKey(), e.getValue());
                    }
                    List<PoolItem> cardPool = new ArrayList<PoolItem>();
                    try (PreparedStatement ps = c.prepareStatement("SELECT id,channel,donor_uuid,donor_name,tier,created_at,item_blob,guaranteed FROM " + db.table("pool_items") + " WHERE group_id=? AND channel='lottery' AND status='active' ORDER BY id FOR UPDATE")) {
                        ps.setString(1, getGroupId());
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                PoolItem item = readPoolItem(rs);
                                if (item != null) {
                                    cardPool.add(item);
                                }
                            }
                        }
                    }
                    List<PoolItem> normalPool = new ArrayList<PoolItem>();
                    List<PoolItem> guaranteedPool = new ArrayList<PoolItem>();
                    for (PoolItem card : cardPool) {
                        if (card.guaranteed) {
                            guaranteedPool.add(card);
                        } else {
                            normalPool.add(card);
                        }
                    }
                    final int guaranteedCount = guaranteedPool.size();
                    Map<String, List<DrawOutcome>> wins = new LinkedHashMap<String, List<DrawOutcome>>();
                    // 直接进奖池的投稿参与名额随机抽取；选择「本次大乐透开奖」的投稿全部额外发放。
                    for (Map.Entry<String, Integer> ce : counts.entrySet()) {
                        String who = ce.getKey();
                        List<DrawOutcome> picks = new ArrayList<DrawOutcome>();
                        wins.put(who, picks);
                        for (int i = 0; i < ce.getValue(); i++) {
                            DrawOutcome outcome = drawLotteryBaseReward(normalPool);
                            picks.add(outcome);
                            if (outcome.isCard()) {
                                insertClaimedItemAward(c, outcome.card, who, nameById.get(who), now, msg);
                            } else {
                                BuffPick pick = outcome.pick;
                                try (PreparedStatement ins = c.prepareStatement("INSERT INTO " + db.table("awards")
                                        + "(group_id, award_type, player_uuid, player_name, tier, buff_id, amplifier, buff_name, buff_action, reason, status, created_at) VALUES(?, 'lottery_buff', ?,?,?,?,?,?,?,?, 'pending', ?)")) {
                                    ins.setString(1, getGroupId());
                                    ins.setString(2, who);
                                    ins.setString(3, nameById.get(who));
                                    ins.setString(4, pick.tier.name());
                                    ins.setInt(5, pick.potionId);
                                    ins.setInt(6, pick.amplifier);
                                    ins.setString(7, pick.name);
                                    ins.setString(8, pick.action.name());
                                    ins.setString(9, msg.get("lottery.reason.normal"));
                                    ins.setLong(10, now);
                                    ins.executeUpdate();
                                }
                            }
                        }
                    }
                    for (PoolItem card : guaranteedPool) {
                        Map.Entry<String, String> winner = entries.get(random.nextInt(entries.size()));
                        String who = winner.getKey();
                        String whoName = winner.getValue();
                        List<DrawOutcome> picks = wins.get(who);
                        if (picks == null) {
                            picks = new ArrayList<DrawOutcome>();
                            wins.put(who, picks);
                        }
                        picks.add(new DrawOutcome(null, card));
                        insertClaimedItemAward(c, card, who, whoName, now, msg);
                    }
                    String chosenName = null;
                    List<SpecialItem> specialPrizes = new ArrayList<SpecialItem>();
                    if (joined >= specialThreshold) {
                        Map.Entry<String, String> pick = entries.get(random.nextInt(entries.size()));
                        chosenName = pick.getValue();
                        try (PreparedStatement ins = c.prepareStatement("INSERT INTO " + db.table("awards")
                                + "(group_id, award_type, player_uuid, player_name, reason, status, created_at) VALUES(?, 'lottery_warp', ?,?, ?, 'pending', ?)")) {
                            ins.setString(1, getGroupId());
                            ins.setString(2, pick.getKey());
                            ins.setString(3, pick.getValue());
                            ins.setString(4, msg.get("lottery.reason.warp"));
                            ins.setLong(5, now);
                            ins.executeUpdate();
                        }
                        specialPrizes = consumeSpecialItems(c, pick.getKey(), pick.getValue(), msg.get("lottery.reason.special"), now);
                    }
                    List<String> lines = new ArrayList<String>();
                    lines.add(msg.get("lottery.draw.title", "prefix", msg.get("gacha.prefix")));
                    lines.add(msg.get("lottery.draw.intro", "prefix", msg.get("gacha.prefix"), "round", roundNo, "joined", joined,
                            "slots", slots, "items", guaranteedCount, "total", slots + guaranteedCount));
                    List<Map.Entry<String, List<DrawOutcome>>> ordered = new ArrayList<Map.Entry<String, List<DrawOutcome>>>(wins.entrySet());
                    Collections.sort(ordered, new Comparator<Map.Entry<String, List<DrawOutcome>>>() {
                        @Override
                        public int compare(Map.Entry<String, List<DrawOutcome>> a, Map.Entry<String, List<DrawOutcome>> b) {
                            return Integer.compare(b.getValue().size(), a.getValue().size());
                        }
                    });
                    for (int i = 0; i < ordered.size() && i < 3; i++) {
                        Map.Entry<String, List<DrawOutcome>> e = ordered.get(i);
                        List<DrawOutcome> picks = e.getValue();
                        StringBuilder names = new StringBuilder();
                        for (int j = 0; j < picks.size() && j < 3; j++) {
                            if (j > 0) {
                                names.append(msg.get("common.list_sep"));
                            }
                            names.append(outcomeText(picks.get(j)));
                        }
                        String more = picks.size() > 3 ? msg.get("lottery.draw.more", "count", picks.size() - 3) : "";
                        lines.add(msg.get("lottery.draw.winner_line", "prefix", msg.get("gacha.prefix"),
                                "player", nameById.get(e.getKey()), "count", picks.size(), "names", names.toString(), "more", more));
                    }
                    if (chosenName != null) {
                        lines.add(msg.get("lottery.draw.warp", "prefix", msg.get("gacha.prefix"), "chosen", chosenName));
                        if (!specialPrizes.isEmpty()) {
                            lines.add(msg.get("lottery.draw.warp_prizes", "prefix", msg.get("gacha.prefix"),
                                    "items", specialSummary(specialPrizes, msg)));
                        }
                    } else {
                        lines.add(msg.get("lottery.draw.no_warp", "prefix", msg.get("gacha.prefix"), "joined", joined,
                                "threshold", specialThreshold));
                    }
                    emitBroadcastIn(c, lines.toArray(new String[0]));
                    for (Map.Entry<String, List<DrawOutcome>> e : wins.entrySet()) {
                        List<DrawOutcome> picks = e.getValue();
                        StringBuilder text = new StringBuilder();
                        for (int i = 0; i < picks.size() && i < 10; i++) {
                            if (i > 0) {
                                text.append(msg.get("common.list_sep"));
                            }
                            text.append(outcomeText(picks.get(i)));
                        }
                        if (picks.size() > 10) {
                            text.append(msg.get("lottery.reward.more", "count", picks.size() - 10));
                        }
                        try (PreparedStatement ins = c.prepareStatement("INSERT INTO " + db.table("lottery_results")
                                + "(group_id, round_no, player_uuid, player_name, pick_count, picks_text, notified, created_at) VALUES(?,?,?,?,?,?,0,?)")) {
                            ins.setString(1, getGroupId());
                            ins.setInt(2, roundNo);
                            ins.setString(3, e.getKey());
                            ins.setString(4, nameById.get(e.getKey()));
                            ins.setInt(5, picks.size());
                            ins.setString(6, text.toString());
                            ins.setLong(7, now);
                            ins.executeUpdate();
                        }
                    }
                    String summary = joinLines(lines.toArray(new String[0]));
                    try (PreparedStatement upd = c.prepareStatement("UPDATE " + db.table("lottery_rounds") + " SET status='drawn', result_summary=? WHERE group_id=? AND round_no=?")) {
                        upd.setString(1, summary);
                        upd.setString(2, getGroupId());
                        upd.setInt(3, roundNo);
                        upd.executeUpdate();
                    }
                    createNextRound(c, roundNo, r.startAt, now);
                    plugin.getLogger().info("群组大乐透第 " + roundNo + " 期开奖：" + joined + " 人报名，" + slots + " 个名额，"
                            + guaranteedCount + " 格本次必发投稿奖励已全部发放，" + wins.size() + " 人中奖（执行节点 " + getServerId() + "）");
                    return true;
                }
            });
            if (ok) {
                try {
                    pollAwards(now);
                    notifyLotteryResults(now);
                } catch (Throwable t) {
                    logError("群组大乐透开奖后投递奖励失败", t);
                }
            }
            return ok;
        } catch (Throwable t) {
            logError("群组大乐透开奖失败", t);
            return false;
        }
    }

    private void emitBroadcastIn(Connection c, String... lines) throws SQLException {
        writeEvent(c, "lottery_draw", joinLines(lines));
    }

    private void notifyLotteryResults(long now) throws Exception {
        final List<String[]> rows = new ArrayList<String[]>();
        db.transaction(new GroupDatabase.SqlFunction<Void>() {
            @Override
            public Void apply(Connection c) throws Exception {
                try (PreparedStatement ps = c.prepareStatement("SELECT round_no,player_uuid,player_name,pick_count,picks_text,created_at FROM " + db.table("lottery_results") + " WHERE group_id=? AND notified=0 ORDER BY round_no ASC, created_at ASC LIMIT 200")) {
                    ps.setString(1, getGroupId());
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            rows.add(new String[] { String.valueOf(rs.getInt(1)), rs.getString(2), rs.getString(3),
                                    String.valueOf(rs.getInt(4)), rs.getString(5), String.valueOf(rs.getLong(6)) });
                        }
                    }
                }
                return null;
            }
        });
        for (String[] row : rows) {
            Player p = null;
            try {
                p = Bukkit.getPlayer(UUID.fromString(row[1]));
            } catch (Throwable ignored) {
            }
            if (p == null || !p.isOnline()) {
                continue;
            }
            if (markNotified(row[0], row[1])) {
                p.sendMessage(plugin.getMessages().get("lottery.reward.message", "round", Integer.parseInt(row[0]),
                        "count", Integer.parseInt(row[3]), "picks", row[4]));
            }
        }
    }

    private boolean markNotified(final String roundNo, final String uuid) throws Exception {
        return db.transaction(new GroupDatabase.SqlFunction<Boolean>() {
            @Override
            public Boolean apply(Connection c) throws Exception {
                try (PreparedStatement upd = c.prepareStatement("UPDATE " + db.table("lottery_results") + " SET notified=1 WHERE group_id=? AND round_no=? AND player_uuid=? AND notified=0")) {
                    upd.setString(1, getGroupId());
                    upd.setInt(2, Integer.parseInt(roundNo));
                    upd.setString(3, uuid);
                    return upd.executeUpdate() == 1;
                }
            }
        });
    }

    // ------------------------------------------------------------------ 状态与诊断

    public List<String> statusLines() {
        Messages msg = plugin.getMessages();
        List<String> out = new ArrayList<String>();
        out.add(msg.get("group.status.header", "enabled", enabled ? msg.get("common.on") : msg.get("common.off"),
                "db", isActive() ? msg.get("common.connected") : msg.get("common.disconnected"),
                "group", getGroupId(), "server", getServerId()));
        if (!isActive()) {
            return out;
        }
        try {
            db.query(new GroupDatabase.SqlFunction<Void>() {
                @Override
                public Void apply(Connection c) throws Exception {
                    out.add(msg.get("group.status.schema", "version", GroupDatabase.SCHEMA_VERSION, "prefix", plugin.getSettings().groupTablePrefix));
                    try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM " + db.table("pool_items") + " WHERE group_id=? AND status='active'")) {
                        ps.setString(1, getGroupId());
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                out.add(msg.get("group.status.pool", "count", rs.getInt(1)));
                            }
                        }
                    }
                    try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM " + db.table("awards") + " WHERE group_id=? AND status='pending'")) {
                        ps.setString(1, getGroupId());
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                out.add(msg.get("group.status.awards", "count", rs.getInt(1)));
                            }
                        }
                    }
                    try (PreparedStatement ps = c.prepareStatement("SELECT server_id, online_count, last_heartbeat FROM " + db.table("nodes") + " WHERE group_id=? ORDER BY server_id")) {
                        ps.setString(1, getGroupId());
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                long ago = System.currentTimeMillis() - rs.getLong(3);
                                out.add(msg.get("group.status.node", "server", rs.getString(1), "online", rs.getInt(2), "ago", ago / 1000L));
                            }
                        }
                    }
                    return null;
                }
            });
        } catch (Throwable t) {
            out.add(msg.get("group.status.error", "message", t.getMessage()));
        }
        return out;
    }

    public int pendingAwardCount() {
        if (!isActive()) {
            return 0;
        }
        try {
            return db.query(new GroupDatabase.SqlFunction<Integer>() {
                @Override
                public Integer apply(Connection c) throws Exception {
                    try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM " + db.table("awards") + " WHERE group_id=? AND status='pending'")) {
                        ps.setString(1, getGroupId());
                        try (ResultSet rs = ps.executeQuery()) {
                            return rs.next() ? rs.getInt(1) : 0;
                        }
                    }
                }
            });
        } catch (Throwable t) {
            return 0;
        }
    }
}
