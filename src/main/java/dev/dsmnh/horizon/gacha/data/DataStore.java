package dev.dsmnh.horizon.gacha.data;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.model.Tier;
import dev.dsmnh.horizon.gacha.util.ItemCodec;

/** data.yml 的读写。所有保存都在主线程同步完成（数据量小）。 */
public final class DataStore {

    private final HorizonGachaPlugin plugin;
    private final File file;
    private final GameData data;

    public DataStore(HorizonGachaPlugin plugin, GameData data) {
        this.plugin = plugin;
        this.data = data;
        this.file = new File(plugin.getDataFolder(), "data.yml");
    }

    public File getFile() {
        return file;
    }

    public void load() {
        if (!file.isFile()) {
            return;
        }
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);

        data.deadline = y.getLong("gacha.deadline", 0L);
        data.enabled = y.getBoolean("gacha.enabled", false);
        data.afk = y.getBoolean("gacha.afk", false);
        data.nextDrawAt = y.getLong("gacha.next-draw-at", 0L);
        data.count = y.getInt("gacha.count", 0);
        data.last = y.getString("gacha.last", "");
        data.target = y.getString("gacha.target", "");
        data.history = new ArrayList<String>(y.getStringList("gacha.history"));

        ConfigurationSection daily = y.getConfigurationSection("gacha.daily");
        if (daily != null) {
            for (String key : daily.getKeys(false)) {
                GameData.Daily d = new GameData.Daily();
                d.date = daily.getString(key + ".date", "");
                d.used = daily.getInt(key + ".used", 0);
                data.daily.put(key, d);
            }
        }

        ConfigurationSection board = y.getConfigurationSection("gacha.board");
        if (board != null) {
            for (String key : board.getKeys(false)) {
                GameData.BoardEntry e = new GameData.BoardEntry();
                e.name = board.getString(key + ".name", "");
                e.count = board.getInt(key + ".count", 0);
                List<Integer> tiers = board.getIntegerList(key + ".tiers");
                e.tiers = new int[Tier.values().length];
                for (int i = 0; i < e.tiers.length && i < tiers.size(); i++) {
                    Integer v = tiers.get(i);
                    e.tiers[i] = v == null ? 0 : v;
                }
                e.first = board.getLong(key + ".first", 0L);
                e.last = board.getLong(key + ".last", 0L);
                data.board.put(key, e);
            }
        }

        ConfigurationSection lottery = y.getConfigurationSection("gacha.lottery");
        if (lottery != null) {
            data.lottery = new GameData.Lottery();
            data.lottery.round = lottery.getInt("round", 0);
            data.lottery.start = lottery.getLong("start", 0L);
            data.lottery.end = lottery.getLong("end", 0L);
            data.lottery.announced = lottery.getBoolean("announced", false);
            data.lottery.remindHalf = lottery.getBoolean("remind-half", false);
            data.lottery.remindTen = lottery.getBoolean("remind-ten", false);
            ConfigurationSection entered = lottery.getConfigurationSection("entered");
            if (entered != null) {
                for (String key : entered.getKeys(false)) {
                    data.lottery.entered.put(key, entered.getString(key, ""));
                }
            }
        }

        data.nextEnvelopeId = y.getLong("redpackets.next-id", 1L);
        for (Map<?, ?> raw : y.getMapList("redpackets.list")) {
            try {
                RedEnvelope env = loadEnvelope(raw);
                data.envelopes.add(env);
                if (env.id >= data.nextEnvelopeId) {
                    data.nextEnvelopeId = env.id + 1L;
                }
            } catch (Exception ex) {
                plugin.getLogger().warning("读取红包记录失败，已跳过一条: " + ex);
            }
        }

        data.nextPoolItemId = y.getLong("pool-items.next-id", 1L);
        for (Map<?, ?> raw : y.getMapList("pool-items.list")) {
            try {
                PoolItem item = loadPoolItem(raw);
                data.poolItems.add(item);
                if (item.id >= data.nextPoolItemId) {
                    data.nextPoolItemId = item.id + 1L;
                }
            } catch (Exception ex) {
                plugin.getLogger().warning("读取奖池投稿失败，已跳过一条: " + ex);
            }
        }
        for (Map<?, ?> raw : y.getMapList("pool-items.pending")) {
            try {
                GameData.PendingItem pending = new GameData.PendingItem();
                pending.playerId = asString(raw.get("player-id"), "");
                pending.playerName = asString(raw.get("player-name"), "");
                pending.note = asString(raw.get("note"), "");
                pending.item = ItemCodec.decode(asString(raw.get("item"), ""));
                if (pending.item != null) {
                    data.pendingItems.add(pending);
                }
            } catch (Exception ex) {
                plugin.getLogger().warning("读取待退投稿物品失败，已跳过一条: " + ex);
            }
        }

        data.nextLotteryAwardId = y.getLong("lottery-awards.next-id", 1L);
        for (Map<?, ?> raw : y.getMapList("lottery-awards.list")) {
            try {
                GameData.LotteryAward a = new GameData.LotteryAward();
                a.id = asLong(raw.get("id"), 0L);
                a.roundNo = (int) asLong(raw.get("round"), 0L);
                a.playerId = asString(raw.get("player-id"), "");
                a.playerName = asString(raw.get("player-name"), "");
                a.prizeType = asString(raw.get("prize-type"), "buff");
                a.buffTier = asString(raw.get("buff-tier"), "");
                a.buffId = (int) asLong(raw.get("buff-id"), 0L);
                a.amplifier = (int) asLong(raw.get("amplifier"), 0L);
                a.buffName = asString(raw.get("buff-name"), "");
                a.buffAction = asString(raw.get("buff-action"), "POTION");
                a.extra = asString(raw.get("extra"), "");
                a.createdAt = asLong(raw.get("created-at"), 0L);
                String encoded = asString(raw.get("item"), "");
                if (!encoded.isEmpty()) {
                    a.item = ItemCodec.decode(encoded);
                }
                if ((a.prizeType.equals("item") || a.prizeType.equals("special_item")) && a.item == null) {
                    plugin.getLogger().warning("读取大乐透待发奖励 #" + a.id + " 失败：物品数据无法还原");
                    continue;
                }
                data.lotteryAwards.add(a);
                if (a.id >= data.nextLotteryAwardId) {
                    data.nextLotteryAwardId = a.id + 1L;
                }
            } catch (Exception ex) {
                plugin.getLogger().warning("读取大乐透待发奖励失败，已跳过一条: " + ex);
            }
        }

        data.lotterySpecialThreshold = y.getInt("special-prize.threshold", 0);
        data.nextSpecialItemId = y.getLong("special-prize.next-id", 1L);
        for (Map<?, ?> raw : y.getMapList("special-prize.items")) {
            try {
                SpecialItem s = new SpecialItem();
                s.id = asLong(raw.get("id"), 0L);
                s.donorId = asString(raw.get("donor-id"), "");
                s.donorName = asString(raw.get("donor-name"), "");
                s.createdAt = asLong(raw.get("created-at"), 0L);
                String encoded = asString(raw.get("item"), "");
                if (encoded.isEmpty()) {
                    throw new IllegalArgumentException("缺少物品数据");
                }
                s.item = ItemCodec.decode(encoded);
                if (s.item == null) {
                    throw new IllegalArgumentException("物品数据无法还原");
                }
                data.specialItems.add(s);
                if (s.id >= data.nextSpecialItemId) {
                    data.nextSpecialItemId = s.id + 1L;
                }
            } catch (Exception ex) {
                plugin.getLogger().warning("读取天选之人奖项物品失败，已跳过一条: " + ex);
            }
        }

        data.nextGiftId = y.getLong("gift-packets.next-id", 1L);
        for (Map<?, ?> raw : y.getMapList("gift-packets.list")) {
            try {
                GiftPacket g = new GiftPacket();
                g.id = asLong(raw.get("id"), 0L);
                g.senderId = asString(raw.get("sender-id"), "");
                g.senderName = asString(raw.get("sender-name"), "");
                g.senderServer = asString(raw.get("sender-server"), "");
                g.targetId = asString(raw.get("target-id"), "");
                g.targetName = asString(raw.get("target-name"), "");
                g.createdAt = asLong(raw.get("created-at"), 0L);
                g.totalStacks = (int) asLong(raw.get("total-stacks"), 0L);
                g.totalUnits = (int) asLong(raw.get("total-units"), 0L);
                g.summary = asString(raw.get("summary"), "");
                g.status = asString(raw.get("status"), GiftPacket.STATUS_PENDING);
                g.deliveredAt = asLong(raw.get("delivered-at"), 0L);
                g.deliveredBy = asString(raw.get("delivered-by"), "");
                Object rawItems = raw.get("items");
                if (rawItems instanceof List) {
                    for (Object o : (List<?>) rawItems) {
                        String enc = String.valueOf(o);
                        ItemStack stack = ItemCodec.decode(enc);
                        if (stack != null) {
                            g.items.add(stack);
                        }
                    }
                }
                data.gifts.add(g);
                if (g.id >= data.nextGiftId) {
                    data.nextGiftId = g.id + 1L;
                }
            } catch (Exception ex) {
                plugin.getLogger().warning("读取指定红包记录失败，已跳过一条: " + ex);
            }
        }
        loadAddonState(y);
    }

    private PoolItem loadPoolItem(Map<?, ?> m) throws Exception {
        PoolItem item = new PoolItem();
        item.id = asLong(m.get("id"), 0L);
        item.channel = asString(m.get("channel"), PoolItem.CHANNEL_GACHA);
        item.donorId = asString(m.get("donor-id"), "");
        item.donorName = asString(m.get("donor-name"), "");
        item.tier = Tier.valueOf(asString(m.get("tier"), "E"));
        item.createdAt = asLong(m.get("created-at"), 0L);
        item.guaranteed = asBool(m.get("guaranteed"), false);
        String encoded = asString(m.get("item"), "");
        if (encoded.isEmpty()) {
            throw new IllegalArgumentException("缺少物品数据");
        }
        item.item = ItemCodec.decode(encoded);
        if (item.item == null) {
            throw new IllegalArgumentException("物品数据无法还原");
        }
        return item;
    }

    private RedEnvelope loadEnvelope(Map<?, ?> m) {
        RedEnvelope env = new RedEnvelope();
        env.id = asLong(m.get("id"), 0L);
        env.creatorId = asString(m.get("creator-id"), "");
        env.creatorName = asString(m.get("creator-name"), "");
        env.createdAt = asLong(m.get("created-at"), 0L);
        env.expiresAt = asLong(m.get("expires-at"), 0L);
        env.lucky = asBool(m.get("lucky"), true);
        env.closed = asBool(m.get("closed"), false);
        env.closeReason = asString(m.get("close-reason"), "");
        env.refunded = asBool(m.get("refunded"), false);
        env.refundedAt = asLong(m.get("refunded-at"), 0L);
        env.totalUnits = (int) asLong(m.get("total-units"), 0L);
        env.sourceSlots = (int) asLong(m.get("source-slots"), 0L);
        Object typeRaw = m.get("source-type-keys");
        if (typeRaw instanceof List) {
            for (Object one : (List<?>) typeRaw) {
                env.sourceTypeKeys.add(String.valueOf(one));
            }
        }

        Object sharesRaw = m.get("shares");
        if (sharesRaw instanceof List) {
            for (Object shareObj : (List<?>) sharesRaw) {
                if (!(shareObj instanceof Map)) {
                    continue;
                }
                Map<?, ?> sm = (Map<?, ?>) shareObj;
                RedEnvelope.Share share = new RedEnvelope.Share();
                share.claimedBy = asString(sm.get("claimed-by"), "");
                share.claimedName = asString(sm.get("claimed-name"), "");
                share.claimedAt = asLong(sm.get("claimed-at"), 0L);
                share.summary = asString(sm.get("summary"), "");
                share.refunded = asBool(sm.get("refunded"), false);
                Object itemsRaw = sm.get("items");
                if (itemsRaw instanceof List) {
                    List<ItemStack> items = new ArrayList<ItemStack>();
                    for (Object itemRaw : (List<?>) itemsRaw) {
                        try {
                            ItemStack stack = ItemCodec.decode(String.valueOf(itemRaw));
                            if (stack != null) {
                                items.add(stack);
                            }
                        } catch (Exception ex) {
                            plugin.getLogger().warning("红包 #" + env.id + " 的物品读取失败: " + ex);
                        }
                    }
                    share.items = items;
                }
                env.shares.add(share);
            }
        }
        return env;
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("gacha.deadline", data.deadline);
        y.set("gacha.enabled", data.enabled);
        y.set("gacha.afk", data.afk);
        y.set("gacha.next-draw-at", data.nextDrawAt);
        y.set("gacha.count", data.count);
        y.set("gacha.last", data.last);
        y.set("gacha.target", data.target);
        y.set("gacha.history", new ArrayList<String>(data.history));

        for (Map.Entry<String, GameData.Daily> entry : data.daily.entrySet()) {
            String p = "gacha.daily." + entry.getKey();
            y.set(p + ".date", entry.getValue().date);
            y.set(p + ".used", entry.getValue().used);
        }
        for (Map.Entry<String, GameData.BoardEntry> entry : data.board.entrySet()) {
            GameData.BoardEntry e = entry.getValue();
            String p = "gacha.board." + entry.getKey();
            y.set(p + ".name", e.name);
            y.set(p + ".count", e.count);
            List<Integer> tiers = new ArrayList<Integer>();
            for (int v : e.tiers) {
                tiers.add(v);
            }
            y.set(p + ".tiers", tiers);
            y.set(p + ".first", e.first);
            y.set(p + ".last", e.last);
        }

        y.set("gacha.lottery.round", data.lottery.round);
        y.set("gacha.lottery.start", data.lottery.start);
        y.set("gacha.lottery.end", data.lottery.end);
        y.set("gacha.lottery.announced", data.lottery.announced);
        y.set("gacha.lottery.remind-half", data.lottery.remindHalf);
        y.set("gacha.lottery.remind-ten", data.lottery.remindTen);
        for (Map.Entry<String, String> entry : data.lottery.entered.entrySet()) {
            y.set("gacha.lottery.entered." + entry.getKey(), entry.getValue());
        }

        y.set("redpackets.next-id", data.nextEnvelopeId);
        List<Map<String, Object>> envelopes = new ArrayList<Map<String, Object>>();
        for (RedEnvelope env : data.envelopes) {
            envelopes.add(storeEnvelope(env));
        }
        y.set("redpackets.list", envelopes);

        y.set("pool-items.next-id", data.nextPoolItemId);
        List<Map<String, Object>> poolList = new ArrayList<Map<String, Object>>();
        for (PoolItem item : data.poolItems) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("id", item.id);
            m.put("channel", item.channel);
            m.put("donor-id", item.donorId);
            m.put("donor-name", item.donorName);
            m.put("tier", item.tier.name());
            m.put("created-at", item.createdAt);
            m.put("guaranteed", item.guaranteed);
            m.put("total-units", item.totalUnits());
            try {
                m.put("item", ItemCodec.encode(item.item));
                poolList.add(m);
            } catch (Exception ex) {
                plugin.getLogger().severe("奖池投稿 #" + item.id + " 的物品序列化失败: " + ex);
            }
        }
        y.set("pool-items.list", poolList);
        List<Map<String, Object>> pendingList = new ArrayList<Map<String, Object>>();
        for (GameData.PendingItem pending : data.pendingItems) {
            try {
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("player-id", pending.playerId);
                m.put("player-name", pending.playerName);
                m.put("note", pending.note);
                m.put("item", ItemCodec.encode(pending.item));
                pendingList.add(m);
            } catch (Exception ex) {
                plugin.getLogger().severe("待退投稿物品序列化失败: " + ex);
            }
        }
        y.set("pool-items.pending", pendingList);

        y.set("lottery-awards.next-id", data.nextLotteryAwardId);
        List<Map<String, Object>> awardList = new ArrayList<Map<String, Object>>();
        for (GameData.LotteryAward a : data.lotteryAwards) {
            try {
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("id", a.id);
                m.put("round", a.roundNo);
                m.put("player-id", a.playerId);
                m.put("player-name", a.playerName);
                m.put("prize-type", a.prizeType);
                m.put("buff-tier", a.buffTier);
                m.put("buff-id", a.buffId);
                m.put("amplifier", a.amplifier);
                m.put("buff-name", a.buffName);
                m.put("buff-action", a.buffAction);
                m.put("extra", a.extra);
                m.put("created-at", a.createdAt);
                if (a.item != null) {
                    m.put("item", ItemCodec.encode(a.item));
                }
                awardList.add(m);
            } catch (Exception ex) {
                plugin.getLogger().severe("大乐透待发奖励 #" + a.id + " 序列化失败: " + ex);
            }
        }
        y.set("lottery-awards.list", awardList);

        y.set("special-prize.threshold", data.lotterySpecialThreshold);
        y.set("special-prize.next-id", data.nextSpecialItemId);
        List<Map<String, Object>> specialList = new ArrayList<Map<String, Object>>();
        for (SpecialItem s : data.specialItems) {
            try {
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("id", s.id);
                m.put("donor-id", s.donorId);
                m.put("donor-name", s.donorName);
                m.put("created-at", s.createdAt);
                m.put("item", ItemCodec.encode(s.item));
                specialList.add(m);
            } catch (Exception ex) {
                plugin.getLogger().severe("天选之人奖项物品 #" + s.id + " 序列化失败: " + ex);
            }
        }
        y.set("special-prize.items", specialList);

        y.set("gift-packets.next-id", data.nextGiftId);
        List<Map<String, Object>> giftList = new ArrayList<Map<String, Object>>();
        for (GiftPacket g : data.gifts) {
            try {
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("id", g.id);
                m.put("sender-id", g.senderId);
                m.put("sender-name", g.senderName);
                m.put("sender-server", g.senderServer);
                m.put("target-id", g.targetId);
                m.put("target-name", g.targetName);
                m.put("created-at", g.createdAt);
                m.put("total-stacks", g.totalStacks);
                m.put("total-units", g.totalUnits);
                m.put("summary", g.summary);
                m.put("status", g.status);
                m.put("delivered-at", g.deliveredAt);
                m.put("delivered-by", g.deliveredBy);
                List<String> encoded = new ArrayList<String>();
                if (g.isPending() && g.items != null) {
                    for (ItemStack stack : g.items) {
                        if (stack != null) {
                            encoded.add(ItemCodec.encode(stack));
                        }
                    }
                }
                m.put("items", encoded);
                giftList.add(m);
            } catch (Exception ex) {
                plugin.getLogger().severe("指定红包 #" + g.id + " 序列化失败: " + ex);
            }
        }
        y.set("gift-packets.list", giftList);
        saveAddonState(y);

        try {
            if (!file.getParentFile().exists() && !file.getParentFile().mkdirs()) {
                plugin.getLogger().warning("无法创建数据目录: " + file.getParentFile());
            }
            y.save(file);
        } catch (IOException ex) {
            plugin.getLogger().severe("保存 data.yml 失败: " + ex);
        }
    }

    private Map<String, Object> storeEnvelope(RedEnvelope env) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("id", env.id);
        m.put("creator-id", env.creatorId);
        m.put("creator-name", env.creatorName);
        m.put("created-at", env.createdAt);
        m.put("expires-at", env.expiresAt);
        m.put("lucky", env.lucky);
        m.put("closed", env.closed);
        m.put("close-reason", env.closeReason);
        m.put("refunded", env.refunded);
        m.put("refunded-at", env.refundedAt);
        m.put("total-units", env.totalUnits);
        m.put("source-slots", env.sourceSlots);
        m.put("source-type-keys", new ArrayList<String>(env.sourceTypeKeys));

        List<Map<String, Object>> shares = new ArrayList<Map<String, Object>>();
        for (RedEnvelope.Share share : env.shares) {
            Map<String, Object> sm = new LinkedHashMap<String, Object>();
            sm.put("claimed-by", share.claimedBy == null ? "" : share.claimedBy);
            sm.put("claimed-name", share.claimedName == null ? "" : share.claimedName);
            sm.put("claimed-at", share.claimedAt);
            sm.put("summary", share.summary == null ? "" : share.summary);
            sm.put("refunded", share.refunded);
            if (share.items != null && !share.items.isEmpty()) {
                List<String> encoded = new ArrayList<String>();
                for (ItemStack stack : share.items) {
                    if (stack == null) {
                        continue;
                    }
                    try {
                        encoded.add(ItemCodec.encode(stack));
                    } catch (Exception ex) {
                        plugin.getLogger().severe("红包 #" + env.id + " 的物品序列化失败: " + ex);
                    }
                }
                sm.put("items", encoded);
            }
            shares.add(sm);
        }
        m.put("shares", shares);
        return m;
    }

    // ------------------------------------------------------------------ 附属接口持久化（仅本地审计，不参与发奖重试）
    private void loadAddonState(YamlConfiguration y) {
        for (Map<?, ?> raw : y.getMapList("addon.draws")) {
            try {
                GameData.AddonDrawAudit a = new GameData.AddonDrawAudit();
                a.receiptId = asString(raw.get("receipt-id"), "");
                a.grantId = asString(raw.get("grant-id"), "");
                a.namespace = asString(raw.get("namespace"), "");
                a.sourceType = asString(raw.get("source-type"), "");
                a.jobId = raw.containsKey("job-id") && raw.get("job-id") == null ? null : asString(raw.get("job-id"), "");
                a.description = raw.containsKey("description") && raw.get("description") == null ? null : asString(raw.get("description"), "");
                a.index = (int) asLong(raw.get("index"), 0L);
                a.requested = (int) asLong(raw.get("requested"), 0L);
                a.playerUuid = asString(raw.get("player-uuid"), "");
                a.playerName = asString(raw.get("player-name"), "");
                a.outcomeKind = asString(raw.get("outcome-kind"), "");
                a.tier = asString(raw.get("tier"), "");
                a.displayName = asString(raw.get("display-name"), "");
                a.submissionItem = asBool(raw.get("submission-item"), false);
                a.fallback = asBool(raw.get("fallback"), false);
                a.completedAt = asLong(raw.get("completed-at"), 0L);
                data.addonDraws.add(a);
            } catch (Exception ex) {
                plugin.getLogger().warning("读取附属赠抽审计记录失败，已跳过一条: " + ex);
            }
        }
        for (Map<?, ?> raw : y.getMapList("addon.packet-grants")) {
            try {
                GameData.PacketGrant g = new GameData.PacketGrant();
                g.packetId = asString(raw.get("packet-id"), "");
                g.namespace = asString(raw.get("namespace"), "");
                g.description = asString(raw.get("description"), "");
                g.lucky = asBool(raw.get("lucky"), false);
                g.totalUnits = (int) asLong(raw.get("total-units"), 0L);
                g.eligibleCount = (int) asLong(raw.get("eligible-count"), 0L);
                g.shares = (int) asLong(raw.get("shares"), 0L);
                g.allocatedUnits = (int) asLong(raw.get("allocated-units"), 0L);
                g.inventoryUnits = (int) asLong(raw.get("inventory-units"), 0L);
                g.droppedUnits = (int) asLong(raw.get("dropped-units"), 0L);
                g.failedUnits = (int) asLong(raw.get("failed-units"), 0L);
                g.status = asString(raw.get("status"), "");
                g.createdAt = asLong(raw.get("created-at"), 0L);
                g.updatedAt = asLong(raw.get("updated-at"), 0L);
                g.completedAt = asLong(raw.get("completed-at"), 0L);
                Object sharesRaw = raw.get("shares");
                if (sharesRaw instanceof List) {
                    for (Object one : (List<?>) sharesRaw) {
                        if (!(one instanceof Map)) {
                            continue;
                        }
                        Map<?, ?> sm = (Map<?, ?>) one;
                        GameData.PacketShare s = new GameData.PacketShare();
                        s.playerUuid = asString(sm.get("player-uuid"), "");
                        s.playerName = asString(sm.get("player-name"), "");
                        s.shareOrder = (int) asLong(sm.get("share-order"), 0L);
                        s.allocatedUnits = (int) asLong(sm.get("allocated-units"), 0L);
                        s.allocatedStacks = (int) asLong(sm.get("allocated-stacks"), 0L);
                        s.inventoryUnits = (int) asLong(sm.get("inventory-units"), 0L);
                        s.droppedUnits = (int) asLong(sm.get("dropped-units"), 0L);
                        s.failedUnits = (int) asLong(sm.get("failed-units"), 0L);
                        s.status = asString(sm.get("status"), "");
                        s.errorCode = asString(sm.get("error-code"), "");
                        s.errorMessage = asString(sm.get("error-message"), "");
                        s.deliveredAt = asLong(sm.get("delivered-at"), 0L);
                        Object blobs = sm.get("item-blobs");
                        if (blobs instanceof List) {
                            for (Object o : (List<?>) blobs) {
                                s.itemBlobs.add(String.valueOf(o));
                            }
                        }
                        Object summaries = sm.get("item-summaries");
                        if (summaries instanceof List) {
                            for (Object o : (List<?>) summaries) {
                                s.itemSummaries.add(String.valueOf(o));
                            }
                        }
                        g.sharesList.add(s);
                    }
                }
                data.packetGrants.add(g);
            } catch (Exception ex) {
                plugin.getLogger().warning("读取附属受限红包审计记录失败，已跳过一条: " + ex);
            }
        }
    }

    private void saveAddonState(YamlConfiguration y) {
        List<Map<String, Object>> draws = new ArrayList<Map<String, Object>>();
        for (GameData.AddonDrawAudit a : data.addonDraws) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("receipt-id", a.receiptId);
            m.put("grant-id", a.grantId);
            m.put("namespace", a.namespace);
            m.put("source-type", a.sourceType);
            m.put("job-id", a.jobId);
            m.put("description", a.description);
            m.put("index", a.index);
            m.put("requested", a.requested);
            m.put("player-uuid", a.playerUuid);
            m.put("player-name", a.playerName);
            m.put("outcome-kind", a.outcomeKind);
            m.put("tier", a.tier);
            m.put("display-name", a.displayName);
            m.put("submission-item", a.submissionItem);
            m.put("fallback", a.fallback);
            m.put("completed-at", a.completedAt);
            draws.add(m);
        }
        y.set("addon.draws", draws);
        List<Map<String, Object>> grants = new ArrayList<Map<String, Object>>();
        for (GameData.PacketGrant g : data.packetGrants) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("packet-id", g.packetId);
            m.put("namespace", g.namespace);
            m.put("description", g.description == null ? "" : g.description);
            m.put("lucky", g.lucky);
            m.put("total-units", g.totalUnits);
            m.put("eligible-count", g.eligibleCount);
            m.put("shares", g.shares);
            m.put("allocated-units", g.allocatedUnits);
            m.put("inventory-units", g.inventoryUnits);
            m.put("dropped-units", g.droppedUnits);
            m.put("failed-units", g.failedUnits);
            m.put("status", g.status == null ? "" : g.status);
            m.put("created-at", g.createdAt);
            m.put("updated-at", g.updatedAt);
            m.put("completed-at", g.completedAt);
            List<Map<String, Object>> shares = new ArrayList<Map<String, Object>>();
            for (GameData.PacketShare s : g.sharesList) {
                Map<String, Object> sm = new LinkedHashMap<String, Object>();
                sm.put("player-uuid", s.playerUuid == null ? "" : s.playerUuid);
                sm.put("player-name", s.playerName == null ? "" : s.playerName);
                sm.put("share-order", s.shareOrder);
                sm.put("allocated-units", s.allocatedUnits);
                sm.put("allocated-stacks", s.allocatedStacks);
                sm.put("inventory-units", s.inventoryUnits);
                sm.put("dropped-units", s.droppedUnits);
                sm.put("failed-units", s.failedUnits);
                sm.put("status", s.status == null ? "" : s.status);
                sm.put("error-code", s.errorCode == null ? "" : s.errorCode);
                sm.put("error-message", s.errorMessage == null ? "" : s.errorMessage);
                sm.put("delivered-at", s.deliveredAt);
                sm.put("item-blobs", new ArrayList<String>(s.itemBlobs));
                sm.put("item-summaries", new ArrayList<String>(s.itemSummaries));
                shares.add(sm);
            }
            m.put("shares", shares);
            grants.add(m);
        }
        y.set("addon.packet-grants", grants);
    }

    private static long asLong(Object value, long def) {
        if (value instanceof Number) {
            return ((Number) value).longValue();
        }
        if (value != null) {
            try {
                return Long.parseLong(String.valueOf(value));
            } catch (NumberFormatException ignored) {
            }
        }
        return def;
    }

    private static String asString(Object value, String def) {
        return value == null ? def : String.valueOf(value);
    }

    private static boolean asBool(Object value, boolean def) {
        if (value instanceof Boolean) {
            return ((Boolean) value).booleanValue();
        }
        return value == null ? def : Boolean.parseBoolean(String.valueOf(value));
    }
}
