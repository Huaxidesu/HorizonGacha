package dev.dsmnh.horizon.gacha.service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.GameData;
import dev.dsmnh.horizon.gacha.data.GiftPacket;
import dev.dsmnh.horizon.gacha.group.GroupDatabase;
import dev.dsmnh.horizon.gacha.util.ItemCodec;
import dev.dsmnh.horizon.gacha.util.ItemText;
import dev.dsmnh.horizon.gacha.util.Messages;

/** 指定红包：把物品定向发送给一名玩家；支持群组跨服与离线待发补发。 */
public final class GiftService {

    public static final class Recipient {
        public final String id;
        public final String name;
        public final String server;

        public Recipient(String id, String name, String server) {
            this.id = id;
            this.name = name;
            this.server = server == null ? "" : server;
        }
    }

    private final HorizonGachaPlugin plugin;
    private final Map<String, Long> lastSent = new HashMap<String, Long>();
    private long lastPoll;

    public GiftService(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isEnabled() {
        return plugin.getSettings().giftEnabled;
    }

    private boolean groupActive() {
        return plugin.getSettings().groupEnabled && plugin.getGroup() != null && plugin.getGroup().isActive();
    }

    private Messages msg() {
        return plugin.getMessages();
    }

    public void sendGuide(Player player) {
        Messages m = msg();
        player.sendMessage(m.get("gift.guide.header"));
        for (String line : m.list("gift.guide.lines")) {
            player.sendMessage(line);
        }
    }

    public List<Recipient> onlineRecipients(Player viewer) {
        Map<String, Recipient> map = new LinkedHashMap<String, Recipient>();
        if (groupActive()) {
            try {
                final List<Recipient> rows = plugin.getGroup().getDatabase().query(new GroupDatabase.SqlFunction<List<Recipient>>() {
                    @Override
                    public List<Recipient> apply(Connection c) throws Exception {
                        List<Recipient> out = new ArrayList<Recipient>();
                        try (PreparedStatement ps = c.prepareStatement("SELECT player_uuid,player_name,server_id FROM " + plugin.getGroup().getDatabase().table("presence") + " WHERE group_id=? ORDER BY player_name ASC")) {
                            ps.setString(1, plugin.getGroup().getGroupId());
                            try (ResultSet rs = ps.executeQuery()) {
                                while (rs.next()) {
                                    out.add(new Recipient(rs.getString(1), rs.getString(2), rs.getString(3)));
                                }
                            }
                        }
                        return out;
                    }
                });
                for (Recipient r : rows) {
                    if (r.id != null && r.name != null) {
                        map.put(r.id, r);
                    }
                }
            } catch (Throwable t) {
                plugin.getLogger().warning("读取群组在线玩家失败: " + t);
            }
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            map.put(p.getUniqueId().toString(), new Recipient(p.getUniqueId().toString(), p.getName(),
                    groupActive() ? plugin.getGroup().getServerId() : "local"));
        }
        if (viewer != null) {
            map.remove(viewer.getUniqueId().toString());
        }
        List<Recipient> out = new ArrayList<Recipient>(map.values());
        Collections.sort(out, new Comparator<Recipient>() {
            @Override
            public int compare(Recipient a, Recipient b) {
                String na = a.name == null ? "" : a.name.toLowerCase(Locale.ROOT);
                String nb = b.name == null ? "" : b.name.toLowerCase(Locale.ROOT);
                return na.compareTo(nb);
            }
        });
        return out;
    }

    /** 解析收件人：本地在线 → 群组在线表 → 曾在本服上线的离线玩家。 */
    public Recipient resolveTarget(Player sender, String rawName) {
        if (rawName == null) {
            return null;
        }
        final String name = rawName.trim();
        if (name.isEmpty()) {
            return null;
        }
        Player local = Bukkit.getPlayerExact(name);
        if (local != null) {
            return new Recipient(local.getUniqueId().toString(), local.getName(), groupActive() ? plugin.getGroup().getServerId() : "local");
        }
        if (groupActive()) {
            try {
                Recipient online = plugin.getGroup().getDatabase().query(new GroupDatabase.SqlFunction<Recipient>() {
                    @Override
                    public Recipient apply(Connection c) throws Exception {
                        try (PreparedStatement ps = c.prepareStatement("SELECT player_uuid,player_name,server_id FROM " + plugin.getGroup().getDatabase().table("presence") + " WHERE group_id=? AND LOWER(player_name)=? ORDER BY updated_at DESC LIMIT 1")) {
                            ps.setString(1, plugin.getGroup().getGroupId());
                            ps.setString(2, name.toLowerCase(Locale.ROOT));
                            try (ResultSet rs = ps.executeQuery()) {
                                if (rs.next()) {
                                    return new Recipient(rs.getString(1), rs.getString(2), rs.getString(3));
                                }
                            }
                        }
                        return null;
                    }
                });
                if (online != null) {
                    return online;
                }
                Recipient known = plugin.getGroup().getDatabase().query(new GroupDatabase.SqlFunction<Recipient>() {
                    @Override
                    public Recipient apply(Connection c) throws Exception {
                        try (PreparedStatement ps = c.prepareStatement("SELECT player_uuid,player_name,server_id FROM " + plugin.getGroup().getDatabase().table("known_players") + " WHERE group_id=? AND LOWER(player_name)=? ORDER BY last_seen DESC LIMIT 1")) {
                            ps.setString(1, plugin.getGroup().getGroupId());
                            ps.setString(2, name.toLowerCase(Locale.ROOT));
                            try (ResultSet rs = ps.executeQuery()) {
                                if (rs.next()) {
                                    return new Recipient(rs.getString(1), rs.getString(2), "");
                                }
                            }
                        }
                        return null;
                    }
                });
                if (known != null) {
                    return known;
                }
            } catch (Throwable t) {
                plugin.getLogger().warning("解析群组收件人失败: " + t);
            }
        }
        try {
            OfflinePlayer off = Bukkit.getOfflinePlayer(name);
            if (off != null && off.getUniqueId() != null && (off.hasPlayedBefore() || off.isOnline())) {
                String canonical = off.getName() == null ? name : off.getName();
                return new Recipient(off.getUniqueId().toString(), canonical, "");
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private String buildSummary(List<ItemStack> items) {
        StringBuilder sb = new StringBuilder();
        int shown = Math.min(5, items.size());
        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                sb.append(" · ");
            }
            sb.append(ItemText.describe(items.get(i)));
        }
        if (items.size() > shown) {
            sb.append(" 等 ").append(items.size() - shown).append(" 格");
        }
        return sb.toString();
    }

    private static int units(List<ItemStack> items) {
        int n = 0;
        for (ItemStack s : items) {
            if (s != null) {
                n += s.getAmount();
            }
        }
        return n;
    }

    private static String encodeItems(List<ItemStack> items) {
        StringBuilder sb = new StringBuilder();
        for (ItemStack s : items) {
            if (s != null && s.getType() != Material.AIR) {
                try {
                    if (sb.length() > 0) {
                        sb.append('\n');
                    }
                    sb.append(ItemCodec.encode(s));
                } catch (Exception ex) {
                    throw new IllegalStateException("物品编码失败", ex);
                }
            }
        }
        return sb.toString();
    }

    private static List<ItemStack> decodeItems(String text) {
        List<ItemStack> out = new ArrayList<ItemStack>();
        if (text == null || text.isEmpty()) {
            return out;
        }
        for (String line : text.split("\n")) {
            String enc = line.trim();
            if (enc.isEmpty()) {
                continue;
            }
            try {
                ItemStack stack = ItemCodec.decode(enc);
                if (stack != null) {
                    out.add(stack);
                }
            } catch (Exception ignored) {
            }
        }
        return out;
    }

    public boolean isOnlineAnywhere(Recipient target) {
        try {
            Player p = Bukkit.getPlayer(UUID.fromString(target.id));
            if (p != null && p.isOnline()) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        if (groupActive()) {
            try {
                return plugin.getGroup().getDatabase().query(new GroupDatabase.SqlFunction<Boolean>() {
                    @Override
                    public Boolean apply(Connection c) throws Exception {
                        try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM " + plugin.getGroup().getDatabase().table("presence") + " WHERE group_id=? AND player_uuid=?")) {
                            ps.setString(1, plugin.getGroup().getGroupId());
                            ps.setString(2, target.id);
                            try (ResultSet rs = ps.executeQuery()) {
                                return rs.next();
                            }
                        }
                    }
                });
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    /** 指令直发：发送主手整组物品。 */
    public boolean sendHeld(Player sender, String targetName) {
        Messages m = msg();
        if (!isEnabled()) {
            sender.sendMessage(m.get("gift.disabled"));
            return false;
        }
        ItemStack hand = sender.getItemInHand();
        if (hand == null || hand.getType() == Material.AIR || hand.getAmount() <= 0) {
            sender.sendMessage(m.get("gift.empty_hand"));
            sender.sendMessage(m.get("gift.hint_guide"));
            return false;
        }
        Recipient target = resolveTarget(sender, targetName);
        if (target == null) {
            sender.sendMessage(m.get("gift.target_unknown", "target", targetName == null ? "" : targetName));
            sender.sendMessage(m.get("gift.hint_guide"));
            return false;
        }
        List<ItemStack> items = new ArrayList<ItemStack>();
        items.add(hand.clone());
        if (!sendPacket(sender, target, items)) {
            return false;
        }
        sender.setItemInHand(null);
        sender.updateInventory();
        return true;
    }

    /** GUI 发送：收件人已由界面选择，物品来自编辑区。 */
    public boolean sendFromGui(Player sender, Recipient target, List<ItemStack> rawItems) {
        if (!isEnabled()) {
            sender.sendMessage(msg().get("gift.disabled"));
            return false;
        }
        if (target == null) {
            sender.sendMessage(msg().get("gift.target_unknown", "target", ""));
            return false;
        }
        List<ItemStack> items = new ArrayList<ItemStack>();
        if (rawItems != null) {
            for (ItemStack s : rawItems) {
                if (s != null && s.getType() != Material.AIR && s.getAmount() > 0) {
                    items.add(s.clone());
                }
            }
        }
        return sendPacket(sender, target, items);
    }

    private boolean sendPacket(Player sender, Recipient target, List<ItemStack> items) {
        Messages m = msg();
        if (!isEnabled()) {
            sender.sendMessage(m.get("gift.disabled"));
            return false;
        }
        if (items.isEmpty()) {
            sender.sendMessage(m.get("gift.empty_items"));
            return false;
        }
        if (items.size() > plugin.getSettings().giftMaxStacks) {
            sender.sendMessage(m.get("gift.too_many", "max", plugin.getSettings().giftMaxStacks));
            return false;
        }
        if (target.id.equals(sender.getUniqueId().toString())) {
            sender.sendMessage(m.get("gift.self"));
            return false;
        }
        long now = System.currentTimeMillis();
        Long last = lastSent.get(sender.getUniqueId().toString());
        int cooldown = plugin.getSettings().giftCooldownSeconds;
        if (last != null && cooldown > 0) {
            long left = cooldown * 1000L - (now - last.longValue());
            if (left > 0L) {
                sender.sendMessage(m.get("gift.cooldown", "seconds", (left + 999L) / 1000L));
                return false;
            }
        }
        GiftPacket packet = new GiftPacket();
        packet.senderId = sender.getUniqueId().toString();
        packet.senderName = sender.getName();
        packet.senderServer = groupActive() ? plugin.getGroup().getServerId() : "local";
        packet.targetId = target.id;
        packet.targetName = target.name;
        packet.createdAt = now;
        packet.totalStacks = items.size();
        packet.totalUnits = units(items);
        packet.summary = buildSummary(items);
        packet.items = new ArrayList<ItemStack>(items);
        boolean online = isOnlineAnywhere(target);
        try {
            if (groupActive()) {
                queueGroup(packet);
            } else {
                queueLocal(packet);
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("写入指定红包队列失败: " + t);
            sender.sendMessage(m.get("gift.send_failed"));
            return false;
        }
        lastSent.put(sender.getUniqueId().toString(), now);
        sender.sendMessage(m.get(online ? "gift.sent.online" : "gift.sent.offline", "target", target.name,
                "stacks", packet.totalStacks, "units", packet.totalUnits, "items", packet.summary));
        if (online) {
            try {
                Player localTarget = Bukkit.getPlayer(UUID.fromString(target.id));
                if (localTarget != null && localTarget.isOnline()) {
                    deliverPending(localTarget);
                }
            } catch (Throwable ignored) {
            }
        }
        return true;
    }

    private void queueLocal(GiftPacket packet) {
        GameData data = plugin.getData();
        packet.id = data.nextGiftId++;
        data.gifts.add(packet);
        plugin.getStore().save();
    }

    private void queueGroup(final GiftPacket packet) throws Exception {
        final GroupDatabase db = plugin.getGroup().getDatabase();
        final String groupId = plugin.getGroup().getGroupId();
        final String encoded = encodeItems(packet.items);
        db.transaction(new GroupDatabase.SqlFunction<Void>() {
            @Override
            public Void apply(Connection c) throws Exception {
                try (PreparedStatement ins = c.prepareStatement("INSERT INTO " + db.table("gifts")
                        + " (group_id,sender_uuid,sender_name,sender_server,target_uuid,target_name,items,total_stacks,total_units,summary,status,created_at) VALUES(?,?,?,?,?,?,?,?,?,?, 'pending', ?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ins.setString(1, groupId);
                    ins.setString(2, packet.senderId);
                    ins.setString(3, packet.senderName);
                    ins.setString(4, packet.senderServer);
                    ins.setString(5, packet.targetId);
                    ins.setString(6, packet.targetName);
                    ins.setString(7, encoded);
                    ins.setInt(8, packet.totalStacks);
                    ins.setInt(9, packet.totalUnits);
                    ins.setString(10, packet.summary);
                    ins.setLong(11, packet.createdAt);
                    ins.executeUpdate();
                    try (ResultSet keys = ins.getGeneratedKeys()) {
                        if (keys.next()) {
                            packet.id = keys.getLong(1);
                        }
                    }
                }
                return null;
            }
        });
    }

    public void tick(long now) {
        if (!groupActive()) {
            return;
        }
        if (now - lastPoll < 1000L) {
            return;
        }
        lastPoll = now;
        try {
            pollGroup();
        } catch (Throwable t) {
            plugin.getLogger().warning("群组指定红包巡检失败: " + t);
        }
    }

    private void pollGroup() throws Exception {
        final GroupDatabase db = plugin.getGroup().getDatabase();
        final String groupId = plugin.getGroup().getGroupId();
        final List<GiftPacket> rows = db.query(new GroupDatabase.SqlFunction<List<GiftPacket>>() {
            @Override
            public List<GiftPacket> apply(Connection c) throws Exception {
                List<GiftPacket> out = new ArrayList<GiftPacket>();
                try (PreparedStatement ps = c.prepareStatement("SELECT g.id,g.sender_uuid,g.sender_name,g.sender_server,g.target_uuid,g.target_name,g.items,g.total_stacks,g.total_units,g.summary,g.status,g.created_at FROM " + db.table("gifts") + " g JOIN " + db.table("presence") + " p ON p.group_id=g.group_id AND p.player_uuid=g.target_uuid WHERE g.group_id=? AND g.status='pending' AND p.server_id=? ORDER BY g.id ASC LIMIT 200")) {
                    ps.setString(1, groupId);
                    ps.setString(2, plugin.getGroup().getServerId());
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            out.add(readGift(rs, true));
                        }
                    }
                }
                return out;
            }
        });
        for (GiftPacket g : rows) {
            Player p = null;
            try {
                p = Bukkit.getPlayer(UUID.fromString(g.targetId));
            } catch (Throwable ignored) {
            }
            if (p != null && p.isOnline()) {
                tryDeliverGroup(g, p);
            }
        }
    }

    private static GiftPacket readGift(ResultSet rs, boolean withItems) throws Exception {
        GiftPacket g = new GiftPacket();
        g.id = rs.getLong("id");
        g.senderId = rs.getString("sender_uuid");
        g.senderName = rs.getString("sender_name");
        g.senderServer = rs.getString("sender_server");
        g.targetId = rs.getString("target_uuid");
        g.targetName = rs.getString("target_name");
        g.totalStacks = rs.getInt("total_stacks");
        g.totalUnits = rs.getInt("total_units");
        g.summary = rs.getString("summary");
        g.status = rs.getString("status");
        g.createdAt = rs.getLong("created_at");
        if (withItems) {
            g.items = decodeItems(rs.getString("items"));
        }
        return g;
    }

    private void tryDeliverGroup(final GiftPacket g, final Player player) {
        if (!plugin.isPendingDeliveryReady(player)) {
            return;
        }
        final GroupDatabase db = plugin.getGroup().getDatabase();
        try {
            final boolean[] won = new boolean[] { false };
            db.transaction(new GroupDatabase.SqlFunction<Void>() {
                @Override
                public Void apply(Connection c) throws Exception {
                    try (PreparedStatement upd = c.prepareStatement("UPDATE " + db.table("gifts") + " SET status='delivered', delivered_at=?, delivered_by=? WHERE group_id=? AND id=? AND status='pending'")) {
                        upd.setLong(1, System.currentTimeMillis());
                        upd.setString(2, plugin.getGroup().getServerId());
                        upd.setString(3, plugin.getGroup().getGroupId());
                        upd.setLong(4, g.id);
                        won[0] = upd.executeUpdate() == 1;
                    }
                    return null;
                }
            });
            if (!won[0]) {
                return;
            }
            deliverItems(player, g);
        } catch (Throwable t) {
            plugin.getLogger().warning("投递群组指定红包 #" + g.id + " 失败: " + t);
        }
    }

    public void deliverPending(Player player) {
        if (player == null || !player.isOnline() || !plugin.isPendingDeliveryReady(player)) {
            return;
        }
        try {
            if (groupActive()) {
                final GroupDatabase db = plugin.getGroup().getDatabase();
                final String groupId = plugin.getGroup().getGroupId();
                final String uid = player.getUniqueId().toString();
                final List<GiftPacket> rows = db.query(new GroupDatabase.SqlFunction<List<GiftPacket>>() {
                    @Override
                    public List<GiftPacket> apply(Connection c) throws Exception {
                        List<GiftPacket> out = new ArrayList<GiftPacket>();
                        try (PreparedStatement ps = c.prepareStatement("SELECT id,sender_uuid,sender_name,sender_server,target_uuid,target_name,items,total_stacks,total_units,summary,status,created_at FROM " + db.table("gifts") + " WHERE group_id=? AND status='pending' AND target_uuid=? ORDER BY id ASC LIMIT 200")) {
                            ps.setString(1, groupId);
                            ps.setString(2, uid);
                            try (ResultSet rs = ps.executeQuery()) {
                                while (rs.next()) {
                                    out.add(readGift(rs, true));
                                }
                            }
                        }
                        return out;
                    }
                });
                for (GiftPacket g : rows) {
                    tryDeliverGroup(g, player);
                }
                return;
            }
            GameData data = plugin.getData();
            List<GiftPacket> pending = new ArrayList<GiftPacket>();
            for (GiftPacket g : data.gifts) {
                if (g.isPending() && g.targetId.equals(player.getUniqueId().toString())) {
                    pending.add(g);
                }
            }
            for (GiftPacket g : pending) {
                List<ItemStack> items = new ArrayList<ItemStack>(g.items);
                g.status = GiftPacket.STATUS_DELIVERED;
                g.deliveredAt = System.currentTimeMillis();
                g.deliveredBy = "local";
                g.items = new ArrayList<ItemStack>();
                plugin.getStore().save();
                deliverItems(player, g, items);
            }
            trimLocalHistory();
        } catch (Throwable t) {
            plugin.getLogger().warning("补发指定红包失败: " + t);
        }
    }

    private void trimLocalHistory() {
        GameData data = plugin.getData();
        int keep = plugin.getSettings().giftHistoryKeep;
        int delivered = 0;
        List<GiftPacket> remove = new ArrayList<GiftPacket>();
        for (int i = data.gifts.size() - 1; i >= 0; i--) {
            GiftPacket g = data.gifts.get(i);
            if (!g.isPending()) {
                delivered++;
                if (delivered > keep) {
                    remove.add(g);
                }
            }
        }
        if (!remove.isEmpty()) {
            data.gifts.removeAll(remove);
            plugin.getStore().save();
        }
    }

    private void deliverItems(Player player, GiftPacket g) {
        deliverItems(player, g, g.items);
    }

    private void deliverItems(Player player, GiftPacket g, List<ItemStack> items) {
        if (items == null) {
            items = new ArrayList<ItemStack>();
        }
        for (ItemStack stack : items) {
            if (stack != null) {
                plugin.getPoolItems().giveItem(player, stack);
            }
        }
        player.sendMessage(msg().get("gift.received", "sender", g.senderName == null ? "" : g.senderName,
                "stacks", g.totalStacks, "units", g.totalUnits, "items", g.summary == null ? "" : g.summary));
    }
}
