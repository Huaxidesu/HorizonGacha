package dev.dsmnh.horizon.gacha.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.GameData;
import dev.dsmnh.horizon.gacha.data.PoolItem;
import dev.dsmnh.horizon.gacha.data.SpecialItem;
import dev.dsmnh.horizon.gacha.model.BuffPick;
import dev.dsmnh.horizon.gacha.model.BuffPool;
import dev.dsmnh.horizon.gacha.model.DrawOutcome;
import dev.dsmnh.horizon.gacha.model.Tier;
import dev.dsmnh.horizon.gacha.util.ItemText;
import dev.dsmnh.horizon.gacha.util.Messages;
import dev.dsmnh.horizon.gacha.util.TimeText;

/** 超级大乐透：报名、提醒、开奖、离线待发奖励上线补发；群组模式委托 GroupService。 */
public final class LotteryService {

    private final HorizonGachaPlugin plugin;
    private final Random random = new Random();

    public LotteryService(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
    }

    private GameData.Lottery lot() {
        return plugin.getData().lottery;
    }

    private boolean groupActive() {
        return plugin.getGroup() != null && plugin.getGroup().isActive();
    }

    public void onEnable(long now) {
        if (groupActive()) {
            return;
        }
        if (lot().end == 0L) {
            initRound(now, true);
        }
    }

    public void initRound(long now, boolean first) {
        if (groupActive()) {
            plugin.getGroup().initLotteryRound(now, first);
            return;
        }
        GameData.Lottery lot = lot();
        if (first) {
            lot.start = now;
        } else {
            lot.start = lot.start + plugin.getSettings().lotteryPeriodMillis();
            if (lot.start < now - 60_000L) {
                lot.start = now + 1L;
            }
        }
        lot.round += 1;
        lot.end = lot.start + plugin.getSettings().lotteryPeriodMillis();
        lot.entered.clear();
        lot.announced = false;
        lot.remindHalf = false;
        lot.remindTen = false;
        plugin.getStore().save();
    }

    public void tick(long now) {
        if (groupActive()) {
            plugin.getGroup().tickLottery(now);
            return;
        }
        GameData.Lottery lot = lot();
        if (lot.end == 0L) {
            initRound(now, true);
            return;
        }
        if (now < lot.start) {
            return;
        }
        if (!lot.announced) {
            lot.announced = true;
            plugin.getStore().save();
            announceOpen();
        }
        long left = lot.end - now;
        if (left <= 0L) {
            draw(now);
            return;
        }
        if (!lot.remindHalf && left <= plugin.getSettings().remindHalfSeconds * 1000L) {
            remind("3 小时", "remindHalf");
            lot = lot();
            if (left <= plugin.getSettings().remindLastSeconds * 1000L && !lot.remindTen) {
                remind("10 分钟", "remindTen");
            }
        } else if (!lot.remindTen && left <= plugin.getSettings().remindLastSeconds * 1000L) {
            remind("10 分钟", "remindTen");
        }
    }

    private void say(String line) {
        Bukkit.broadcastMessage(line);
    }

    /** 本期基础奖励份数 = 保底份数 + 每名报名者增加的份数。 */
    private int baseRewardCount(int joined) {
        return plugin.getSettings().lotteryMinSlots + joined * plugin.getSettings().lotterySlotsPerEntry;
    }

    /** 按正常档位概率抽取一份基础奖励：先按档位权重抽档，再在该档内置 buff 与直接进奖池投稿中等概率抽取。 */
    private DrawOutcome drawBaseReward(List<PoolItem> normalPool) {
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

    private void announceOpen() {
        Messages msg = plugin.getMessages();
        GameData.Lottery lot = lot();
        int joined = lot.entered.size();
        int slots = baseRewardCount(joined);
        say(msg.get("lottery.open.title"));
        say(msg.get("lottery.open.body", "prefix", msg.get("gacha.prefix"), "round", lot.round,
                "hours", plugin.getSettings().lotteryPeriodHours, "joined", joined, "slots", slots));
    }

    private void remind(String label, String key) {
        Messages msg = plugin.getMessages();
        GameData.Lottery lot = lot();
        int joined = lot.entered.size();
        int slots = baseRewardCount(joined);
        String bodyKey = "remindHalf".equals(key) ? "lottery.remind.half.body"
                : ("remindTen".equals(key) ? "lottery.remind.ten.body" : "lottery.remind.other.body");
        say(msg.get(bodyKey, "prefix", msg.get("gacha.prefix"), "round", lot.round, "label", label,
                "joined", joined, "slots", slots));
        if ("remindHalf".equals(key)) {
            lot.remindHalf = true;
        } else if ("remindTen".equals(key)) {
            lot.remindTen = true;
        }
        plugin.getStore().save();
    }

    public boolean join(Player player) {
        if (groupActive()) {
            return plugin.getGroup().joinLottery(player);
        }
        Messages msg = plugin.getMessages();
        long now = System.currentTimeMillis();
        GameData.Lottery lot = lot();
        if (lot.end == 0L || now < lot.start || now >= lot.end) {
            long nxt = lot.start > now ? lot.start : lot.start + plugin.getSettings().lotteryPeriodMillis();
            player.sendMessage(msg.get("lottery.join.not_open", "next", TimeText.clockShort(nxt)));
            return false;
        }
        String id = player.getUniqueId().toString();
        if (lot.entered.containsKey(id)) {
            player.sendMessage(msg.get("lottery.join.already"));
            return false;
        }
        lot.entered.put(id, player.getName());
        plugin.getStore().save();
        player.sendMessage(msg.get("lottery.join.success", "left", TimeText.mmss(lot.end - now)));
        plugin.getGacha().dispatch("title " + player.getName() + " title " + msg.get("lottery.join.title.json"));
        plugin.getGacha().dispatch("title " + player.getName() + " subtitle "
                + msg.get("lottery.join.subtitle.json", "round", lot.round));
        return true;
    }

    public boolean hasJoined(Player player) {
        if (groupActive()) {
            return plugin.getGroup().hasJoinedLottery(player);
        }
        return lot().entered.containsKey(player.getUniqueId().toString());
    }

    public String phase(long now) {
        Messages msg = plugin.getMessages();
        if (groupActive()) {
            long start = plugin.getGroup().currentLotteryStart();
            long end = plugin.getGroup().currentLotteryEnd();
            if (end == 0L) {
                return msg.get("lottery.phase.uninit");
            }
            if (now >= end) {
                return msg.get("lottery.phase.pending");
            }
            if (now < start) {
                return msg.get("lottery.phase.waiting");
            }
            return msg.get("lottery.phase.signup");
        }
        GameData.Lottery lot = lot();
        if (lot.end == 0L) {
            return msg.get("lottery.phase.uninit");
        }
        if (now >= lot.end) {
            return msg.get("lottery.phase.pending");
        }
        if (now < lot.start) {
            return msg.get("lottery.phase.waiting");
        }
        return msg.get("lottery.phase.signup");
    }

    public int slotCount() {
        if (groupActive()) {
            return plugin.getGroup().lotterySlotCount(System.currentTimeMillis());
        }
        return Math.max(plugin.getSettings().lotteryMinSlots,
                lot().entered.size() * plugin.getSettings().lotterySlotsPerEntry);
    }

    public long nextStart(long now) {
        if (groupActive()) {
            return plugin.getGroup().lotteryNextStart(now);
        }
        return lot().start > now ? lot().start : lot().start + plugin.getSettings().lotteryPeriodMillis();
    }

    public int currentRoundNo() {
        return groupActive() ? plugin.getGroup().currentLotteryRoundNo() : lot().round;
    }

    public int enteredCount() {
        return groupActive() ? plugin.getGroup().currentLotteryEnteredCount() : lot().entered.size();
    }

    public long currentStart() {
        return groupActive() ? plugin.getGroup().currentLotteryStart() : lot().start;
    }

    public long currentEnd() {
        return groupActive() ? plugin.getGroup().currentLotteryEnd() : lot().end;
    }

    public List<String> enteredNames() {
        if (groupActive()) {
            return plugin.getGroup().currentLotteryEnteredNames();
        }
        return new ArrayList<String>(lot().entered.values());
    }

    public String statusLine(long now) {
        Messages msg = plugin.getMessages();
        return msg.get("lottery.status_line", "round", currentRoundNo(), "phase", phase(now),
                "joined", enteredCount(), "end", TimeText.clock(currentEnd()), "slots", slotCount(),
                "min", plugin.getSettings().lotteryMinSlots, "next", TimeText.clockShort(nextStart(now)));
    }

    // ------------------------------------------------------------------ 天选之人奖项与最低参加人数

    public int getSpecialThreshold() {
        if (groupActive()) {
            return plugin.getGroup().getSpecialThreshold();
        }
        int value = plugin.getData().lotterySpecialThreshold;
        if (value <= 0) {
            value = plugin.getSettings().lotterySpecialThreshold;
        }
        return Math.max(1, Math.min(10000, value));
    }

    public int adjustSpecialThreshold(int delta) {
        if (groupActive()) {
            return plugin.getGroup().adjustSpecialThreshold(delta);
        }
        int next = Math.max(1, Math.min(10000, getSpecialThreshold() + delta));
        plugin.getData().lotterySpecialThreshold = next;
        plugin.getStore().save();
        return next;
    }

    public List<SpecialItem> listSpecialItems() {
        if (groupActive()) {
            return plugin.getGroup().listSpecialItems();
        }
        return new ArrayList<SpecialItem>(plugin.getData().specialItems);
    }

    public List<SpecialItem> addSpecialItems(Player donor, List<ItemStack> content) {
        if (groupActive()) {
            return plugin.getGroup().addSpecialItems(donor, content);
        }
        Messages msg = plugin.getMessages();
        List<ItemStack> clean = new ArrayList<ItemStack>();
        if (content != null) {
            for (ItemStack stack : content) {
                if (stack != null && stack.getType() != Material.AIR && stack.getAmount() > 0) {
                    clean.add(stack.clone());
                }
            }
        }
        if (clean.isEmpty()) {
            throw new IllegalArgumentException(msg.get("special.msg.empty"));
        }
        long now = System.currentTimeMillis();
        List<SpecialItem> created = new ArrayList<SpecialItem>();
        for (ItemStack stack : clean) {
            SpecialItem item = new SpecialItem();
            item.id = plugin.getData().nextSpecialItemId++;
            item.donorId = donor.getUniqueId().toString();
            item.donorName = donor.getName();
            item.createdAt = now;
            item.item = stack.clone();
            plugin.getData().specialItems.add(item);
            created.add(item);
        }
        plugin.getStore().save();
        announceSpecialAdded(donor, created, plugin.getData().specialItems.size());
        return created;
    }

    private void announceSpecialAdded(Player donor, List<SpecialItem> added, int total) {
        Messages msg = plugin.getMessages();
        Bukkit.broadcastMessage(msg.get("special.broadcast.added", "player", donor.getName(),
                "slots", added.size(), "items", specialSummary(added), "threshold", getSpecialThreshold(),
                "total", total));
    }

    public List<ItemStack> withdrawSpecialItems() {
        if (groupActive()) {
            return plugin.getGroup().withdrawSpecialItems();
        }
        List<ItemStack> out = new ArrayList<ItemStack>();
        for (SpecialItem s : plugin.getData().specialItems) {
            if (s.item != null) {
                out.add(s.item.clone());
            }
        }
        plugin.getData().specialItems.clear();
        plugin.getStore().save();
        return out;
    }

    private String specialSummary(List<SpecialItem> items) {
        Messages msg = plugin.getMessages();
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

    public boolean draw(long now) {
        if (groupActive()) {
            return plugin.getGroup().drawLottery(now);
        }
        Messages msg = plugin.getMessages();
        int specialThreshold = getSpecialThreshold();
        GameData.Lottery lot = lot();
        List<Map.Entry<String, String>> entries = new ArrayList<Map.Entry<String, String>>(lot.entered.entrySet());
        int joined = entries.size();
        int roundNo = lot.round;
        if (entries.isEmpty()) {
            say(msg.get("lottery.draw.empty", "prefix", msg.get("gacha.prefix"), "round", roundNo,
                    "threshold", specialThreshold));
            plugin.getLogger().info("大乐透第 " + roundNo + " 期流局（无人报名）");
            initRound(now, false);
            return false;
        }

        List<BuffPick> hiPool = BuffPool.highTierPool();
        int slots = baseRewardCount(joined);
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

        // 直接进奖池的投稿参与名额随机抽取；选择「本次大乐透开奖」的投稿全部额外发放给报名者。
        List<PoolItem> cardPool = new ArrayList<PoolItem>(plugin.getPoolItems().byChannel(PoolItem.CHANNEL_LOTTERY));
        List<PoolItem> normalPool = new ArrayList<PoolItem>();
        List<PoolItem> guaranteedPool = new ArrayList<PoolItem>();
        for (PoolItem card : cardPool) {
            if (card.guaranteed) {
                guaranteedPool.add(card);
            } else {
                normalPool.add(card);
            }
        }
        int guaranteedCount = guaranteedPool.size();
        Map<String, List<DrawOutcome>> wins = new LinkedHashMap<String, List<DrawOutcome>>();
        long createdAt = System.currentTimeMillis();
        for (Map.Entry<String, Integer> ce : counts.entrySet()) {
            String who = ce.getKey();
            List<DrawOutcome> picks = new ArrayList<DrawOutcome>();
            wins.put(who, picks);
            for (int i = 0; i < ce.getValue(); i++) {
                DrawOutcome outcome = drawBaseReward(normalPool);
                picks.add(outcome);
                recordAward(who, nameById.get(who), roundNo, outcome, createdAt);
            }
        }
        for (PoolItem card : guaranteedPool) {
            Map.Entry<String, String> winner = entries.get(random.nextInt(entries.size()));
            String who = winner.getKey();
            List<DrawOutcome> picks = wins.get(who);
            if (picks == null) {
                picks = new ArrayList<DrawOutcome>();
                wins.put(who, picks);
            }
            DrawOutcome outcome = new DrawOutcome(null, card);
            picks.add(outcome);
            recordAward(who, winner.getValue(), roundNo, outcome, createdAt);
        }

        String chosen = null;
        String chosenId = null;
        List<SpecialItem> specialPrizes = new ArrayList<SpecialItem>();
        if (joined >= specialThreshold) {
            Map.Entry<String, String> pick = entries.get(random.nextInt(entries.size()));
            chosen = pick.getValue();
            chosenId = pick.getKey();
            GameData.LotteryAward a = new GameData.LotteryAward();
            a.id = plugin.getData().nextLotteryAwardId++;
            a.roundNo = roundNo;
            a.playerId = chosenId;
            a.playerName = chosen;
            a.prizeType = "warp";
            a.buffName = chosen;
            a.createdAt = createdAt;
            plugin.getData().lotteryAwards.add(a);
            specialPrizes.addAll(plugin.getData().specialItems);
            plugin.getData().specialItems.clear();
            for (SpecialItem special : specialPrizes) {
                if (special.item == null) {
                    continue;
                }
                GameData.LotteryAward prize = new GameData.LotteryAward();
                prize.id = plugin.getData().nextLotteryAwardId++;
                prize.roundNo = roundNo;
                prize.playerId = chosenId;
                prize.playerName = chosen;
                prize.prizeType = "special_item";
                prize.buffName = special.describe();
                prize.extra = special.donorName;
                prize.item = special.item.clone();
                prize.createdAt = createdAt;
                plugin.getData().lotteryAwards.add(prize);
            }
            plugin.getLogger().info("大乐透第 " + roundNo + " 期天选之人：" + chosen + "（天选之人奖项 " + specialPrizes.size() + " 格）");
        }

        // 先把所有奖励与投稿物品扣减写入存档，再给在线玩家发放；离线玩家上线后补发。
        plugin.getStore().save();

        say(msg.get("lottery.draw.title", "prefix", msg.get("gacha.prefix")));
        say(msg.get("lottery.draw.intro", "prefix", msg.get("gacha.prefix"), "round", roundNo, "joined", joined,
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
                names.append(outcomeText(outcomeTextArgs(picks.get(j))));
            }
            String more = picks.size() > 3 ? msg.get("lottery.draw.more", "count", picks.size() - 3) : "";
            say(msg.get("lottery.draw.winner_line", "prefix", msg.get("gacha.prefix"),
                    "player", nameById.get(e.getKey()), "count", picks.size(), "names", names.toString(), "more", more));
        }

        if (chosen != null) {
            say(msg.get("lottery.draw.warp", "prefix", msg.get("gacha.prefix"), "chosen", chosen));
            if (!specialPrizes.isEmpty()) {
                say(msg.get("lottery.draw.warp_prizes", "prefix", msg.get("gacha.prefix"),
                        "items", specialSummary(specialPrizes)));
            }
        } else {
            say(msg.get("lottery.draw.no_warp", "prefix", msg.get("gacha.prefix"), "joined", joined,
                    "threshold", specialThreshold));
        }

        // 在线中奖者立即发放（包含本期之前遗留的待发奖励）；离线中奖者等待上线补发。
        for (String who : wins.keySet()) {
            Player p = onlinePlayer(who);
            if (p != null) {
                deliverPendingAwards(p);
            }
        }
        Player warpPlayer = chosenId == null ? null : onlinePlayer(chosenId);
        if (warpPlayer != null) {
            deliverPendingAwards(warpPlayer);
        }

        plugin.getLogger().info("大乐透第 " + roundNo + " 期开奖：" + joined + " 人报名，" + slots + " 个名额，"
                + guaranteedCount + " 格本次必发投稿奖励已全部发放，" + wins.size() + " 人中奖");
        initRound(now, false);
        return true;
    }

    private void recordAward(String uuid, String name, int roundNo, DrawOutcome outcome, long now) {
        GameData.LotteryAward a = new GameData.LotteryAward();
        a.id = plugin.getData().nextLotteryAwardId++;
        a.roundNo = roundNo;
        a.playerId = uuid;
        a.playerName = name;
        a.createdAt = now;
        if (outcome.isCard()) {
            PoolItem card = outcome.card;
            a.prizeType = "item";
            a.buffTier = card.tier.name();
            a.buffName = card.describe();
            a.extra = card.donorName;
            a.item = card.item == null ? null : card.item.clone();
            plugin.getData().poolItems.remove(card);
        } else {
            BuffPick pick = outcome.pick;
            a.prizeType = "buff";
            a.buffTier = pick.tier.name();
            a.buffId = pick.potionId;
            a.amplifier = pick.amplifier;
            a.buffName = pick.name;
            a.buffAction = pick.action.name();
        }
        plugin.getData().lotteryAwards.add(a);
    }

    private static Player onlinePlayer(String uuid) {
        try {
            return Bukkit.getPlayer(java.util.UUID.fromString(uuid));
        } catch (Throwable t) {
            return null;
        }
    }

    /** 玩家上线或打开主菜单时调用：发放该玩家全部待发大乐透奖励，并按期数私聊明细。 */
    public void deliverPendingAwards(Player player) {
        if (player == null || !player.isOnline() || !plugin.isPendingDeliveryReady(player)) {
            return;
        }
        if (groupActive()) {
            plugin.getGroup().deliverPendingAwards(player);
            return;
        }
        Messages msg = plugin.getMessages();
        String id = player.getUniqueId().toString();
        List<GameData.LotteryAward> matches = new ArrayList<GameData.LotteryAward>();
        for (GameData.LotteryAward a : plugin.getData().lotteryAwards) {
            if (id.equals(a.playerId)) {
                matches.add(a);
            }
        }
        if (matches.isEmpty()) {
            return;
        }
        Map<Integer, List<String>> summaries = new LinkedHashMap<Integer, List<String>>();
        List<GameData.LotteryAward> delivered = new ArrayList<GameData.LotteryAward>();
        for (GameData.LotteryAward a : matches) {
            List<String> picks = summaries.get(a.roundNo);
            if (picks == null) {
                picks = new ArrayList<String>();
                summaries.put(a.roundNo, picks);
            }
            try {
                if ("warp".equals(a.prizeType)) {
                    plugin.getGacha().dispatch("thaumcraft warp " + player.getName() + " set 0 ALL");
                    player.sendMessage(msg.get("lottery.reward.warp_private"));
                    picks.add(msg.get("lottery.outcome.warp"));
                    delivered.add(a);
                } else if ("special_item".equals(a.prizeType)) {
                    if (a.item == null) {
                        plugin.getLogger().warning("大乐透待发天选之人奖项物品为空，保留待发: award #" + a.id);
                        continue;
                    }
                    plugin.getPoolItems().giveItem(player, a.item.clone());
                    picks.add(msg.get("lottery.outcome.special_item", "item", ItemText.describe(a.item)));
                    delivered.add(a);
                } else if ("item".equals(a.prizeType)) {
                    if (a.item == null) {
                        plugin.getLogger().warning("大乐透待发投稿物品为空，保留待发: award #" + a.id);
                        continue;
                    }
                    PoolItem card = new PoolItem();
                    card.channel = PoolItem.CHANNEL_LOTTERY;
                    card.donorName = a.extra == null ? "" : a.extra;
                    card.tier = Tier.valueOf(a.buffTier);
                    card.item = a.item.clone();
                    DrawOutcome outcome = new DrawOutcome(null, card);
                    plugin.getGacha().grantOutcome(player, outcome, msg.get("lottery.reason.normal"), false, false);
                    picks.add(msg.get("lottery.outcome.card", "tier", card.tier.getDisplay(),
                            "item", card.describe(), "donor", card.donorName));
                    delivered.add(a);
                } else {
                    BuffPick pick = new BuffPick(a.buffId, a.amplifier, a.buffName, Tier.valueOf(a.buffTier),
                            BuffPick.Action.valueOf(a.buffAction));
                    DrawOutcome outcome = new DrawOutcome(pick, null);
                    plugin.getGacha().grantOutcome(player, outcome, msg.get("lottery.reason.normal"), false, false);
                    picks.add(msg.get("lottery.outcome.buff", "tier", pick.tier.getDisplay(), "name", pick.name));
                    delivered.add(a);
                }
            } catch (Throwable t) {
                plugin.getLogger().warning("大乐透待发奖励 #" + a.id + " 发放失败，保留待发以便下次登录重试: " + t);
            }
        }
        // 只移除本次已成功发放的条目，失败条目继续保留，避免异常导致奖励永久丢失。
        if (!delivered.isEmpty()) {
            plugin.getData().lotteryAwards.removeAll(delivered);
            plugin.getStore().save();
        }
        for (Map.Entry<Integer, List<String>> e : summaries.entrySet()) {
            List<String> picks = e.getValue();
            if (picks.isEmpty()) {
                continue;
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < picks.size() && i < 10; i++) {
                if (i > 0) {
                    sb.append(msg.get("common.list_sep"));
                }
                sb.append(picks.get(i));
            }
            if (picks.size() > 10) {
                sb.append(msg.get("lottery.reward.more", "count", picks.size() - 10));
            }
            player.sendMessage(msg.get("lottery.reward.message", "round", e.getKey(), "count", picks.size(), "picks", sb.toString()));
        }
    }

    private String[] outcomeTextArgs(DrawOutcome outcome) {
        if (outcome.isCard()) {
            return new String[]{"card", outcome.card.tier.getDisplay(), outcome.card.describe(), outcome.card.donorName};
        }
        return new String[]{"buff", outcome.pick.tier.getDisplay(), outcome.pick.name};
    }

    private String outcomeText(String[] args) {
        Messages msg = plugin.getMessages();
        if ("card".equals(args[0])) {
            return msg.get("lottery.outcome.card", "tier", args[1], "item", args[2], "donor", args[3]);
        }
        return msg.get("lottery.outcome.buff", "tier", args[1], "name", args[2]);
    }
}
