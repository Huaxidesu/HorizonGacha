package dev.dsmnh.horizon.gacha.service;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.api.Announcement;
import dev.dsmnh.horizon.gacha.api.TeleportAnnouncementReceipt;
import dev.dsmnh.horizon.gacha.api.TeleportInviteSpec;
import dev.dsmnh.horizon.gacha.api.TeleportRoute;
import dev.dsmnh.horizon.gacha.api.TeleportRouteResult;
import dev.dsmnh.horizon.gacha.group.GroupDatabase;
import dev.dsmnh.horizon.gacha.group.GroupService;

/** v2 受限传送邀请：Gacha 保存不透明令牌与跨服待办，Mob 仅负责本地解析 targetKey 并传送。 */
public final class TeleportService {
    private static final long TICKET_MILLIS = 120000L;
    /** 过期令牌保留十分钟只读宽限期，使重复点击被明确识别为 EXPIRED。 */
    private static final long EXPIRED_TOKEN_RETENTION_MILLIS = 600000L;
    private final HorizonGachaPlugin plugin;
    private final Map<String, TeleportRoute> localTokens = new LinkedHashMap<String, TeleportRoute>();
    private final File localFile;
    private long lastCleanup;

    public TeleportService(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
        this.localFile = new File(plugin.getDataFolder(), "addon-teleports.yml");
        loadLocal();
    }

    private void loadLocal() {
        if (!localFile.isFile()) {
            return;
        }
        try {
            YamlConfiguration y = YamlConfiguration.loadConfiguration(localFile);
            for (Map<?, ?> raw : y.getMapList("tokens")) {
                TeleportRoute r = new TeleportRoute(str(raw.get("token")), str(raw.get("namespace")),
                        str(raw.get("source-server")), str(raw.get("target-key")), str(raw.get("button-label")),
                        str(raw.get("button-hover")), lng(raw.get("created-at")), lng(raw.get("expires-at")));
                if (r.token != null && r.namespace != null && r.sourceServer != null && r.targetKey != null
                        && r.buttonLabel != null && r.buttonHover != null) {
                    try {
                        UUID.fromString(r.token);
                        localTokens.put(r.token.toLowerCase(), r);
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("读取本地传送令牌失败（忽略损坏文件）: " + t);
        }
    }

    private void saveLocal() {
        try {
            YamlConfiguration y = new YamlConfiguration();
            List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
            for (TeleportRoute r : localTokens.values()) {
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("token", r.token);
                m.put("namespace", r.namespace);
                m.put("source-server", r.sourceServer);
                m.put("target-key", r.targetKey);
                m.put("button-label", r.buttonLabel);
                m.put("button-hover", r.buttonHover);
                m.put("created-at", r.createdAt);
                m.put("expires-at", r.expiresAt);
                rows.add(m);
            }
            y.set("tokens", rows);
            if (!localFile.getParentFile().isDirectory() && !localFile.getParentFile().mkdirs()) {
                throw new java.io.IOException("无法创建数据目录");
            }
            y.save(localFile);
        } catch (Throwable t) {
            plugin.getLogger().warning("保存本地传送令牌失败: " + t);
        }
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o);
    }

    private static long lng(Object o) {
        try {
            return o == null ? 0L : Long.parseLong(String.valueOf(o));
        } catch (Throwable t) {
            return 0L;
        }
    }

    private static boolean isUuid(String value) {
        try {
            return value != null && UUID.fromString(value).toString().equalsIgnoreCase(value);
        } catch (Throwable t) {
            return false;
        }
    }

    private static TeleportRouteResult error(String code, String message) {
        return new TeleportRouteResult(code, code, message, null);
    }

    /** 写令牌并请 AnnouncementService 广播/排队可点击公告；失败时撤销令牌。 */
    public TeleportAnnouncementReceipt announceTeleport(String namespace, Announcement announcement, TeleportInviteSpec spec) {
        AddonValidation.Problem problem = AddonValidation.validateAnnouncement(announcement);
        if (problem != null) {
            return TeleportAnnouncementReceipt.rejected(null, problem.code, problem.message);
        }
        long now = System.currentTimeMillis();
        problem = AddonValidation.validateTeleportInvite(spec, now);
        if (problem != null) {
            return TeleportAnnouncementReceipt.rejected(null, problem.code, problem.message);
        }
        GroupService group = plugin.getGroup();
        boolean groupEnabled = group != null && group.isEnabled();
        if (groupEnabled && !group.isActive()) {
            return TeleportAnnouncementReceipt.rejected(null, AddonValidation.DATABASE_UNAVAILABLE, "群组数据库未连接，无法创建跨服传送邀请");
        }
        int ttl = AddonValidation.teleportTtlSeconds(spec.ttlSeconds);
        long expiresAt = now + ttl * 1000L;
        String token = UUID.randomUUID().toString();
        String source = groupEnabled ? group.getServerId() : plugin.getSettings().serverId;
        TeleportRoute route = new TeleportRoute(token, namespace, source, spec.targetKey, spec.buttonLabel,
                spec.buttonHover, now, expiresAt);
        boolean persisted;
        if (groupEnabled) {
            persisted = insertRoute(group.getDatabase(), group.getGroupId(), route);
        } else {
            localTokens.put(token, route);
            saveLocal();
            persisted = true;
        }
        if (!persisted) {
            return TeleportAnnouncementReceipt.rejected(null, AddonValidation.DATABASE_UNAVAILABLE, "传送令牌写入失败");
        }
        TeleportAnnouncementReceipt receipt = plugin.getAnnouncements().announceTeleport(namespace, announcement, token,
                expiresAt, spec.buttonLabel, spec.buttonHover);
        if (!receipt.accepted) {
            if (groupEnabled) {
                deleteRoute(group.getDatabase(), group.getGroupId(), token);
            } else {
                localTokens.remove(token);
                saveLocal();
            }
            return TeleportAnnouncementReceipt.rejected(receipt.announcementId, receipt.errorCode, receipt.errorMessage);
        }
        return receipt;
    }

    private boolean insertRoute(final GroupDatabase db, final String gid, final TeleportRoute r) {
        try {
            db.transaction(new GroupDatabase.SqlFunction<Void>() {
                @Override
                public Void apply(Connection c) throws Exception {
                    try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + db.table("addon_teleports")
                            + " (token,group_id,namespace,source_server,target_key,button_label,button_hover,created_at,expires_at) VALUES (?,?,?,?,?,?,?,?,?)")) {
                        ps.setString(1, r.token);
                        ps.setString(2, gid);
                        ps.setString(3, r.namespace);
                        ps.setString(4, r.sourceServer);
                        ps.setString(5, r.targetKey);
                        ps.setString(6, r.buttonLabel);
                        ps.setString(7, r.buttonHover);
                        ps.setLong(8, r.createdAt);
                        ps.setLong(9, r.expiresAt);
                        ps.executeUpdate();
                    }
                    return null;
                }
            });
            return true;
        } catch (Throwable t) {
            plugin.getLogger().warning("写入跨服传送令牌失败: " + t);
            return false;
        }
    }

    private void deleteRoute(final GroupDatabase db, final String gid, final String token) {
        try {
            db.transaction(new GroupDatabase.SqlFunction<Void>() {
                @Override
                public Void apply(Connection c) throws Exception {
                    try (PreparedStatement ps = c.prepareStatement("DELETE FROM " + db.table("addon_teleports") + " WHERE group_id=? AND token=?")) {
                        ps.setString(1, gid);
                        ps.setString(2, token);
                        ps.executeUpdate();
                    }
                    return null;
                }
            });
        } catch (Throwable t) {
            plugin.getLogger().warning("撤销跨服传送令牌失败: " + t);
        }
    }

    private TeleportRoute readGroupRoute(Connection c, GroupDatabase db, String gid, String token) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT token,namespace,source_server,target_key,button_label,button_hover,created_at,expires_at FROM "
                + db.table("addon_teleports") + " WHERE group_id=? AND token=?")) {
            ps.setString(1, gid);
            ps.setString(2, token);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return new TeleportRoute(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getLong(7), rs.getLong(8));
            }
        }
    }

    public TeleportRouteResult requestTeleport(final String namespace, String token, final Player player) {
        if (!isUuid(token)) {
            return error(TeleportRouteResult.INVALID_TELEPORT_TOKEN, "传送令牌无效");
        }
        if (player == null || !player.isOnline()) {
            return error(AddonValidation.INVALID_ARGUMENT, "玩家不在线");
        }
        final String normalized = token.toLowerCase();
        final long now = System.currentTimeMillis();
        GroupService group = plugin.getGroup();
        boolean groupEnabled = group != null && group.isEnabled();
        if (!groupEnabled) {
            TeleportRoute r = localTokens.get(normalized);
            if (r == null || !r.namespace.equals(namespace)) {
                return error(TeleportRouteResult.INVALID_TELEPORT_TOKEN, "传送令牌不存在");
            }
            if (r.expiresAt <= now) {
                localTokens.remove(normalized);
                saveLocal();
                return error("EXPIRED", "传送邀请已过期");
            }
            return new TeleportRouteResult(TeleportRouteResult.LOCAL_TARGET, null, null, r);
        }
        if (!group.isActive()) {
            return error(TeleportRouteResult.DATABASE_UNAVAILABLE, "群组数据库未连接，无法处理跨服传送");
        }
        final GroupDatabase db = group.getDatabase();
        final String gid = group.getGroupId();
        final String localServer = group.getServerId();
        final String uid = player.getUniqueId().toString();
        final TeleportRouteResult[] holder = new TeleportRouteResult[1];
        try {
            db.transaction(new GroupDatabase.SqlFunction<Void>() {
                @Override
                public Void apply(Connection c) throws Exception {
                    TeleportRoute r = readGroupRoute(c, db, gid, normalized);
                    if (r == null || !r.namespace.equals(namespace)) {
                        holder[0] = error(TeleportRouteResult.INVALID_TELEPORT_TOKEN, "传送令牌不存在");
                        return null;
                    }
                    if (r.expiresAt <= now) {
                        holder[0] = error("EXPIRED", "传送邀请已过期");
                        return null;
                    }
                    if (localServer.equals(r.sourceServer)) {
                        holder[0] = new TeleportRouteResult(TeleportRouteResult.LOCAL_TARGET, null, null, r);
                        return null;
                    }
                    long ticketExpiry = Math.min(r.expiresAt, now + TICKET_MILLIS);
                    try (PreparedStatement ps = c.prepareStatement("INSERT INTO " + db.table("addon_teleport_tickets")
                            + " (token,player_uuid,group_id,namespace,source_server,target_key,button_label,button_hover,created_at,expires_at,claimed_at) VALUES (?,?,?,?,?,?,?,?,?,?,0)"
                            + " ON DUPLICATE KEY UPDATE group_id=VALUES(group_id),namespace=VALUES(namespace),source_server=VALUES(source_server),target_key=VALUES(target_key),button_label=VALUES(button_label),button_hover=VALUES(button_hover),created_at=VALUES(created_at),expires_at=VALUES(expires_at),claimed_at=0")) {
                        ps.setString(1, r.token);
                        ps.setString(2, uid);
                        ps.setString(3, gid);
                        ps.setString(4, namespace);
                        ps.setString(5, r.sourceServer);
                        ps.setString(6, r.targetKey);
                        ps.setString(7, r.buttonLabel);
                        ps.setString(8, r.buttonHover);
                        ps.setLong(9, now);
                        ps.setLong(10, ticketExpiry);
                        ps.executeUpdate();
                    }
                    holder[0] = new TeleportRouteResult(TeleportRouteResult.REDIRECT_STARTED, null, null, r);
                    return null;
                }
            });
        } catch (Throwable t) {
            plugin.getLogger().warning("创建跨服传送待办失败: " + t);
            return error(TeleportRouteResult.DATABASE_UNAVAILABLE, "跨服传送待办写入失败，请稍后重试");
        }
        TeleportRouteResult result = holder[0];
        if (result != null && TeleportRouteResult.REDIRECT_STARTED.equals(result.status)) {
            try {
                String dest = plugin.getSettings().groupBungeeServer;
                player.sendPluginMessage(plugin, "BungeeCord", ("Connect\0" + dest).getBytes(StandardCharsets.UTF_8));
            } catch (Throwable t) {
                plugin.getLogger().warning("发送 BungeeCord Connect 失败（待办已保存，可重试）: " + t);
                return new TeleportRouteResult("REDIRECT_FAILED", "REDIRECT_FAILED", "已记录传送待办，但切换子服请求发送失败，请重试", result.route);
            }
        }
        return result;
    }

    public TeleportRouteResult claimTeleport(final String namespace, Player player) {
        if (player == null || !player.isOnline()) {
            return error(AddonValidation.INVALID_ARGUMENT, "玩家不在线");
        }
        GroupService group = plugin.getGroup();
        boolean groupEnabled = group != null && group.isEnabled();
        if (!groupEnabled) {
            return new TeleportRouteResult(TeleportRouteResult.NO_PENDING, null, "本地模式无需领取跨服待办", null);
        }
        if (!group.isActive()) {
            return error(TeleportRouteResult.DATABASE_UNAVAILABLE, "群组数据库未连接，无法领取传送待办");
        }
        final GroupDatabase db = group.getDatabase();
        final String gid = group.getGroupId();
        final String localServer = group.getServerId();
        final String uid = player.getUniqueId().toString();
        final long now = System.currentTimeMillis();
        final TeleportRouteResult[] holder = new TeleportRouteResult[1];
        try {
            db.transaction(new GroupDatabase.SqlFunction<Void>() {
                @Override
                public Void apply(Connection c) throws Exception {
                    TeleportRoute r = null;
                    try (PreparedStatement ps = c.prepareStatement("SELECT token,namespace,source_server,target_key,button_label,button_hover,created_at,expires_at FROM "
                            + db.table("addon_teleport_tickets") + " WHERE player_uuid=? AND group_id=? AND namespace=? AND source_server=? AND claimed_at=0 AND expires_at>? ORDER BY created_at DESC LIMIT 1 FOR UPDATE")) {
                        ps.setString(1, uid);
                        ps.setString(2, gid);
                        ps.setString(3, namespace);
                        ps.setString(4, localServer);
                        ps.setLong(5, now);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                r = new TeleportRoute(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                                        rs.getString(5), rs.getString(6), rs.getLong(7), rs.getLong(8));
                            }
                        }
                    }
                    if (r == null) {
                        holder[0] = new TeleportRouteResult(TeleportRouteResult.NO_PENDING, null, "没有待领取的传送票", null);
                        return null;
                    }
                    try (PreparedStatement upd = c.prepareStatement("UPDATE " + db.table("addon_teleport_tickets") + " SET claimed_at=? WHERE token=? AND player_uuid=? AND claimed_at=0")) {
                        upd.setLong(1, now);
                        upd.setString(2, r.token);
                        upd.setString(3, uid);
                        if (upd.executeUpdate() != 1) {
                            holder[0] = new TeleportRouteResult(TeleportRouteResult.NO_PENDING, null, "没有待领取的传送票", null);
                            return null;
                        }
                    }
                    holder[0] = new TeleportRouteResult(TeleportRouteResult.LOCAL_TARGET, null, null, r);
                    return null;
                }
            });
        } catch (Throwable t) {
            plugin.getLogger().warning("领取跨服传送待办失败: " + t);
            return error(TeleportRouteResult.DATABASE_UNAVAILABLE, "领取传送待办失败，请稍后重试");
        }
        return holder[0];
    }

    public void tick(long now) {
        if (now - lastCleanup < 20000L) {
            return;
        }
        lastCleanup = now;
        boolean changed = false;
        java.util.Iterator<Map.Entry<String, TeleportRoute>> it = localTokens.entrySet().iterator();
        while (it.hasNext()) {
            if (it.next().getValue().expiresAt + EXPIRED_TOKEN_RETENTION_MILLIS <= now) {
                it.remove();
                changed = true;
            }
        }
        if (changed) {
            saveLocal();
        }
        GroupService group = plugin.getGroup();
        if (group != null && group.isEnabled() && group.isActive()) {
            final GroupDatabase db = group.getDatabase();
            final String gid = group.getGroupId();
            try {
                db.transaction(new GroupDatabase.SqlFunction<Void>() {
                    @Override
                    public Void apply(Connection c) throws Exception {
                        try (PreparedStatement a = c.prepareStatement("DELETE FROM " + db.table("addon_teleports") + " WHERE group_id=? AND expires_at<=?");
                             PreparedStatement b = c.prepareStatement("DELETE FROM " + db.table("addon_teleport_tickets") + " WHERE group_id=? AND expires_at<=?")) {
                            a.setString(1, gid);
                            a.setLong(2, now - EXPIRED_TOKEN_RETENTION_MILLIS);
                            a.executeUpdate();
                            b.setString(1, gid);
                            b.setLong(2, now);
                            b.executeUpdate();
                        }
                        return null;
                    }
                });
            } catch (Throwable t) {
                plugin.getLogger().warning("清理过期传送令牌/待办失败: " + t);
            }
        }
    }
}
