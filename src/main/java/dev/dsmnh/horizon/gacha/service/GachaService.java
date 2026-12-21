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
import org.bukkit.entity.Player;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.GameData;
import dev.dsmnh.horizon.gacha.data.PoolItem;
import dev.dsmnh.horizon.gacha.group.GroupService;
import dev.dsmnh.horizon.gacha.model.BuffPick;
import dev.dsmnh.horizon.gacha.model.DrawOutcome;
import dev.dsmnh.horizon.gacha.model.BuffPool;
import dev.dsmnh.horizon.gacha.model.Tier;
import dev.dsmnh.horizon.gacha.util.ItemText;
import dev.dsmnh.horizon.gacha.util.Text;
import dev.dsmnh.horizon.gacha.util.TimeText;
import org.bukkit.inventory.ItemStack;

/** 定时开奖 / 自助抽卡 / AFK / 每日限次逻辑，支持内置 buff 与玩家投稿物品共用奖池。 */
public final class GachaService {

    public static final String PREFIX = "§b[鲸鱼娘]§r";
    private static final String FLINT_DUST = "gregtech:gt.metaitem.01:2347";

    private final HorizonGachaPlugin plugin;
    private final Random random = new Random();
    private final Map<Tier, List<BuffPick>> byTier = new EnumMap<Tier, List<BuffPick>>(Tier.class);
    private final Map<UUID, Long> selfCooldown = new HashMap<UUID, Long>();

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
            Bukkit.broadcastMessage(Text.c("&a[开奖] &7本轮活动结束！&f" + d.target
                    + "&r &7共中奖 &6" + d.count + "&r &7次，感谢参与！"));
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
            grantOutcome(target, randomOutcome(), "timer", true, false);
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
        long left = leftMillis();
        if (left <= 0L) {
            return "剩余 00:00";
        }
        return TimeText.leftText(left);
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
            d.last = TimeText.clock(now) + " " + target.getName() + " 抽中 " + card.tier.getLabel()
                    + " 玩家投稿 " + card.describe() + " (" + reason + ")";
            d.history.add(0, TimeText.clock(now) + "  [" + card.tier.getLabel() + "] 玩家投稿："
                    + card.donorName + " 的 " + card.describe());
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
        d.last = TimeText.clock(now) + " " + target.getName() + " 抽中 " + pick.tier.getLabel()
                + " " + pick.name + " (" + reason + ")";
        d.history.add(0, TimeText.clock(now) + "  [" + pick.tier.getLabel() + "] " + pick.name
                + "  (id " + pick.potionId + ", 强度 " + (pick.amplifier + 1) + ")");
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

    /** 群组发奖队列为大乐透玩家投稿发奖后，在本地记入统计与历史。 */
    public void recordGroupCardAward(Player target, Tier tier, ItemStack item, String donorName, String reason) {
        GameData d = plugin.getData();
        long now = System.currentTimeMillis();
        d.count += 1;
        plugin.getBoard().record(target, tier);
        d.last = TimeText.clock(now) + " " + target.getName() + " 抽中 " + tier.getLabel()
                + " 玩家投稿 " + ItemText.describe(item) + " (" + reason + ")";
        d.history.add(0, TimeText.clock(now) + "  [" + tier.getLabel() + "] 玩家投稿：" + donorName + " 的 " + ItemText.describe(item));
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

    private static final String[] JOKES_SSR = {
            "诶——？不会吧不会吧，杂鱼居然抽到 SSR？连人家都没料到呢~♡",
            "哼哼，杂鱼走大运了呀……才、才不是为你高兴，只是今天心情好而已~♡",
            "哇啊——这种档次都让杂鱼捡走了？好可怜哦，运气好到让人家有点不爽呢~♡"
    };
    private static final String[] JOKES_S = {
            "金光闪闪……哼，杂鱼就这点出息？抽到金传就乐得找不着北啦？~♡",
            "哎呀呀，居然是金色传说，杂鱼今天是要上岸了吗？人家可没有羡慕哦~♡",
            "嘻嘻，看把杂鱼美的，尾巴都翘起来了，真拿你没办法~♡"
    };
    private static final String[] JOKES_A = {
            "传说到手？嘁，杂鱼也只是普通地厉害而已啦，别太得意~♡",
            "哼~ 这只杂鱼居然抽到传说，真是不甘心呢……只差一点点就赶上人家了哦~♡"
    };
    private static final String[] JOKES_B = {
            "史诗？呵，杂鱼总算像样了一次嘛，本姑娘勉强认可你吧~♡",
            "诶嘿，这波不亏哦杂鱼，还不快谢谢鲸鱼娘大发慈悲~♡"
    };
    private static final String[] JOKES_C = {
            "稀有~ 也就……一般般吧？杂鱼果然只有这种程度呢，哼~♡",
            "抽到稀有啦？别得意，下次可没这么好运了哦杂鱼~♡"
    };
    private static final String[] JOKES_D = {
            "噗——就这？嘻嘻，杂鱼果然是杂鱼，非酋实锤啦~♡",
            "哎呀呀，谢谢参与~ 好可怜哦，杂鱼洗把脸重来吧~♡",
            "D 档哦~ 恭喜杂鱼喜提“谢谢参与”，本姑娘都替你害臊呢~♡"
    };
    private static final String[] JOKES_E = {
            "E 档……存在感比杂鱼还没呢，哼哼~♡",
            "这档位嘛，抽了跟没抽一样，很适合杂鱼吧？~♡"
    };
    private static final String[] GOOD_JOKES = {
            "诶？这居然是正面 buff？哼，杂鱼走狗屎运，鲸鱼娘不服气~♡",
            "居然被杂鱼捡到便宜了……才、才不是为你高兴呢，只是眼睛进沙子了~♡",
            "别人挨揍杂鱼拿奖，不许你这么走运哦~♡"
    };
    private static final String[] LIGHTNING_JOKES = {
            "⚡ 哼哼~ 天罚降临！杂鱼，这是你应得的，好可怜哦~♡",
            "⚡ 诶嘿，遭雷劈了吧？鲸鱼娘才没有幸灾乐祸呢，真的~♡"
    };
    private static final String[] REVERSE_DOWN10 = {
            "哼？神话居然是减负……可恶，被杂鱼赚到了！扭曲 -10，别谢我~♡",
            "诶嘿——别人抽神话倒霉，杂鱼反而洗掉 10 点扭曲？本姑娘不服气~♡"
    };
    private static final String[] REVERSE_CLEAR = {
            "哈？传说居然是清 buff？才、才不是帮杂鱼呢，只是看那些效果不顺眼~♡",
            "诶嘿，一身轻松了吧杂鱼？别误会，人家只是想看效果消失而已~♡"
    };

    private String[] jokesFor(BuffPick pick) {
        if (pick.action == BuffPick.Action.WARP_DOWN10) {
            return REVERSE_DOWN10;
        }
        if (pick.action == BuffPick.Action.CLEAR) {
            return REVERSE_CLEAR;
        }
        if (pick.action == BuffPick.Action.LIGHTNING) {
            return LIGHTNING_JOKES;
        }
        switch (pick.tier) {
            case SSR: return JOKES_SSR;
            case S: return JOKES_S;
            case A: return JOKES_A;
            case B: return JOKES_B;
            case C: return JOKES_C;
            case D: return JOKES_D;
            case E:
            default: return JOKES_E;
        }
    }

    /**
     * 两行公屏播报 + title。第一行品级/玩家/内容，第二行梗 + 剩余时间。
     */
    public void announce(BuffPick pick, String target, boolean selfDraw) {
        String joke = jokesFor(pick)[random.nextInt(jokesFor(pick).length)];

        String banner = "";
        if (pick.tier == Tier.SSR) {
            banner = "§d★☆ SSR ★☆§r ";
        } else if (pick.tier == Tier.S) {
            banner = "§6★☆ S ★☆§r ";
        }

        Bukkit.broadcastMessage(banner + PREFIX + " §7杂鱼 §f" + target + "§r §7抽中 "
                + pick.tier.getDisplay() + " §7· §e" + pick.name + "§r §7！§r");

        String tail;
        if (pick.action == BuffPick.Action.LIGHTNING) {
            tail = "活该呀杂鱼~♡";
        } else if (pick.tier == Tier.SSR) {
            tail = "下一发还敢抽吗，杂鱼？~♡";
        } else if (pick.tier == Tier.S) {
            tail = "诶嘿，羡慕死你们这些杂鱼~♡";
            joke = "东西丢背包了，杂鱼自己捡~ " + joke;
        } else if (pick.tier == Tier.A) {
            tail = "好可怜哦杂鱼，继续抽嘛~♡";
        } else {
            tail = "~♡";
        }

        String good = pick.isPositivePotion() ? " " + GOOD_JOKES[random.nextInt(GOOD_JOKES.length)] : "";
        if ("~♡".equals(tail) && Text.plain(joke).trim().endsWith("~♡")) {
            tail = "";
        }
        String body = tail.isEmpty() ? joke : joke + " " + tail;

        if (selfDraw) {
            Bukkit.broadcastMessage(PREFIX + " §7自助抽奖，" + body + "§r" + good);
        } else {
            Bukkit.broadcastMessage(PREFIX + " §7还剩 §e" + leftBare() + "§r §7，" + body + "§r" + good);
        }

        if (pick.tier == Tier.SSR) {
            dispatch("title " + target + " title {\"text\":\"§d★ SSR 神话 ★\",\"color\":\"light_purple\"}");
            dispatch("title " + target + " subtitle {\"text\":\"§e" + pick.name + "\",\"color\":\"yellow\"}");
        } else if (pick.tier == Tier.S) {
            dispatch("title " + target + " title {\"text\":\"§6★ S 金传 ★\",\"color\":\"gold\"}");
            dispatch("title " + target + " subtitle {\"text\":\"§e" + pick.name + "\",\"color\":\"yellow\"}");
        } else if (pick.action == BuffPick.Action.LIGHTNING) {
            dispatch("title " + target + " title {\"text\":\"§c⚡ 天降异象 ⚡\",\"color\":\"red\"}");
        } else if (pick.tier == Tier.A) {
            dispatch("title " + target + " title {\"text\":\"§c★ A 传说 ★\",\"color\":\"red\"}");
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
        if (plugin.getGroup() != null && plugin.getGroup().isActive()) {
            GroupService.SelfDrawReservation res = plugin.getGroup().tryReserveSelfDraw(id, now, limit, cooldownMillis);
            if (!res.ok) {
                if (res.waitSeconds > 0L) {
                    player.sendMessage(Text.c("&e[抽卡] 杂鱼手速太快啦，还需等待 " + res.waitSeconds + " 秒~♡"));
                } else {
                    player.sendMessage(Text.c("&c[抽卡] 诶——？杂鱼你今天已经抽了 " + res.used + " 次啦，"
                            + "脑子是纸糊的吗，连 " + limit + " 次都数不清？好可怜哦，"
                            + "本姑娘大发慈悲明天再施舍你，嘻嘻~♡"));
                }
                return false;
            }
            DrawOutcome groupOutcome = grantOutcome(player, randomOutcome(), "自助", true, true);
            player.sendMessage(Text.c(PREFIX + " 今日还剩 §e" + (limit - res.used) + "§r 次抽卡机会~♡"));
            plugin.getLogger().info("玩家 " + player.getName() + " 自助抽卡（群组今日第 " + res.used + " 次）：" + groupOutcome.name());
            return true;
        }
        Long last = selfCooldown.get(id);
        if (last != null && now - last < cooldownMillis) {
            long wait = (cooldownMillis - (now - last) + 999L) / 1000L;
            player.sendMessage(Text.c("&e[抽卡] 杂鱼手速太快啦，还需等待 " + wait + " 秒~♡"));
            return false;
        }
        int used = usedToday(player);
        if (used >= limit) {
            player.sendMessage(Text.c("&c[抽卡] 诶——？杂鱼你今天已经抽了 " + used + " 次啦，"
                    + "脑子是纸糊的吗，连 " + limit + " 次都数不清？好可怜哦，"
                    + "本姑娘大发慈悲明天再施舍你，嘻嘻~♡"));
            return false;
        }
        DrawOutcome outcome = grantOutcome(player, randomOutcome(), "自助", true, true);
        selfCooldown.put(id, now);
        GameData.Daily d = plugin.getData().daily.get(id.toString());
        if (d == null) {
            d = new GameData.Daily();
            plugin.getData().daily.put(id.toString(), d);
        }
        d.date = today();
        d.used = used + 1;
        plugin.getStore().save();
        player.sendMessage(Text.c(PREFIX + " 今日还剩 §e" + (limit - d.used) + "§r 次抽卡机会~♡"));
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
        Bukkit.broadcastMessage(Text.c("&a[开奖] &7本轮活动结束！&f" + d.target
                + "&r &7共中奖 &6" + d.count + "&r &7次，感谢参与！"));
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
        DrawOutcome outcome = grantOutcome(target, randomOutcome(), "退出AFK", true, false);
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
