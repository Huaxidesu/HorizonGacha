package dev.dsmnh.horizon.gacha.service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.api.BonusDrawMode;
import dev.dsmnh.horizon.gacha.api.BonusSourceType;
import dev.dsmnh.horizon.gacha.api.DrawOutcomeKind;
import dev.dsmnh.horizon.gacha.data.GameData;
import dev.dsmnh.horizon.gacha.data.PoolItem;
import dev.dsmnh.horizon.gacha.group.GroupService;
import dev.dsmnh.horizon.gacha.model.BuffPick;
import dev.dsmnh.horizon.gacha.model.DrawOutcome;
import dev.dsmnh.horizon.gacha.model.BuffPool;
import dev.dsmnh.horizon.gacha.model.Tier;
import dev.dsmnh.horizon.gacha.util.ItemText;
import dev.dsmnh.horizon.gacha.util.Messages;
import dev.dsmnh.horizon.gacha.util.TimeText;
import org.bukkit.inventory.ItemStack;

/** 定时开奖 / 自助抽卡 / AFK / 每日限次逻辑，支持内置 buff 与玩家投稿物品共用奖池。 */
public final class GachaService {

    private static final String FLINT_DUST = "gregtech:gt.metaitem.01:2347";

    private final HorizonGachaPlugin plugin;
    private final Random random = new Random();
    private final Map<Tier, List<BuffPick>> byTier = new EnumMap<Tier, List<BuffPick>>(Tier.class);
    private final Map<UUID, Long> selfCooldown = new HashMap<UUID, Long>();

    /** 附属赠抽的调用上下文（仅内部审计与关联使用，不参与概率）。 */
    public static final class AddonGrantContext {
        public final String namespace;
        public final String grantId;
        public final String receiptId;
        public final BonusSourceType sourceType;
        public final String jobId;
        public final int index;
        public final int requested;
        public final String description;
        public final BonusDrawMode mode;

        public AddonGrantContext(String namespace, String grantId, String receiptId, BonusSourceType sourceType,
                String jobId, int index, int requested, String description) {
            this(namespace, grantId, receiptId, sourceType, jobId, index, requested, description, BonusDrawMode.STANDARD);
        }

        public AddonGrantContext(String namespace, String grantId, String receiptId, BonusSourceType sourceType,
                String jobId, int index, int requested, String description, BonusDrawMode mode) {
            this.namespace = namespace; this.grantId = grantId; this.receiptId = receiptId;
            this.sourceType = sourceType; this.jobId = jobId; this.index = index;
            this.requested = requested; this.description = description;
            this.mode = mode == null ? BonusDrawMode.STANDARD : mode;
        }
    }

    /** 附属单次赠抽的实际发放结果。 */
    public static final class AddonGrantExecution {
        public final DrawOutcome actualOutcome;
        public final boolean delivered;
        public final boolean fallback;
        public final boolean submissionItem;
        public final String errorCode;
        public final String errorMessage;
        public final long completedAt;

        public AddonGrantExecution(DrawOutcome actualOutcome, boolean delivered, boolean fallback,
                boolean submissionItem, String errorCode, String errorMessage, long completedAt) {
            this.actualOutcome = actualOutcome; this.delivered = delivered; this.fallback = fallback;
            this.submissionItem = submissionItem; this.errorCode = errorCode; this.errorMessage = errorMessage;
            this.completedAt = completedAt;
        }
    }

    public GachaService(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
        for (Tier tier : Tier.values()) {
            byTier.put(tier, BuffPool.forTier(tier));
        }
    }

    // ------------------------------------------------------------------ 生命周期

    /** 插件启用时整理持久状态：到期即停，需 extend 续场。 */
    public void onEnable(long now) {
        GameData d = plugin.getData();
        if (d.target == null || d.target.trim().isEmpty()) {
            d.target = plugin.getSettings().defaultTarget;
        }
        if (d.deadline <= 0L) {
            if (plugin.getSettings().firstStartEnabled) {
                d.deadline = now + plugin.getSettings().roundMillis();
                d.enabled = true;
            } else {
                d.deadline = now;
                d.enabled = false;
            }
        }
        if (d.enabled && d.deadline <= now) {
            d.enabled = false;
        }
        if (d.enabled) {
            d.nextDrawAt = now;
        }
        plugin.getStore().save();
    }

    // ------------------------------------------------------------------ 定时开奖

    public void tick(long now) {
        GameData d = plugin.getData();
        if (!d.enabled) {
            return;
        }
        if (now >= d.deadline) {
            d.enabled = false;
            d.nextDrawAt = 0L;
            plugin.getStore().save();
            plugin.getMessages().broadcast("gacha.round_end", "target", d.target, "count", d.count);
            plugin.getLogger().info("定时抽卡活动结束，共开奖 " + d.count + " 次");
            return;
        }
        if (now < d.nextDrawAt) {
            return;
        }
        d.nextDrawAt = now + plugin.getSettings().intervalMillis();
        if (d.afk) {
            return;
        }
        Player target = findTargetPlayer();
        if (target == null) {
            plugin.getStore().save();
            return;
        }
        try {
            grantOutcome(target, randomOutcome(), "gacha.reason.timer", true, false);
            plugin.getStore().save();
        } catch (Throwable t) {
            plugin.getLogger().warning("定时开奖失败: " + t);
        }
    }

    /** 多久后到活动截止（毫秒，最小 0）。 */
    public long leftMillis() {
        return Math.max(0L, plugin.getData().deadline - System.currentTimeMillis());
    }

    public String leftText() {
        Messages msg = plugin.getMessages();
        long left = leftMillis();
        if (left <= 0L) {
            return msg.get("gacha.time_zero");
        }
        long seconds = Math.max(0L, left / 1000L);
        return msg.get("gacha.time_left", "time", String.format(Locale.ROOT, "%02d:%02d", seconds / 60L, seconds % 60L));
    }

    public String leftBare() {
        long seconds = Math.max(0L, leftMillis() / 1000L);
        return String.format(Locale.ROOT, "%02d:%02d", seconds / 60L, seconds % 60L);
    }

    /** 目标在线玩家（大小写不敏感）；target 为 auto 时随机选择一名在线玩家。 */
    public Player findTargetPlayer() {
        String target = plugin.getData().target;
        if (target == null || target.trim().isEmpty()) {
            return null;
        }
        if ("auto".equalsIgnoreCase(target.trim())) {
            List<Player> online = new ArrayList<Player>(Bukkit.getOnlinePlayers());
            if (online.isEmpty()) {
                return null;
            }
            return online.get(random.nextInt(online.size()));
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.getName().equalsIgnoreCase(target.trim())) {
                return player;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ 抽卡核心

    public BuffPick randomPick() {
        Tier tier = Tier.draw(random);
        List<BuffPick> bucket = byTier.get(tier);
        if (bucket == null || bucket.isEmpty()) {
            List<BuffPick> all = BuffPool.all();
            return all.get(random.nextInt(all.size()));
        }
        return bucket.get(random.nextInt(bucket.size()));
    }

    /** POOL_ONLY：仅在有库存的抽卡池档位间按原始权重归一化抽档，再在该档 active 投稿中等概率抽一张；空池返回 null。 */
    public DrawOutcome randomPoolOnlyOutcome() {
        List<Tier> tiers = new ArrayList<Tier>();
        Map<Tier, List<PoolItem>> buckets = new EnumMap<Tier, List<PoolItem>>(Tier.class);
        int totalWeight = 0;
        for (Tier tier : Tier.values()) {
            List<PoolItem> cards = plugin.getPoolItems().cardsForTier(PoolItem.CHANNEL_GACHA, tier);
            if (cards != null && !cards.isEmpty()) {
                tiers.add(tier);
                buckets.put(tier, cards);
                totalWeight += tier.getWeight();
            }
        }
        if (tiers.isEmpty() || totalWeight <= 0) {
            return null;
        }
        int roll = random.nextInt(totalWeight);
        Tier chosen = tiers.get(tiers.size() - 1);
        int acc = 0;
        for (Tier tier : tiers) {
            acc += tier.getWeight();
            if (roll < acc) {
                chosen = tier;
                break;
            }
        }
        List<PoolItem> bucket = buckets.get(chosen);
        PoolItem card = bucket.get(random.nextInt(bucket.size()));
        return new DrawOutcome(null, card);
    }

    /** POSITIVE_MIX：只在本档正面药水增益与 active 抽卡池投稿之间按档位权重混合；空池仍返回正面增益。 */
    public DrawOutcome randomPositiveMixOutcome() {
        List<PoolItem> cards = new ArrayList<PoolItem>();
        for (Tier tier : Tier.values()) {
            List<PoolItem> bucket = plugin.getPoolItems().cardsForTier(PoolItem.CHANNEL_GACHA, tier);
            if (bucket != null) {
                cards.addAll(bucket);
            }
        }
        return PositiveMix.pick(cards, random);
    }

    /** 先按档位权重抽档，再在该档内置 buff 与玩家投稿物品中等概率抽一个。 */
    public DrawOutcome randomOutcome() {
        Tier tier = Tier.draw(random);
        List<BuffPick> buffs = byTier.get(tier);
        List<PoolItem> cards = plugin.getPoolItems().cardsForTier(PoolItem.CHANNEL_GACHA, tier);
        int total = (buffs == null ? 0 : buffs.size()) + cards.size();
        if (total <= 0) {
            List<BuffPick> all = BuffPool.all();
            return new DrawOutcome(all.get(random.nextInt(all.size())), null);
        }
        int roll = random.nextInt(total);
        if (buffs != null && roll < buffs.size()) {
            return new DrawOutcome(buffs.get(roll), null);
        }
        return new DrawOutcome(null, cards.get(roll - (buffs == null ? 0 : buffs.size())));
    }

    /**
     * 把一次抽卡结果发到玩家身上并记账。
     *
     * @param selfDraw 自助抽卡时播报第二行用“自助抽奖”而不是剩余时间
     * @return 实际抽中的条目
     */
    public BuffPick grant(Player target, BuffPick pick, String reason, boolean announce, boolean selfDraw) {
        grantOutcome(target, new DrawOutcome(pick, null), reason, announce, selfDraw);
        return pick;
    }

    /** 发放一次抽取结果：内置 buff 走原有效果，玩家投稿物品整组发给中奖者。 */
    public DrawOutcome grantOutcome(Player target, DrawOutcome outcome, String reason, boolean announce, boolean selfDraw) {
        GameData d = plugin.getData();
        long now = System.currentTimeMillis();
        if (outcome.isCard()) {
            PoolItem card = outcome.card;
            boolean groupActive = plugin.getGroup() != null && plugin.getGroup().isActive();
            if (groupActive) {
                if (!plugin.getGroup().claimGachaCard(card, target)) {
                    List<BuffPick> bucket = byTier.get(card.tier);
                    if (bucket != null && !bucket.isEmpty()) {
                        BuffPick fallback = bucket.get(random.nextInt(bucket.size()));
                        return grantOutcome(target, new DrawOutcome(fallback, null), reason, announce, selfDraw);
                    }
                } else {
                    plugin.getPoolItems().giveItem(target, card.item);
                }
            } else {
                plugin.getPoolItems().removeForDraw(card);
                plugin.getPoolItems().giveItem(target, card.item);
            }
            d.count += 1;
            plugin.getBoard().record(target, card.tier);
            Messages msg = plugin.getMessages();
            String reasonText = reasonLabel(reason);
            d.last = msg.get("gacha.last.card", "time", TimeText.clock(now), "player", target.getName(),
                    "tier", card.tier.getLabel(), "item", card.describe(), "reason", reasonText);
            d.history.add(0, msg.get("gacha.history.card", "time", TimeText.clock(now), "tier", card.tier.getLabel(),
                    "donor", card.donorName, "item", card.describe()));
            while (d.history.size() > 20) {
                d.history.remove(d.history.size() - 1);
            }
            if (announce && !groupActive) {
                try {
                    plugin.getPoolItems().broadcastWon(target, card);
                } catch (Throwable t) {
                    plugin.getLogger().warning("播报玩家投稿中奖失败: " + t);
                }
            }
            return outcome;
        }
        BuffPick pick = outcome.pick;
        applyPick(pick, target);
        d.count += 1;
        plugin.getBoard().record(target, pick.tier);
        Messages msg = plugin.getMessages();
        d.last = msg.get("gacha.last.buff", "time", TimeText.clock(now), "player", target.getName(),
                "tier", pick.tier.getLabel(), "name", pick.name, "reason", reasonLabel(reason));
        d.history.add(0, msg.get("gacha.history.buff", "time", TimeText.clock(now), "tier", pick.tier.getLabel(),
                "name", pick.name, "id", pick.potionId, "level", pick.amplifier + 1));
        while (d.history.size() > 20) {
            d.history.remove(d.history.size() - 1);
        }
        if (announce) {
            try {
                announce(pick, target.getName(), selfDraw);
            } catch (Throwable t) {
                plugin.getLogger().warning("播报失败: " + t);
            }
        }
        return outcome;
    }

    /**
     * 附属插件专用的真静默发放路径：不调用公开中奖播报、投稿中奖播报或群组 pool_won；
     * 仍执行原有奖励动作、目标个人标题、成功统计/榜单与结构化来源审计。单次调用失败只返回失败回执。
     */
    public AddonGrantExecution grantAddonDraw(Player target, DrawOutcome planned, AddonGrantContext ctx) {
        long started = System.currentTimeMillis();
        if (target == null || !target.isOnline()) {
            return new AddonGrantExecution(planned, false, false, planned != null && planned.isCard(),
                    AddonValidation.TARGET_OFFLINE, "玩家不存在或已离线", started);
        }
        if (planned == null || (!planned.isCard() && planned.pick == null) || (planned.isCard() && planned.card == null)) {
            return new AddonGrantExecution(planned, false, false, planned != null && planned.isCard(),
                    AddonValidation.INTERNAL_ERROR, "抽卡结果为空的内部错误", started);
        }
        if (ctx.mode == BonusDrawMode.POSITIVE_MIX) {
            boolean fallback = false;
            if (planned.isCard()) {
                PoolItem card = planned.card;
                boolean groupActive = plugin.getGroup() != null && plugin.getGroup().isActive();
                boolean claimed = true;
                if (groupActive) {
                    claimed = plugin.getGroup().claimGachaCard(card, target, true);
                } else {
                    plugin.getPoolItems().removeForDraw(card);
                }
                if (claimed) {
                    PoolItemService.DeliveryResult delivery = plugin.getPoolItems().giveItem(target, card.item);
                    if (delivery != null && delivery.fullyDelivered()) {
                        long deliveredAt = System.currentTimeMillis();
                        recordAddonSuccess(target, planned, ctx, false, deliveredAt);
                        return new AddonGrantExecution(planned, true, false, true, null, null, deliveredAt);
                    }
                    // 投稿已领用但未能完整送达：以随机正面增益补偿，实际回执为 BUFF + fallback，不报告未送达的投稿为成功。
                    fallback = true;
                } else {
                    // 跨服并发已被其他请求领走：不重复发该投稿，改发随机正面增益（仍是有效奖励）。
                    fallback = true;
                }
            }
            BuffPick positive = (!planned.isCard() && planned.pick != null && planned.pick.isPositivePotion())
                    ? planned.pick : PositiveMix.anyPositive(random);
            if (planned.isCard() || positive != planned.pick) {
                fallback = true;
            }
            DrawOutcome actual = new DrawOutcome(positive, null);
            applyPick(positive, target);
            announceTitles(positive, target.getName());
            long now = System.currentTimeMillis();
            recordAddonSuccess(target, actual, ctx, fallback, now);
            return new AddonGrantExecution(actual, true, fallback, false, null, null, now);
        }
        if (ctx.mode == BonusDrawMode.POOL_ONLY) {
            if (!planned.isCard()) {
                return new AddonGrantExecution(null, false, false, false, AddonValidation.POOL_EMPTY,
                        "抽卡池暂无投稿物品，未发放奖励", System.currentTimeMillis());
            }
            PoolItem card = planned.card;
            boolean groupActive = plugin.getGroup() != null && plugin.getGroup().isActive();
            if (groupActive) {
                if (!plugin.getGroup().claimGachaCard(card, target, true)) {
                    return new AddonGrantExecution(null, false, false, false, AddonValidation.POOL_CARD_UNAVAILABLE,
                            "该投稿物品已被其他请求领取，不重抽也不回退内置效果", System.currentTimeMillis());
                }
            } else {
                plugin.getPoolItems().removeForDraw(card);
            }
            PoolItemService.DeliveryResult delivery = plugin.getPoolItems().giveItem(target, card.item);
            if (delivery == null || !delivery.fullyDelivered()) {
                String code = delivery != null && delivery.errorCode != null ? delivery.errorCode : "DELIVERY_FAILED";
                String text = delivery != null && delivery.errorMessage != null ? delivery.errorMessage : "物品未能完整送达";
                return new AddonGrantExecution(planned, false, false, true, code, text, System.currentTimeMillis());
            }
            long now = System.currentTimeMillis();
            recordAddonSuccess(target, planned, ctx, false, now);
            return new AddonGrantExecution(planned, true, false, true, null, null, now);
        }
        if (planned.isCard()) {
            PoolItem card = planned.card;
            boolean groupActive = plugin.getGroup() != null && plugin.getGroup().isActive();
            if (groupActive) {
                if (!plugin.getGroup().claimGachaCard(card, target, true)) {
                    BuffPick fallbackPick = fallbackPick(card.tier);
                    DrawOutcome buffOutcome = new DrawOutcome(fallbackPick, null);
                    applyPick(fallbackPick, target);
                    announceTitles(fallbackPick, target.getName());
                    long now = System.currentTimeMillis();
                    recordAddonSuccess(target, buffOutcome, ctx, true, now);
                    return new AddonGrantExecution(buffOutcome, true, true, false, null, null, now);
                }
            } else {
                plugin.getPoolItems().removeForDraw(card);
            }
            PoolItemService.DeliveryResult delivery = plugin.getPoolItems().giveItem(target, card.item);
            if (delivery == null || !delivery.fullyDelivered()) {
                String code = delivery != null && delivery.errorCode != null ? delivery.errorCode : "DELIVERY_FAILED";
                String text = delivery != null && delivery.errorMessage != null ? delivery.errorMessage : "物品未能完整送达";
                return new AddonGrantExecution(planned, false, false, true, code, text, System.currentTimeMillis());
            }
            long now = System.currentTimeMillis();
            recordAddonSuccess(target, planned, ctx, false, now);
            return new AddonGrantExecution(planned, true, false, true, null, null, now);
        }
        BuffPick pick = planned.pick;
        applyPick(pick, target);
        announceTitles(pick, target.getName());
        long now = System.currentTimeMillis();
        recordAddonSuccess(target, planned, ctx, false, now);
        return new AddonGrantExecution(planned, true, false, false, null, null, now);
    }

    private BuffPick fallbackPick(Tier tier) {
        List<BuffPick> bucket = byTier.get(tier);
        if (bucket != null && !bucket.isEmpty()) {
            return bucket.get(random.nextInt(bucket.size()));
        }
        List<BuffPick> all = BuffPool.all();
        return all.get(random.nextInt(all.size()));
    }

    private String addonReason(AddonGrantContext ctx) {
        String base = ctx.sourceType == BonusSourceType.YEAR_BEAST_GLOBAL ? "年兽全服赠抽" : "年兽伤害赠抽";
        String desc = AddonValidation.normalizeDescription(ctx.description);
        return desc == null ? base : base + "：" + desc;
    }

    private void recordAddonSuccess(Player target, DrawOutcome actual, AddonGrantContext ctx, boolean fallback, long now) {
        GameData d = plugin.getData();
        Messages msg = plugin.getMessages();
        String reason = addonReason(ctx);
        DrawOutcomeKind kind;
        String tier;
        String displayName;
        boolean submissionItem;
        d.count += 1;
        if (actual.isCard()) {
            PoolItem card = actual.card;
            kind = DrawOutcomeKind.ITEM;
            tier = card.tier.name();
            displayName = strip(card.describe());
            submissionItem = true;
            plugin.getBoard().record(target, card.tier);
            d.last = msg.get("gacha.last.card", "time", TimeText.clock(now), "player", target.getName(),
                    "tier", card.tier.getLabel(), "item", card.describe(), "reason", reason);
            String line = msg.get("gacha.history.card", "time", TimeText.clock(now), "tier", card.tier.getLabel(),
                    "donor", card.donorName, "item", card.describe());
            d.history.add(0, line + " [来源：" + reason + "]");
        } else {
            BuffPick pick = actual.pick;
            kind = DrawOutcomeKind.BUFF;
            tier = pick.tier.name();
            displayName = strip(pick.name);
            submissionItem = false;
            plugin.getBoard().record(target, pick.tier);
            d.last = msg.get("gacha.last.buff", "time", TimeText.clock(now), "player", target.getName(),
                    "tier", pick.tier.getLabel(), "name", pick.name, "reason", reason);
            String line = msg.get("gacha.history.buff", "time", TimeText.clock(now), "tier", pick.tier.getLabel(),
                    "name", pick.name, "id", pick.potionId, "level", pick.amplifier + 1);
            d.history.add(0, line + " [来源：" + reason + "]");
        }
        while (d.history.size() > 20) {
            d.history.remove(d.history.size() - 1);
        }
        GameData.AddonDrawAudit audit = new GameData.AddonDrawAudit();
        audit.receiptId = ctx.receiptId == null ? "" : ctx.receiptId;
        audit.grantId = ctx.grantId == null ? "" : ctx.grantId;
        audit.namespace = ctx.namespace == null ? "" : ctx.namespace;
        audit.sourceType = ctx.sourceType == null ? "" : ctx.sourceType.name();
        audit.jobId = ctx.jobId;
        audit.description = AddonValidation.normalizeDescription(ctx.description);
        audit.index = ctx.index;
        audit.requested = ctx.requested;
        audit.playerUuid = target.getUniqueId().toString();
        audit.playerName = target.getName();
        audit.outcomeKind = kind.name();
        audit.tier = tier;
        audit.displayName = displayName;
        audit.submissionItem = submissionItem;
        audit.fallback = fallback;
        audit.completedAt = now;
        d.addonDraws.add(audit);
        plugin.getStore().save();
    }

    private static String strip(String text) {
        if (text == null) {
            return "";
        }
        String clean = ChatColor.stripColor(text);
        return clean == null ? "" : clean;
    }

    /** 群组发奖队列为大乐透玩家投稿发奖后，在本地记入统计与历史。 */
    public void recordGroupCardAward(Player target, Tier tier, ItemStack item, String donorName, String reason) {
        GameData d = plugin.getData();
        long now = System.currentTimeMillis();
        d.count += 1;
        plugin.getBoard().record(target, tier);
        Messages msg = plugin.getMessages();
        d.last = msg.get("gacha.last.card", "time", TimeText.clock(now), "player", target.getName(),
                "tier", tier.getLabel(), "item", ItemText.describe(item), "reason", reasonLabel(reason));
        d.history.add(0, msg.get("gacha.history.card", "time", TimeText.clock(now), "tier", tier.getLabel(),
                "donor", donorName, "item", ItemText.describe(item)));
        while (d.history.size() > 20) {
            d.history.remove(d.history.size() - 1);
        }
        plugin.getStore().save();
    }

    /** 对玩家执行抽取到的动作（走服务端命令，保证 GTNH 模组物品与药水 ID 有效）。 */
    public void applyPick(BuffPick pick, Player player) {
        String name = player.getName();
        switch (pick.action) {
            case ITEM:
                dispatch("give " + name + " " + FLINT_DUST + " 1");
                break;
            case LIGHTNING:
                try {
                    player.getWorld().strikeLightning(player.getLocation());
                } catch (Throwable t) {
                    dispatch("effect " + name + " 7 1 127");
                }
                break;
            case CLEAR:
                dispatch("effect " + name + " clear");
                break;
            case WARP_PERM:
                dispatch("thaumcraft warp " + name + " add 99 PERM");
                giveSoap(name);
                break;
            case WARP_STICKY:
                dispatch("thaumcraft warp " + name + " add 99");
                giveSoap(name);
                break;
            case WARP_TEMP:
                dispatch("thaumcraft warp " + name + " add 99 TEMP");
                giveSoap(name);
                break;
            case WARP_DOWN10:
                dispatch("thaumcraft warp " + name + " add -10");
                break;
            case POTION:
            default:
                dispatch("effect " + name + " " + pick.potionId + " "
                        + plugin.getSettings().durationSeconds + " " + pick.amplifier);
                break;
        }
    }

    private void giveSoap(String name) {
        dispatch("give " + name + " Thaumcraft:ItemSanitySoap 1");
    }

    public void dispatch(String command) {
        try {
            boolean ok = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
            if (!ok) {
                plugin.getLogger().warning("命令未执行（未知命令或参数错误）: /" + command);
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("命令执行异常 /" + command + ": " + t);
        }
    }

    // ------------------------------------------------------------------ 播报（雌小鬼 · 鲸鱼娘）

    private String reasonLabel(String reason) {
        if (reason == null) {
            return "";
        }
        if (reason.startsWith("gacha.reason.") || reason.startsWith("lottery.")) {
            return plugin.getMessages().get(reason);
        }
        return reason;
    }

    private List<String> jokesFor(BuffPick pick) {
        Messages msg = plugin.getMessages();
        if (pick.action == BuffPick.Action.WARP_DOWN10) {
            return msg.list("gacha.jokes.reverse_down10");
        }
        if (pick.action == BuffPick.Action.CLEAR) {
            return msg.list("gacha.jokes.reverse_clear");
        }
        if (pick.action == BuffPick.Action.LIGHTNING) {
            return msg.list("gacha.jokes.lightning");
        }
        return msg.list("gacha.jokes." + pick.tier.name().toLowerCase(Locale.ROOT));
    }

    private String pickRandom(List<String> lines) {
        return lines.isEmpty() ? "" : lines.get(random.nextInt(lines.size()));
    }

    /** 两行公屏播报 + title。文案全部来自 messages 文件。 */
    public void announce(BuffPick pick, String target, boolean selfDraw) {
        Messages msg = plugin.getMessages();
        List<String> jokes = jokesFor(pick);
        String joke = pickRandom(jokes);
        String banner = "";
        if (pick.tier == Tier.SSR) {
            banner = msg.get("gacha.banner.ssr");
        } else if (pick.tier == Tier.S) {
            banner = msg.get("gacha.banner.s");
        }
        msg.broadcast("gacha.announce.line1", "banner", banner, "prefix", msg.get("gacha.prefix"),
                "target", target, "tier", pick.tier.getDisplay(), "name", pick.name);

        String tail;
        if (pick.action == BuffPick.Action.LIGHTNING) {
            tail = msg.get("gacha.announce.tail.lightning");
        } else if (pick.tier == Tier.SSR) {
            tail = msg.get("gacha.announce.tail.ssr");
        } else if (pick.tier == Tier.S) {
            tail = msg.get("gacha.announce.tail.s");
            joke = msg.get("gacha.announce.s_prefix") + joke;
        } else if (pick.tier == Tier.A) {
            tail = msg.get("gacha.announce.tail.a");
        } else {
            tail = msg.get("gacha.announce.tail.other");
        }
        String good = pick.isPositivePotion()
                ? msg.get("gacha.announce.good_prefix") + pickRandom(msg.list("gacha.jokes.good")) : "";
        String body = joke + tail;
        if (selfDraw) {
            msg.broadcast("gacha.announce.self", "prefix", msg.get("gacha.prefix"), "body", body, "good", good);
        } else {
            msg.broadcast("gacha.announce.timer", "prefix", msg.get("gacha.prefix"), "left", leftBare(), "body", body, "good", good);
        }

        announceTitles(pick, target);
    }

    /** 仅给目标玩家发送奖励自身的个人标题效果，不包含任何公屏播报。 */
    private void announceTitles(BuffPick pick, String target) {
        Messages msg = plugin.getMessages();
        if (pick.tier == Tier.SSR) {
            dispatch("title " + target + " title " + msg.get("gacha.title.ssr.title"));
            dispatch("title " + target + " subtitle " + msg.get("gacha.title.ssr.subtitle", "name", pick.name));
        } else if (pick.tier == Tier.S) {
            dispatch("title " + target + " title " + msg.get("gacha.title.s.title"));
            dispatch("title " + target + " subtitle " + msg.get("gacha.title.s.subtitle", "name", pick.name));
        } else if (pick.action == BuffPick.Action.LIGHTNING) {
            dispatch("title " + target + " title " + msg.get("gacha.title.lightning.title"));
        } else if (pick.tier == Tier.A) {
            dispatch("title " + target + " title " + msg.get("gacha.title.a.title"));
        }
    }

    // ------------------------------------------------------------------ 自助抽卡

    private String today() {
        return LocalDate.now().toString();
    }

    /** 距离该玩家下一次可自助抽卡的毫秒数（0 表示现在就可以）。 */
    public long cooldownLeftMillis(Player player) {
        if (plugin.getGroup() != null && plugin.getGroup().isActive()) {
            return plugin.getGroup().cooldownLeftMillis(player.getUniqueId());
        }
        Long last = selfCooldown.get(player.getUniqueId());
        if (last == null) {
            return 0L;
        }
        long left = plugin.getSettings().selfCooldownSeconds * 1000L - (System.currentTimeMillis() - last.longValue());
        return Math.max(0L, left);
    }

    public int usedToday(Player player) {
        if (plugin.getGroup() != null && plugin.getGroup().isActive()) {
            return plugin.getGroup().usedToday(player.getUniqueId());
        }
        GameData.Daily d = plugin.getData().daily.get(player.getUniqueId().toString());
        if (d == null || !today().equals(d.date)) {
            return 0;
        }
        return d.used;
    }

    /** 菜单“抽卡”与聊天栏“抽卡”共用的入口。 */
    public boolean selfDraw(Player player) {
        long now = System.currentTimeMillis();
        UUID id = player.getUniqueId();
        int limit = plugin.getSettings().dailyLimit;
        long cooldownMillis = plugin.getSettings().selfCooldownSeconds * 1000L;
        Messages msg = plugin.getMessages();
        if (plugin.getGroup() != null && plugin.getGroup().isActive()) {
            GroupService.SelfDrawReservation res = plugin.getGroup().tryReserveSelfDraw(id, now, limit, cooldownMillis);
            if (!res.ok) {
                if (res.waitSeconds > 0L) {
                    player.sendMessage(msg.get("gacha.self.cooldown", "seconds", res.waitSeconds));
                } else {
                    player.sendMessage(msg.get("gacha.self.limit", "used", res.used, "limit", limit));
                }
                return false;
            }
            DrawOutcome groupOutcome = grantOutcome(player, randomOutcome(), "gacha.reason.self", true, true);
            player.sendMessage(msg.get("gacha.self.remain", "prefix", msg.get("gacha.prefix"), "remain", limit - res.used));
            plugin.getLogger().info("玩家 " + player.getName() + " 自助抽卡（群组今日第 " + res.used + " 次）：" + groupOutcome.name());
            return true;
        }
        Long last = selfCooldown.get(id);
        if (last != null && now - last < cooldownMillis) {
            long wait = (cooldownMillis - (now - last) + 999L) / 1000L;
            player.sendMessage(msg.get("gacha.self.cooldown", "seconds", wait));
            return false;
        }
        int used = usedToday(player);
        if (used >= limit) {
            player.sendMessage(msg.get("gacha.self.limit", "used", used, "limit", limit));
            return false;
        }
        DrawOutcome outcome = grantOutcome(player, randomOutcome(), "gacha.reason.self", true, true);
        selfCooldown.put(id, now);
        GameData.Daily d = plugin.getData().daily.get(id.toString());
        if (d == null) {
            d = new GameData.Daily();
            plugin.getData().daily.put(id.toString(), d);
        }
        d.date = today();
        d.used = used + 1;
        plugin.getStore().save();
        player.sendMessage(msg.get("gacha.self.remain", "prefix", msg.get("gacha.prefix"), "remain", limit - d.used));
        plugin.getLogger().info("玩家 " + player.getName() + " 自助抽卡（今日第 " + d.used + " 次）：" + outcome.name());
        return true;
    }

    // ------------------------------------------------------------------ 管理与 AFK

    public void setEnabled(boolean enabled) {
        plugin.getData().enabled = enabled;
        if (enabled) {
            plugin.getData().nextDrawAt = System.currentTimeMillis();
        }
        plugin.getStore().save();
    }

    public void extend(int minutes) {
        GameData d = plugin.getData();
        long base = Math.max(d.deadline, System.currentTimeMillis());
        d.deadline = base + minutes * 60_000L;
        d.enabled = true;
        if (d.nextDrawAt == 0L) {
            d.nextDrawAt = System.currentTimeMillis();
        }
        plugin.getStore().save();
    }

    public void endRound() {
        GameData d = plugin.getData();
        d.deadline = System.currentTimeMillis();
        d.enabled = false;
        plugin.getStore().save();
        plugin.getMessages().broadcast("gacha.round_end", "target", d.target, "count", d.count);
    }

    public void setTarget(String name) {
        plugin.getData().target = name;
        plugin.getData().afk = false;
        if (plugin.getAfkTracker() != null) {
            plugin.getAfkTracker().reset();
        }
        plugin.getStore().save();
    }

    public void setAfk(boolean afk) {
        plugin.getData().afk = afk;
        plugin.getStore().save();
    }

    /** 日志或手动解除 AFK 时调用：若在活动时间内则立刻抽一次。返回 null 表示没有抽。 */
    public DrawOutcome onAfkCleared() {
        if (leftMillis() <= 0L) {
            return null;
        }
        Player target = findTargetPlayer();
        if (target == null) {
            return null;
        }
        DrawOutcome outcome = grantOutcome(target, randomOutcome(), "gacha.reason.afk", true, false);
        plugin.getStore().save();
        return outcome;
    }

    /** 定时活动是否此刻可对目标生效（供 /ckadmin now 使用）。 */
    public boolean canManualApply() {
        return leftMillis() > 0L && !plugin.getData().afk && findTargetPlayer() != null;
    }

    public DrawOutcome manualApply(String reason) {
        if (!canManualApply()) {
            return null;
        }
        Player target = findTargetPlayer();
        DrawOutcome outcome = grantOutcome(target, randomOutcome(), reason, true, false);
        plugin.getStore().save();
        return outcome;
    }

    public int historySize() {
        return plugin.getData().history.size();
    }
}
