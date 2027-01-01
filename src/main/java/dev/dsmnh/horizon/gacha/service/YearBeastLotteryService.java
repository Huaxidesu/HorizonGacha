package dev.dsmnh.horizon.gacha.service;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.api.Announcement;
import dev.dsmnh.horizon.gacha.api.AnnouncementReceipt;
import dev.dsmnh.horizon.gacha.api.DrawOutcomeKind;
import dev.dsmnh.horizon.gacha.api.YearBeastLotteryPrizeView;
import dev.dsmnh.horizon.gacha.api.YearBeastLotteryRequest;
import dev.dsmnh.horizon.gacha.api.YearBeastLotteryResult;
import dev.dsmnh.horizon.gacha.api.YearBeastLotteryWins;
import dev.dsmnh.horizon.gacha.data.PoolItem;
import dev.dsmnh.horizon.gacha.group.GroupDatabase;
import dev.dsmnh.horizon.gacha.group.GroupService;
import dev.dsmnh.horizon.gacha.model.BuffPick;
import dev.dsmnh.horizon.gacha.model.DrawOutcome;
import dev.dsmnh.horizon.gacha.model.Tier;
import dev.dsmnh.horizon.gacha.util.ItemCodec;

/** v2 年兽专属大乐透：冻结全组在线参与者，按 10+2N 份以 POSITIVE_MIX 发正面药水增益或抽卡池真实投稿，并跨服发奖。 */
public final class YearBeastLotteryService {
    private final HorizonGachaPlugin plugin;
    private final Random random = new Random();
    private final File localFile;
    private final Map<String, LocalRecord> localRecords = new LinkedHashMap<String, LocalRecord>();

    private static final class LocalRecord {
        String hash;
        String resultJson;
    }

    static final class Participant {
        final UUID uuid;
        final String name;

        Participant(UUID uuid, String name) {
            this.uuid = uuid;
            this.name = name;
        }
    }

    private static final class LotteryReject extends Exception {
        final String code;

        LotteryReject(String code, String message) {
            super(message);
            this.code = code;
        }
    }

    /** 一份实际奖品：归属于冻结的参与者，不是投稿物品就是内置正面药水增益。 */
    static final class Award {
        final Participant winner;
        final PoolItem card;
        final BuffPick buff;

        Award(Participant winner, PoolItem card, BuffPick buff) {
            this.winner = winner;
            this.card = card;
            this.buff = buff;
        }

        boolean isCard() {
            return card != null;
        }
    }

    static final class DrawResult {
        final List<Award> awards;
        final List<PoolItem> remainingCards;
        int awardedItems;
        int awardedBuffs;

        DrawResult(List<Award> awards, List<PoolItem> remainingCards) {
            this.awards = awards;
            this.remainingCards = remainingCards;
            for (Award a : awards) {
                if (a.isCard()) {
                    awardedItems++;
                } else {
                    awardedBuffs++;
                }
            }
        }
    }

    public YearBeastLotteryService(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
        this.localFile = new File(plugin.getDataFolder(), "addon-lotteries.yml");
        loadLocal();
    }

    private void loadLocal() {
        if (!localFile.isFile()) {
            return;
        }
        try {
            YamlConfiguration y = YamlConfiguration.loadConfiguration(localFile);
            for (Map<?, ?> raw : y.getMapList("records")) {
                String key = raw.get("key") == null ? null : String.valueOf(raw.get("key"));
                String hash = raw.get("hash") == null ? null : String.valueOf(raw.get("hash"));
                String json = raw.get("result-json") == null ? null : String.valueOf(raw.get("result-json"));
                if (key != null && hash != null && json != null && decodeStored(json) != null) {
                    LocalRecord rec = new LocalRecord();
                    rec.hash = hash;
                    rec.resultJson = json;
                    localRecords.put(key, rec);
                }
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("读取本地年兽大乐透记录失败（忽略损坏文件）: " + t);
        }
    }

    private void saveLocal() {
        try {
            YamlConfiguration y = new YamlConfiguration();
            List<Map<String, Object>> rows = new ArrayList<Map<String, Object>>();
            for (Map.Entry<String, LocalRecord> en : localRecords.entrySet()) {
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("key", en.getKey());
                m.put("hash", en.getValue().hash);
                m.put("result-json", en.getValue().resultJson);
                rows.add(m);
            }
            y.set("records", rows);
            File parent = localFile.getParentFile();
            if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
                throw new java.io.IOException("无法创建数据目录");
            }
            y.save(localFile);
        } catch (Throwable t) {
            plugin.getLogger().warning("保存本地年兽大乐透记录失败: " + t);
        }
    }

    public YearBeastLotteryResult publish(String namespace, YearBeastLotteryRequest request) {
        try {
            AddonValidation.Problem problem = AddonValidation.validateYearBeastLottery(request);
            if (problem != null) {
                return YearBeastLotteryResult.rejected(problem.code, problem.message);
            }
            GroupService group = plugin.getGroup();
            boolean groupEnabled = group != null && group.isEnabled();
            if (!groupEnabled) {
                return publishLocal(namespace, request);
            }
            if (!group.isActive()) {
                return YearBeastLotteryResult.rejected(AddonValidation.DATABASE_UNAVAILABLE, "群组数据库未连接，不降级为本地大乐透");
            }
            if (!group.refreshPresenceNow(System.currentTimeMillis())) {
                return YearBeastLotteryResult.rejected(AddonValidation.DATABASE_UNAVAILABLE, "刷新在线参与者快照失败");
            }
            return publishGroup(namespace, request, group);
        } catch (Throwable t) {
            plugin.getLogger().severe("年兽大乐透发布异常: " + t);
            return YearBeastLotteryResult.rejected(AddonValidation.INTERNAL_ERROR, "年兽大乐透发布异常: " + t);
        }
    }

    /**
     * POSITIVE_MIX 开奖：每份独立等概率选在场参与者（可重复中奖），再按 PositiveMix 的档位权重规则从剩余真实投稿
     * 与内置正面药水增益中抽取一项。投稿一经抽出不重复、增益可重复；输入列表不修改。
     */
    static DrawResult drawAwards(List<PoolItem> cards, List<Participant> participants, int shares, Random rnd) {
        List<PoolItem> remaining = new ArrayList<PoolItem>(cards == null ? Collections.<PoolItem>emptyList() : cards);
        List<Award> awards = new ArrayList<Award>();
        for (int i = 0; i < shares; i++) {
            Participant who = participants.get(rnd.nextInt(participants.size()));
            DrawOutcome outcome = PositiveMix.pick(remaining, rnd);
            if (outcome == null) {
                break;
            }
            if (outcome.isCard()) {
                if (!remaining.remove(outcome.card)) {
                    break;
                }
                awards.add(new Award(who, outcome.card, null));
            } else if (outcome.pick != null) {
                awards.add(new Award(who, null, outcome.pick));
            } else {
                break;
            }
        }
        return new DrawResult(awards, remaining);
    }

    private static List<YearBeastLotteryWins> views(List<Participant> participants, List<Award> awards) {
        Map<UUID, List<YearBeastLotteryPrizeView>> grouped = new LinkedHashMap<UUID, List<YearBeastLotteryPrizeView>>();
        for (Award a : awards) {
            List<YearBeastLotteryPrizeView> list = grouped.get(a.winner.uuid);
            if (list == null) {
                list = new ArrayList<YearBeastLotteryPrizeView>();
                grouped.put(a.winner.uuid, list);
            }
            if (a.isCard()) {
                list.add(new YearBeastLotteryPrizeView(DrawOutcomeKind.ITEM, a.card.tier.name(), a.card.describe(),
                        a.card.donorName == null ? "" : a.card.donorName));
            } else {
                list.add(new YearBeastLotteryPrizeView(DrawOutcomeKind.BUFF, a.buff.tier.name(), a.buff.name, null));
            }
        }
        List<YearBeastLotteryWins> out = new ArrayList<YearBeastLotteryWins>();
        for (Participant p : participants) {
            List<YearBeastLotteryPrizeView> list = grouped.get(p.uuid);
            if (list != null && !list.isEmpty()) {
                out.add(new YearBeastLotteryWins(p.uuid, p.name, list));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ 单服本地模式

    private YearBeastLotteryResult publishLocal(String namespace, YearBeastLotteryRequest request) {
        long now = System.currentTimeMillis();
        String key = namespace + "\0" + request.idempotencyKey;
        String hash = AddonValidation.yearBeastLotteryHash(request);
        LocalRecord existing = localRecords.get(key);
        if (existing != null) {
            if (!existing.hash.equals(hash)) {
                return YearBeastLotteryResult.rejected(AddonValidation.IDEMPOTENCY_CONFLICT, "同一 idempotencyKey 已用于不同载荷；原记录未修改");
            }
            YearBeastLotteryResult stored = decodeStored(existing.resultJson);
            return stored == null ? YearBeastLotteryResult.rejected(AddonValidation.INTERNAL_ERROR, "本地开奖记录损坏")
                    : rebase(stored, false, stored.announced);
        }
        List<Participant> participants = new ArrayList<Participant>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            participants.add(new Participant(p.getUniqueId(), p.getName()));
        }
        if (participants.isEmpty()) {
            return YearBeastLotteryResult.rejected(AddonValidation.NO_PARTICIPANTS, "当前没有在线参与者");
        }
        List<PoolItem> cards = new ArrayList<PoolItem>();
        for (PoolItem c : plugin.getPoolItems().byChannel(PoolItem.CHANNEL_GACHA)) {
            if (c != null && c.item != null && c.tier != null) {
                cards.add(c);
            }
        }
        int shares = 10 + 2 * participants.size();
        DrawResult drawResult = drawAwards(cards, participants, shares, random);
        int awardedItems = drawResult.awardedItems;
        int awardedBuffs = drawResult.awardedBuffs;
        int unfilled = shares - awardedItems - awardedBuffs;
        String lotteryId = UUID.randomUUID().toString();
        String desc = AddonValidation.normalizeDescription(request.description);
        YearBeastLotteryResult result = new YearBeastLotteryResult(true, null, null, lotteryId, namespace,
                request.idempotencyKey, desc, true, false, participants.size(), shares, awardedItems, awardedBuffs,
                unfilled, now, System.currentTimeMillis(), views(participants, drawResult.awards));
        LocalRecord rec = new LocalRecord();
        rec.hash = hash;
        rec.resultJson = encodeResult(result);
        localRecords.put(key, rec);
        saveLocal();
        // 每份奖品按 POSITIVE_MIX 实际结果发出：投稿先从本地抽卡池移除，正面增益直接执行；异常仅影响本次调用，重放不重抽。
        String reason = plugin.getMessages().get("lottery.reason.normal");
        for (Award award : drawResult.awards) {
            Player player = Bukkit.getPlayer(award.winner.uuid);
            if (award.isCard()) {
                plugin.getPoolItems().removeForDraw(award.card);
                if (player == null || !player.isOnline()) {
                    continue;
                }
                try {
                    plugin.getGacha().grantOutcome(player, new DrawOutcome(null, award.card), reason, false, false);
                } catch (Throwable t) {
                    plugin.getLogger().severe("年兽大乐透本地投放投稿异常，物品已从抽卡池领取: " + t);
                }
            } else if (player != null && player.isOnline()) {
                try {
                    plugin.getGacha().grantOutcome(player, new DrawOutcome(award.buff, null), reason, false, false);
                } catch (Throwable t) {
                    plugin.getLogger().severe("年兽大乐透本地发放正面增益异常: " + t);
                }
            }
        }
        plugin.getStore().save();
        boolean announced = false;
        if (request.announce) {
            announced = announceResult(namespace, result);
            if (announced != result.announced) {
                result = rebase(result, true, true);
                rec.resultJson = encodeResult(result);
                saveLocal();
            }
        }
        return result;
    }

    // ------------------------------------------------------------------ 群组冻结开奖

    private YearBeastLotteryResult publishGroup(final String namespace, final YearBeastLotteryRequest request, final GroupService group) {
        final long now = System.currentTimeMillis();
        final String gid = group.getGroupId();
        final String hash = AddonValidation.yearBeastLotteryHash(request);
        final String desc = AddonValidation.normalizeDescription(request.description);
        final GroupDatabase db = group.getDatabase();
        final String[] rejectCode = new String[1];
        final String[] rejectMessage = new String[1];
        final YearBeastLotteryResult[] holder = new YearBeastLotteryResult[1];
        try {
            db.transaction(new GroupDatabase.SqlFunction<Void>() {
                @Override
                public Void apply(Connection c) throws Exception {
                    try (PreparedStatement find = c.prepareStatement("SELECT request_hash,result_json FROM " + db.table("addon_lotteries") + " WHERE group_id=? AND namespace=? AND idempotency_key=? FOR UPDATE")) {
                        find.setString(1, gid);
                        find.setString(2, namespace);
                        find.setString(3, request.idempotencyKey);
                        try (ResultSet rs = find.executeQuery()) {
                            if (rs.next()) {
                                if (!hash.equals(rs.getString(1))) {
                                    rejectCode[0] = AddonValidation.IDEMPOTENCY_CONFLICT;
                                    rejectMessage[0] = "同一 idempotencyKey 已用于不同载荷；原开奖记录未修改";
                                    return null;
                                }
                                YearBeastLotteryResult stored = decodeStored(rs.getString(2));
                                if (stored == null) {
                                    rejectCode[0] = AddonValidation.INTERNAL_ERROR;
                                    rejectMessage[0] = "已保存的年兽大乐透结果损坏";
                                    return null;
                                }
                                holder[0] = rebase(stored, false, stored.announced);
                                return null;
                            }
                        }
                    }
                    List<Participant> participants = new ArrayList<Participant>();
                    try (PreparedStatement snap = c.prepareStatement("SELECT p.player_uuid,p.player_name FROM " + db.table("presence")
                            + " p INNER JOIN " + db.table("nodes") + " n ON n.group_id=p.group_id AND n.server_id=p.server_id"
                            + " WHERE p.group_id=? AND n.last_heartbeat>=? ORDER BY n.server_id ASC,p.player_uuid ASC")) {
                        snap.setString(1, gid);
                        snap.setLong(2, now - 30000L);
                        try (ResultSet rs = snap.executeQuery()) {
                            while (rs.next()) {
                                try {
                                    participants.add(new Participant(UUID.fromString(rs.getString(1)), rs.getString(2)));
                                } catch (Throwable bad) {
                                }
                            }
                        }
                    }
                    if (participants.isEmpty()) {
                        rejectCode[0] = AddonValidation.NO_PARTICIPANTS;
                        rejectMessage[0] = "全组当前没有在线参与者";
                        return null;
                    }
                    List<PoolItem> cards = new ArrayList<PoolItem>();
                    try (PreparedStatement cp = c.prepareStatement("SELECT id,donor_name,tier,item_blob FROM " + db.table("pool_items")
                            + " WHERE group_id=? AND channel='gacha' AND status='active' ORDER BY id ASC FOR UPDATE")) {
                        cp.setString(1, gid);
                        try (ResultSet rs = cp.executeQuery()) {
                            while (rs.next()) {
                                try {
                                    byte[] blob = rs.getBytes(4);
                                    if (blob == null) {
                                        continue;
                                    }
                                    org.bukkit.inventory.ItemStack item = ItemCodec.decode(new String(blob, StandardCharsets.UTF_8));
                                    if (item == null) {
                                        continue;
                                    }
                                    PoolItem card = new PoolItem();
                                    card.id = rs.getLong(1);
                                    card.donorName = rs.getString(2) == null ? "" : rs.getString(2);
                                    card.tier = Tier.valueOf(rs.getString(3));
                                    card.channel = PoolItem.CHANNEL_GACHA;
                                    card.item = item;
                                    cards.add(card);
                                } catch (Throwable bad) {
                                    plugin.getLogger().warning("年兽大乐透跳过无法解码的抽卡池投稿: " + bad);
                                }
                            }
                        }
                    }
                    int shares = 10 + 2 * participants.size();
                    DrawResult drawResult = drawAwards(cards, participants, shares, random);
                    int awardedItems = drawResult.awardedItems;
                    int awardedBuffs = drawResult.awardedBuffs;
                    int unfilled = shares - awardedItems - awardedBuffs;
                    String reason = plugin.getMessages().get("lottery.reason.normal");
                    String lotteryId = UUID.randomUUID().toString();
                    Map<UUID, String> names = new LinkedHashMap<UUID, String>();
                    for (Participant p : participants) {
                        names.put(p.uuid, p.name);
                    }
                    for (Award award : drawResult.awards) {
                        UUID who = award.winner.uuid;
                        String whoName = names.get(who);
                        if (award.isCard()) {
                            PoolItem card = award.card;
                            try (PreparedStatement upd = c.prepareStatement("UPDATE " + db.table("pool_items") + " SET status='claimed', claimed_by_uuid=?, claimed_by_name=?, claimed_server=?, claimed_at=?, claim_token=? WHERE group_id=? AND id=? AND status='active'")) {
                                upd.setString(1, who.toString());
                                upd.setString(2, whoName);
                                upd.setString(3, group.getServerId());
                                upd.setLong(4, now);
                                upd.setString(5, UUID.randomUUID().toString());
                                upd.setString(6, gid);
                                upd.setLong(7, card.id);
                                if (upd.executeUpdate() != 1) {
                                    throw new java.sql.SQLException("年兽大乐透投稿领取状态更新失败: id=" + card.id);
                                }
                            }
                            try (PreparedStatement ins = c.prepareStatement("INSERT INTO " + db.table("awards") + " (group_id, award_type, player_uuid, player_name, item_blob, type_key, tier, total_units, extra, reason, status, created_at, source_id) VALUES(?, 'lottery_item', ?,?,?,?,?,?,?,?, 'pending', ?, ?)")) {
                                ins.setString(1, gid);
                                ins.setString(2, who.toString());
                                ins.setString(3, whoName);
                                ins.setBytes(4, ItemCodec.encode(card.item).getBytes(StandardCharsets.UTF_8));
                                ins.setString(5, plugin.getPoolItems().typeKey(card.item));
                                ins.setString(6, card.tier.name());
                                ins.setInt(7, card.item.getAmount());
                                ins.setString(8, card.donorName);
                                ins.setString(9, reason);
                                ins.setLong(10, now);
                                ins.setLong(11, card.id);
                                ins.executeUpdate();
                            }
                        } else {
                            BuffPick buff = award.buff;
                            try (PreparedStatement ins = c.prepareStatement("INSERT INTO " + db.table("awards") + " (group_id, award_type, player_uuid, player_name, tier, buff_id, amplifier, buff_name, buff_action, reason, status, created_at) VALUES(?, 'lottery_buff', ?,?,?,?,?,?,?,?, 'pending', ?)")) {
                                ins.setString(1, gid);
                                ins.setString(2, who.toString());
                                ins.setString(3, whoName);
                                ins.setString(4, buff.tier.name());
                                ins.setInt(5, buff.potionId);
                                ins.setInt(6, buff.amplifier);
                                ins.setString(7, buff.name);
                                ins.setString(8, buff.action.name());
                                ins.setString(9, reason);
                                ins.setLong(10, now);
                                ins.executeUpdate();
                            }
                        }
                    }
                    long completed = System.currentTimeMillis();
                    YearBeastLotteryResult result = new YearBeastLotteryResult(true, null, null, lotteryId, namespace,
                            request.idempotencyKey, desc, true, false, participants.size(), shares, awardedItems, awardedBuffs,
                            unfilled, now, completed, views(participants, drawResult.awards));
                    try (PreparedStatement ins = c.prepareStatement("INSERT INTO " + db.table("addon_lotteries")
                            + " (lottery_id,group_id,namespace,idempotency_key,request_hash,description,participant_count,shares,awarded_items,awarded_buffs,unfilled_shares,announced,created_at,completed_at,result_json) VALUES (?,?,?,?,?,?,?,?,?,?,?,0,?,?,?)")) {
                        ins.setString(1, lotteryId);
                        ins.setString(2, gid);
                        ins.setString(3, namespace);
                        ins.setString(4, request.idempotencyKey);
                        ins.setString(5, hash);
                        ins.setString(6, desc);
                        ins.setInt(7, participants.size());
                        ins.setInt(8, shares);
                        ins.setInt(9, awardedItems);
                        ins.setInt(10, awardedBuffs);
                        ins.setInt(11, unfilled);
                        ins.setLong(12, now);
                        ins.setLong(13, completed);
                        ins.setString(14, encodeResult(result));
                        ins.executeUpdate();
                    }
                    holder[0] = result;
                    return null;
                }
            });
        } catch (Throwable t) {
            plugin.getLogger().warning("群组年兽大乐透开奖事务失败: " + t);
            return YearBeastLotteryResult.rejected(AddonValidation.DATABASE_UNAVAILABLE, "年兽大乐透开奖事务失败: " + t);
        }
        if (rejectCode[0] != null) {
            return YearBeastLotteryResult.rejected(rejectCode[0], rejectMessage[0]);
        }
        YearBeastLotteryResult result = holder[0];
        if (result == null) {
            return YearBeastLotteryResult.rejected(AddonValidation.INTERNAL_ERROR, "年兽大乐透未生成结果");
        }
        if (result.created) {
            // 先把待发奖励交给所属后端；发放由既有队列完成，不随公告结果改变。
            for (YearBeastLotteryWins win : result.winners) {
                Player p = Bukkit.getPlayer(win.playerUuid);
                if (p != null && p.isOnline()) {
                    try {
                        group.deliverPendingAwards(p);
                    } catch (Throwable t) {
                        plugin.getLogger().warning("立即投递年兽大乐透待发奖励失败（巡检仍会补发）: " + t);
                    }
                }
            }
            if (request.announce) {
                boolean announced = false;
                try {
                    announced = announceResult(namespace, result);
                } catch (Throwable t) {
                    plugin.getLogger().warning("年兽大乐透开奖公告失败（奖励与结果已生效）: " + t);
                }
                if (announced) {
                    result = rebase(result, true, true);
                    final String finalJson = encodeResult(result);
                    final String lotteryId = result.lotteryId;
                    try {
                        db.transaction(new GroupDatabase.SqlFunction<Void>() {
                            @Override
                            public Void apply(Connection c) throws Exception {
                                try (PreparedStatement upd = c.prepareStatement("UPDATE " + db.table("addon_lotteries") + " SET announced=1,result_json=? WHERE group_id=? AND lottery_id=?")) {
                                    upd.setString(1, finalJson);
                                    upd.setString(2, gid);
                                    upd.setString(3, lotteryId);
                                    upd.executeUpdate();
                                }
                                return null;
                            }
                        });
                    } catch (Throwable t) {
                        plugin.getLogger().warning("写回年兽大乐透公告状态失败（重放仍按已结算返回，不重复公告）: " + t);
                    }
                }
            }
        }
        return result;
    }

    // ------------------------------------------------------------------ 公告与持久化编解码

    private boolean announceResult(String namespace, YearBeastLotteryResult r) {
        List<String> lines = new ArrayList<String>();
        if (r.description != null) {
            lines.add("本次年兽讨伐：" + r.description);
        }
        lines.add("年兽来袭，勇士集结！本次共有 " + r.participantCount + " 位在线勇士参与抽取，共设 " + r.shares + " 份奖励。");
        lines.add("已发出 " + r.awardedItems + " 份抽卡池投稿物品与 " + r.awardedBuffs + " 份正面增益。");
        if (r.unfilledShares > 0) {
            lines.add("尚有 " + r.unfilledShares + " 份奖励未能派出，请联系管理员核对。");
        }
        List<YearBeastLotteryWins> ordered = new ArrayList<YearBeastLotteryWins>(r.winners);
        Collections.sort(ordered, new Comparator<YearBeastLotteryWins>() {
            @Override
            public int compare(YearBeastLotteryWins a, YearBeastLotteryWins b) {
                int c = Integer.compare(b.getPrizeCount(), a.getPrizeCount());
                return c != 0 ? c : a.playerName.compareTo(b.playerName);
            }
        });
        if (!ordered.isEmpty()) {
            StringBuilder sb = new StringBuilder("欧气榜：");
            int listed = Math.min(3, ordered.size());
            for (int i = 0; i < listed; i++) {
                if (i > 0) {
                    sb.append("；");
                }
                YearBeastLotteryWins w = ordered.get(i);
                sb.append(w.playerName).append(" 获得 ").append(w.getPrizeCount()).append(" 份");
            }
            if (ordered.size() > listed) {
                sb.append("；另有 ").append(ordered.size() - listed).append(" 位勇士同样获奖");
            }
            sb.append("。");
            lines.add(sb.toString());
        }
        lines.add("感谢各位勇士并肩作战，愿好运常伴！");
        AnnouncementReceipt receipt = plugin.getAnnouncements().announce(namespace, new Announcement("【年兽大乐透】开奖公告", lines, false));
        if (!receipt.accepted) {
            plugin.getLogger().warning("年兽大乐透开奖公告未被接受: " + receipt.errorCode + " " + receipt.errorMessage);
        }
        return receipt.accepted;
    }

    private static YearBeastLotteryResult rebase(YearBeastLotteryResult s, boolean created, boolean announced) {
        return new YearBeastLotteryResult(s.ok, s.errorCode, s.errorMessage, s.lotteryId, s.namespace, s.idempotencyKey,
                s.description, created, announced, s.participantCount, s.shares, s.awardedItems, s.awardedBuffs,
                s.unfilledShares, s.createdAt, s.completedAt, s.winners);
    }

    private static String encodeResult(YearBeastLotteryResult r) {
        JsonObject o = new JsonObject();
        o.addProperty("lotteryId", r.lotteryId);
        o.addProperty("namespace", r.namespace);
        o.addProperty("idempotencyKey", r.idempotencyKey);
        if (r.description != null) {
            o.addProperty("description", r.description);
        }
        o.addProperty("announced", r.announced);
        o.addProperty("participantCount", r.participantCount);
        o.addProperty("shares", r.shares);
        o.addProperty("awardedItems", r.awardedItems);
        o.addProperty("awardedBuffs", r.awardedBuffs);
        o.addProperty("unfilledShares", r.unfilledShares);
        o.addProperty("createdAt", r.createdAt);
        o.addProperty("completedAt", r.completedAt);
        JsonArray ws = new JsonArray();
        for (YearBeastLotteryWins w : r.winners) {
            JsonObject wo = new JsonObject();
            wo.addProperty("playerUuid", w.playerUuid.toString());
            wo.addProperty("playerName", w.playerName);
            JsonArray ps = new JsonArray();
            for (YearBeastLotteryPrizeView v : w.prizes) {
                JsonObject po = new JsonObject();
                po.addProperty("kind", v.kind.name());
                po.addProperty("tier", v.tier);
                po.addProperty("displayName", v.displayName);
                po.addProperty("donorName", v.donorName);
                ps.add(po);
            }
            wo.add("prizes", ps);
            ws.add(wo);
        }
        o.add("winners", ws);
        return AddonJson.toJson(o);
    }

    private static YearBeastLotteryResult decodeStored(String json) {
        try {
            JsonObject o = new JsonParser().parse(json).getAsJsonObject();
            List<YearBeastLotteryWins> wins = new ArrayList<YearBeastLotteryWins>();
            JsonArray ws = o.getAsJsonArray("winners");
            if (ws != null) {
                for (JsonElement we : ws) {
                    JsonObject wo = we.getAsJsonObject();
                    List<YearBeastLotteryPrizeView> prizes = new ArrayList<YearBeastLotteryPrizeView>();
                    JsonArray ps = wo.getAsJsonArray("prizes");
                    if (ps != null) {
                        for (JsonElement pe : ps) {
                            JsonObject po = pe.getAsJsonObject();
                            String kind = str(po, "kind");
                            DrawOutcomeKind prizeKind;
                            try {
                                prizeKind = kind == null ? DrawOutcomeKind.ITEM : DrawOutcomeKind.valueOf(kind);
                            } catch (IllegalArgumentException unknown) {
                                return null;
                            }
                            prizes.add(new YearBeastLotteryPrizeView(prizeKind, str(po, "tier"), str(po, "displayName"), str(po, "donorName")));
                        }
                    }
                    wins.add(new YearBeastLotteryWins(UUID.fromString(str(wo, "playerUuid")), str(wo, "playerName"), prizes));
                }
            }
            return new YearBeastLotteryResult(true, null, null, str(o, "lotteryId"), str(o, "namespace"),
                    str(o, "idempotencyKey"), str(o, "description"), true, o.has("announced") && o.get("announced").getAsBoolean(),
                    o.get("participantCount").getAsInt(), o.get("shares").getAsInt(), o.get("awardedItems").getAsInt(),
                    o.has("awardedBuffs") ? o.get("awardedBuffs").getAsInt() : 0, o.get("unfilledShares").getAsInt(),
                    o.get("createdAt").getAsLong(), o.get("completedAt").getAsLong(), wins);
        } catch (Throwable t) {
            return null;
        }
    }

    private static String str(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }
}
