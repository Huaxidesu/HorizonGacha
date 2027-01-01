package dev.dsmnh.horizon.gacha.service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.api.BossBarColor;
import dev.dsmnh.horizon.gacha.api.BossBarListener;
import dev.dsmnh.horizon.gacha.api.BossBarQueryResult;
import dev.dsmnh.horizon.gacha.api.BossBarReceipt;
import dev.dsmnh.horizon.gacha.api.BossBarState;
import dev.dsmnh.horizon.gacha.group.GroupDatabase;
import dev.dsmnh.horizon.gacha.group.GroupService;

/** v2 跨服血条快照总线：所有权/修订/TTL 由 Gacha 维护，客户端血条渲染由 Mob 完成。 */
public final class BossBarService {
    private final HorizonGachaPlugin plugin;
    private final Map<String, LocalBar> localBars = new LinkedHashMap<String, LocalBar>();
    private final Map<String, BossBarListener> listeners = new HashMap<String, BossBarListener>();
    private final Map<String, String> lastNotified = new HashMap<String, String>();
    private long lastPoll;

    private static final class LocalBar {
        String namespace;
        BossBarState state;
    }

    public BossBarService(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
    }

    private static BossBarState copy(BossBarState s, String owner, String revision, long expiresAt) {
        return new BossBarState(s.barId, s.title, s.current, s.max, s.color, s.ttlSeconds, owner, revision, expiresAt);
    }

    private static String key(List<BossBarState> states) {
        StringBuilder sb = new StringBuilder();
        for (BossBarState s : states) {
            sb.append(s.barId).append('|').append(s.ownerServer).append('|').append(s.revision).append('|')
              .append(s.expiresAt).append('|').append(s.title).append('|').append(s.current).append('|')
              .append(s.max).append('|').append(s.color).append('\n');
        }
        return sb.toString();
    }

    public BossBarReceipt publish(String namespace, BossBarState state) {
        AddonValidation.Problem problem = AddonValidation.validateBossBar(state);
        if (problem != null) {
            return BossBarReceipt.rejected(problem.code, problem.message, state == null ? null : state.barId);
        }
        long now = System.currentTimeMillis();
        int ttl = state.ttlSeconds == 0 ? 30 : state.ttlSeconds;
        long expiresAt = now + ttl * 1000L;
        GroupService group = plugin.getGroup();
        boolean groupEnabled = group != null && group.isEnabled();
        if (!groupEnabled) {
            LocalBar existing = localBars.get(state.barId);
            if (existing != null && existing.state.expiresAt > now && !existing.namespace.equals(namespace)) {
                return BossBarReceipt.rejected(AddonValidation.BAR_NOT_OWNED, "该 barId 已被其它会话拥有", state.barId);
            }
            long rev = existing != null && existing.state.expiresAt > now ? parseRev(existing.state.revision) + 1L : 1L;
            String owner = plugin.getSettings().serverId;
            LocalBar lb = new LocalBar();
            lb.namespace = namespace;
            lb.state = new BossBarState(state.barId, state.title, state.current, state.max, state.color, ttl, owner, String.valueOf(rev), expiresAt);
            localBars.put(state.barId, lb);
            notifyLocal(namespace, now);
            return new BossBarReceipt(true, null, null, state.barId, String.valueOf(rev), expiresAt);
        }
        if (!group.isActive()) {
            return BossBarReceipt.rejected(AddonValidation.DATABASE_UNAVAILABLE, "群组数据库未连接，无法发布血条状态", state.barId);
        }
        final GroupDatabase db = group.getDatabase();
        final String gid = group.getGroupId();
        final String owner = group.getServerId();
        final String[] error = new String[2];
        final long[] outRev = new long[1];
        try {
            db.transaction(new GroupDatabase.SqlFunction<Void>() {
                @Override
                public Void apply(Connection c) throws Exception {
                    long rev = 1L;
                    try (PreparedStatement ps = c.prepareStatement("SELECT namespace,owner_server,revision,expires_at FROM " + db.table("addon_bossbars") + " WHERE group_id=? AND bar_id=? FOR UPDATE")) {
                        ps.setString(1, gid);
                        ps.setString(2, state.barId);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                boolean live = rs.getLong(4) > now;
                                if (live && (!namespace.equals(rs.getString(1)) || !owner.equals(rs.getString(2)))) {
                                    error[0] = AddonValidation.BAR_NOT_OWNED;
                                    error[1] = "该 barId 由其它节点或会话拥有";
                                    return null;
                                }
                                rev = (live && owner.equals(rs.getString(2)) ? rs.getLong(3) : 0L) + 1L;
                            }
                        }
                    }
                    outRev[0] = rev;
                    try (PreparedStatement up = c.prepareStatement("INSERT INTO " + db.table("addon_bossbars")
                            + " (group_id,bar_id,namespace,owner_server,title,current_value,max_value,color,revision,ttl_seconds,expires_at,updated_at) VALUES (?,?,?,?,?,?,?,?,?,?,?,?)"
                            + " ON DUPLICATE KEY UPDATE namespace=VALUES(namespace),owner_server=VALUES(owner_server),title=VALUES(title),current_value=VALUES(current_value),max_value=VALUES(max_value),color=VALUES(color),revision=VALUES(revision),ttl_seconds=VALUES(ttl_seconds),expires_at=VALUES(expires_at),updated_at=VALUES(updated_at)")) {
                        up.setString(1, gid);
                        up.setString(2, state.barId);
                        up.setString(3, namespace);
                        up.setString(4, owner);
                        up.setString(5, state.title);
                        up.setDouble(6, state.current);
                        up.setDouble(7, state.max);
                        up.setString(8, state.color.name());
                        up.setLong(9, rev);
                        up.setInt(10, ttl);
                        up.setLong(11, expiresAt);
                        up.setLong(12, now);
                        up.executeUpdate();
                    }
                    return null;
                }
            });
        } catch (Throwable t) {
            plugin.getLogger().warning("发布跨服血条失败: " + t);
            return BossBarReceipt.rejected(AddonValidation.DATABASE_UNAVAILABLE, "血条状态写入数据库失败", state.barId);
        }
        if (error[0] != null) {
            return BossBarReceipt.rejected(error[0], error[1], state.barId);
        }
        refreshGroup(now, false);
        return new BossBarReceipt(true, null, null, state.barId, String.valueOf(outRev[0]), expiresAt);
    }

    public BossBarReceipt remove(String namespace, String barId) {
        if (barId == null || barId.isEmpty() || barId.length() > 128) {
            return BossBarReceipt.rejected(AddonValidation.INVALID_ARGUMENT, "barId 非法", barId);
        }
        long now = System.currentTimeMillis();
        GroupService group = plugin.getGroup();
        boolean groupEnabled = group != null && group.isEnabled();
        if (!groupEnabled) {
            LocalBar existing = localBars.get(barId);
            if (existing == null) {
                return new BossBarReceipt(true, null, null, barId, null, 0L);
            }
            if (existing.state.expiresAt > now && !existing.namespace.equals(namespace)) {
                return BossBarReceipt.rejected(AddonValidation.BAR_NOT_OWNED, "只能移除本会话拥有的血条", barId);
            }
            localBars.remove(barId);
            notifyLocal(namespace, now);
            return new BossBarReceipt(true, null, null, barId, existing.state.revision, 0L);
        }
        if (!group.isActive()) {
            return BossBarReceipt.rejected(AddonValidation.DATABASE_UNAVAILABLE, "群组数据库未连接，无法移除血条状态", barId);
        }
        final GroupDatabase db = group.getDatabase();
        final String gid = group.getGroupId();
        final String owner = group.getServerId();
        final String[] error = new String[2];
        try {
            db.transaction(new GroupDatabase.SqlFunction<Void>() {
                @Override
                public Void apply(Connection c) throws Exception {
                    boolean exists = false;
                    try (PreparedStatement ps = c.prepareStatement("SELECT namespace,owner_server,expires_at FROM " + db.table("addon_bossbars") + " WHERE group_id=? AND bar_id=? FOR UPDATE")) {
                        ps.setString(1, gid);
                        ps.setString(2, barId);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                exists = true;
                                boolean live = rs.getLong(3) > now;
                                if (live && (!namespace.equals(rs.getString(1)) || !owner.equals(rs.getString(2)))) {
                                    error[0] = AddonValidation.BAR_NOT_OWNED;
                                    error[1] = "只能移除本节点本会话拥有的血条";
                                }
                            }
                        }
                    }
                    if (error[0] != null) {
                        return null;
                    }
                    if (exists) {
                        try (PreparedStatement del = c.prepareStatement("DELETE FROM " + db.table("addon_bossbars") + " WHERE group_id=? AND bar_id=?")) {
                            del.setString(1, gid);
                            del.setString(2, barId);
                            del.executeUpdate();
                        }
                    }
                    return null;
                }
            });
        } catch (Throwable t) {
            plugin.getLogger().warning("移除跨服血条失败: " + t);
            return BossBarReceipt.rejected(AddonValidation.DATABASE_UNAVAILABLE, "血条状态删除失败", barId);
        }
        if (error[0] != null) {
            return BossBarReceipt.rejected(error[0], error[1], barId);
        }
        refreshGroup(now, false);
        return new BossBarReceipt(true, null, null, barId, null, 0L);
    }

    public BossBarQueryResult get(String namespace) {
        long now = System.currentTimeMillis();
        GroupService group = plugin.getGroup();
        boolean groupEnabled = group != null && group.isEnabled();
        if (!groupEnabled) {
            List<BossBarState> states = new ArrayList<BossBarState>();
            for (LocalBar lb : localBars.values()) {
                if (lb.namespace.equals(namespace) && lb.state.expiresAt > now) {
                    states.add(lb.state);
                }
            }
            return new BossBarQueryResult(true, null, null, states);
        }
        if (!group.isActive()) {
            return new BossBarQueryResult(false, AddonValidation.DATABASE_UNAVAILABLE, "群组数据库未连接，无法读取血条状态", null);
        }
        try {
            return new BossBarQueryResult(true, null, null, readGroupActive(group.getDatabase(), group.getGroupId(), namespace, now));
        } catch (Throwable t) {
            plugin.getLogger().warning("读取跨服血条失败: " + t);
            return new BossBarQueryResult(false, AddonValidation.DATABASE_UNAVAILABLE, "血条状态读取失败", null);
        }
    }

    private List<BossBarState> readGroupActive(final GroupDatabase db, final String gid, final String namespace, final long now) throws Exception {
        final List<BossBarState> out = new ArrayList<BossBarState>();
        db.transaction(new GroupDatabase.SqlFunction<Void>() {
            @Override
            public Void apply(Connection c) throws Exception {
                try (PreparedStatement ps = c.prepareStatement("SELECT bar_id,title,current_value,max_value,color,ttl_seconds,owner_server,revision,expires_at FROM "
                        + db.table("addon_bossbars") + " WHERE group_id=? AND namespace=? AND expires_at>? ORDER BY owner_server ASC,bar_id ASC")) {
                    ps.setString(1, gid);
                    ps.setString(2, namespace);
                    ps.setLong(3, now);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            out.add(new BossBarState(rs.getString(1), rs.getString(2), rs.getDouble(3), rs.getDouble(4),
                                    BossBarColor.valueOf(rs.getString(5)), rs.getInt(6), rs.getString(7), String.valueOf(rs.getLong(8)), rs.getLong(9)));
                        }
                    }
                }
                return null;
            }
        });
        return out;
    }

    public void setListener(String namespace, BossBarListener listener) {
        if (listener == null) {
            listeners.remove(namespace);
            lastNotified.remove(namespace);
            return;
        }
        listeners.put(namespace, listener);
        BossBarQueryResult current = get(namespace);
        if (current.ok) {
            List<BossBarState> copy = Collections.unmodifiableList(new ArrayList<BossBarState>(current.states));
            lastNotified.put(namespace, key(copy));
            safeNotify(listener, copy);
        } else {
            lastNotified.remove(namespace);
        }
    }

    public void clearListener(String namespace, BossBarListener expected) {
        if (expected != null && listeners.get(namespace) == expected) {
            listeners.remove(namespace);
            lastNotified.remove(namespace);
        }
    }

    private void notifyLocal(String namespace, long now) {
        BossBarListener l = listeners.get(namespace);
        List<BossBarState> active = new ArrayList<BossBarState>();
        for (LocalBar lb : localBars.values()) {
            if (lb.namespace.equals(namespace) && lb.state.expiresAt > now) {
                active.add(lb.state);
            }
        }
        String k = key(active);
        if (l != null && (!k.equals(lastNotified.get(namespace)))) {
            lastNotified.put(namespace, k);
            safeNotify(l, Collections.unmodifiableList(active));
        }
    }

    private static void safeNotify(BossBarListener l, List<BossBarState> states) {
        try {
            l.onBossBarsChanged(states);
        } catch (Throwable ignored) {
        }
    }

    public void tick(long now) {
        if (now - lastPoll < 1000L) {
            return;
        }
        lastPoll = now;
        GroupService group = plugin.getGroup();
        if (group != null && group.isEnabled() && group.isActive()) {
            refreshGroup(now, true);
        } else if (group == null || !group.isEnabled()) {
            boolean changed = false;
            java.util.Iterator<Map.Entry<String, LocalBar>> it = localBars.entrySet().iterator();
            List<String> touched = new ArrayList<String>();
            while (it.hasNext()) {
                Map.Entry<String, LocalBar> en = it.next();
                if (en.getValue().state.expiresAt <= now) {
                    it.remove();
                    touched.add(en.getValue().namespace);
                    changed = true;
                }
            }
            if (changed) {
                for (String ns : touched) {
                    notifyLocal(ns, now);
                }
            }
        }
    }

    /** 读取活跃快照并删除过期行；仅当某命名空间快照变化时在主线程通知其监听者。 */
    private void refreshGroup(final long now, boolean cleanup) {
        GroupService group = plugin.getGroup();
        if (group == null || !group.isActive()) {
            return;
        }
        final GroupDatabase db = group.getDatabase();
        final String gid = group.getGroupId();
        final Map<String, List<BossBarState>> byNs = new LinkedHashMap<String, List<BossBarState>>();
        try {
            db.transaction(new GroupDatabase.SqlFunction<Void>() {
                @Override
                public Void apply(Connection c) throws Exception {
                    if (cleanup) {
                        try (PreparedStatement del = c.prepareStatement("DELETE FROM " + db.table("addon_bossbars") + " WHERE group_id=? AND expires_at<=?")) {
                            del.setString(1, gid);
                            del.setLong(2, now);
                            del.executeUpdate();
                        }
                    }
                    try (PreparedStatement ps = c.prepareStatement("SELECT namespace,bar_id,title,current_value,max_value,color,ttl_seconds,owner_server,revision,expires_at FROM "
                            + db.table("addon_bossbars") + " WHERE group_id=? AND expires_at>? ORDER BY namespace ASC,owner_server ASC,bar_id ASC")) {
                        ps.setString(1, gid);
                        ps.setLong(2, now);
                        try (ResultSet rs = ps.executeQuery()) {
                            while (rs.next()) {
                                String ns = rs.getString(1);
                                List<BossBarState> list = byNs.get(ns);
                                if (list == null) {
                                    list = new ArrayList<BossBarState>();
                                    byNs.put(ns, list);
                                }
                                list.add(new BossBarState(rs.getString(2), rs.getString(3), rs.getDouble(4), rs.getDouble(5),
                                        BossBarColor.valueOf(rs.getString(6)), rs.getInt(7), rs.getString(8), String.valueOf(rs.getLong(9)), rs.getLong(10)));
                            }
                        }
                    }
                    return null;
                }
            });
        } catch (Throwable t) {
            plugin.getLogger().warning("轮询跨服血条失败: " + t);
            return;
        }
        for (Map.Entry<String, BossBarListener> en : new ArrayList<Map.Entry<String, BossBarListener>>(listeners.entrySet())) {
            String ns = en.getKey();
            List<BossBarState> list = byNs.get(ns);
            if (list == null) {
                list = new ArrayList<BossBarState>();
            }
            String k = key(list);
            if (!k.equals(lastNotified.get(ns))) {
                lastNotified.put(ns, k);
                safeNotify(en.getValue(), Collections.unmodifiableList(list));
            }
        }
    }

    private static long parseRev(String rev) {
        try {
            return Long.parseLong(rev);
        } catch (Throwable t) {
            return 0L;
        }
    }

    /** 插件停用：清除本服拥有的条并注销监听者；异常退出时由其它节点按 TTL 清理。 */
    public void shutdown() {
        listeners.clear();
        lastNotified.clear();
        localBars.clear();
        GroupService group = plugin.getGroup();
        if (group != null && group.isEnabled() && group.isActive()) {
            final GroupDatabase db = group.getDatabase();
            final String gid = group.getGroupId();
            final String owner = group.getServerId();
            try {
                db.transaction(new GroupDatabase.SqlFunction<Void>() {
                    @Override
                    public Void apply(Connection c) throws Exception {
                        try (PreparedStatement del = c.prepareStatement("DELETE FROM " + db.table("addon_bossbars") + " WHERE group_id=? AND owner_server=?")) {
                            del.setString(1, gid);
                            del.setString(2, owner);
                            del.executeUpdate();
                        }
                        return null;
                    }
                });
            } catch (Throwable t) {
                plugin.getLogger().warning("停用时清理血条状态失败（TTL 仍会使其过期）: " + t);
            }
        }
    }
}
