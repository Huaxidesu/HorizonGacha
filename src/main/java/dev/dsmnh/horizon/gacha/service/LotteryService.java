package dev.dsmnh.horizon.gacha.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.GameData;
import dev.dsmnh.horizon.gacha.data.PoolItem;
import dev.dsmnh.horizon.gacha.model.BuffPick;
import dev.dsmnh.horizon.gacha.model.DrawOutcome;
import dev.dsmnh.horizon.gacha.model.BuffPool;
import dev.dsmnh.horizon.gacha.util.Text;
import dev.dsmnh.horizon.gacha.util.TimeText;

/** 每 6 小时一轮的「超级大乐透」：报名、两段提醒、按名额有放回开奖。 */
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

    private String poolText() {
        int joined = lot().entered.size();
        int slots = Math.max(plugin.getSettings().lotteryMinSlots, joined * plugin.getSettings().lotterySlotsPerEntry);
        return "§f（当前 §e" + joined + "§r §f人参与 · 奖池 §e" + slots + "§r §f条）§r";
    }

    private void say(String line) {
        Bukkit.broadcastMessage(line);
    }

    private void announceOpen() {
        GameData.Lottery lot = lot();
        say("§6★☆ 超 级 大 乐 透 ☆★§r");
        say(GachaService.PREFIX + " 哼哼~ 第 §e" + lot.round + "§r 期大乐透开始咯，"
                + (plugin.getSettings().lotteryPeriodHours) + " 小时后开奖！不会吧不会吧，还有杂鱼不知道怎么报名？"
                + "在聊天栏打 §e参加§r 两个字就行啦，本姑娘大发慈悲教你们一次，"
                + "记不住的杂鱼活该错过~♡ " + poolText());
    }

    private void remind(String label, String key) {
        GameData.Lottery lot = lot();
        String body;
        if ("remindHalf".equals(key)) {
            body = "诶——？都三个小时了，第 §e" + lot.round + "§r 期大乐透只剩最后 3 小时咯？"
                    + "还没报名的杂鱼，脑子是纸糊的吗，连 §e参加§r 两个字都不会打？"
                    + "在聊天栏打出来就能报名啦，本姑娘才没有催你们呢~♡";
        } else if ("remindTen".equals(key)) {
            body = "哇啊——只剩最后 10 分钟了哦？还没报名的杂鱼该不会要偷偷哭鼻子了吧~ "
                    + "在聊天栏打 §e参加§r 两个字还能赶上，本姑娘大发慈悲提醒你最后一次，"
                    + "错过就别怪人家啦~♡";
        } else {
            body = "诶——？第 §e" + lot.round + "§r 期大乐透只剩最后 " + label + " 咯？";
        }
        say(GachaService.PREFIX + " " + body + " " + poolText());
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
        long now = System.currentTimeMillis();
        GameData.Lottery lot = lot();
        if (lot.end == 0L || now < lot.start || now >= lot.end) {
            long nxt = lot.start > now ? lot.start : lot.start + plugin.getSettings().lotteryPeriodMillis();
            player.sendMessage(Text.c("&e[大乐透] 诶——？现在不在报名期哦杂鱼，连时间都看不清吗？下一期 "
                    + TimeText.clockShort(nxt) + " 开始，别再错过了~♡"));
            return false;
        }
        String id = player.getUniqueId().toString();
        if (lot.entered.containsKey(id)) {
            player.sendMessage(Text.c("&e[大乐透] 哼哼~ 杂鱼你已经报名过了，这么贪心是想中两份吗？"
                    + "可惜本姑娘不给你这个机会~♡"));
            return false;
        }
        lot.entered.put(id, player.getName());
        plugin.getStore().save();
        player.sendMessage(Text.c("&a[大乐透] 诶嘿~ 报名成功！杂鱼你已入场，" + TimeText.mmss(lot.end - now)
                + " 后开奖，乖乖等着本姑娘临幸吧~♡"));
        plugin.getGacha().dispatch("title " + player.getName()
                + " title {\"text\":\"§a报名成功\",\"color\":\"green\"}");
        plugin.getGacha().dispatch("title " + player.getName()
                + " subtitle {\"text\":\"§e第 " + lot.round + " 期大乐透 · 已入场~♡\",\"color\":\"yellow\"}");
        return true;
    }

    public boolean hasJoined(Player player) {
        if (groupActive()) {
            return plugin.getGroup().hasJoinedLottery(player);
        }
        return lot().entered.containsKey(player.getUniqueId().toString());
    }

    public String phase(long now) {
        if (groupActive()) {
            return plugin.getGroup().lotteryPhase(now);
        }
        if (lot().end == 0L) {
            return "未初始化";
        }
        if (now >= lot().end) {
            return "待开奖";
        }
        if (now < lot().start) {
            return "等待报名";
        }
        return "报名中";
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

    public long currentEnd() {
        return groupActive() ? plugin.getGroup().currentLotteryEnd() : lot().end;
    }

    public String statusLine(long now) {
        if (groupActive()) {
            return plugin.getGroup().lotteryStatusLine(now);
        }
        GameData.Lottery lot = lot();
        return "§6[ckadmin] 大乐透第 " + lot.round + " 期 | " + phase(now) + " | 报名 " + lot.entered.size()
                + " 人 | 开奖 " + TimeText.clock(lot.end) + " | 预计名额 " + slotCount()
                + " (保底" + plugin.getSettings().lotteryMinSlots + ") | 下期 "
                + TimeText.clockShort(nextStart(now)) + "§r";
    }

    public boolean draw(long now) {
        if (groupActive()) {
            return plugin.getGroup().drawLottery(now);
        }
        GameData.Lottery lot = lot();
        List<Map.Entry<String, String>> entries = new ArrayList<Map.Entry<String, String>>(lot.entered.entrySet());
        int joined = entries.size();
        int roundNo = lot.round;
        if (entries.isEmpty()) {
            say(GachaService.PREFIX + " §d噗——§r第 §e" + roundNo + "§r 期一只报名的杂鱼都没有？"
                    + "§c不会吧不会吧§r，连报名都不会，你们这些杂鱼是摆设吗？"
                    + "§b特等奖「天选之人 · 清空全部扭曲」§r要超过 §e30§r 人才开，"
                    + "连人都凑不齐，§c哼，本姑娘才不稀罕~♡§r");
            plugin.getLogger().info("大乐透第 " + roundNo + " 期流局（无人报名）");
            initRound(now, false);
            return false;
        }

        List<BuffPick> hiPool = BuffPool.highTierPool();
        int slots = Math.max(plugin.getSettings().lotteryMinSlots,
                joined * plugin.getSettings().lotterySlotsPerEntry);
        Set<String> online = new HashSet<String>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            online.add(p.getUniqueId().toString());
        }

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

        List<PoolItem> cardPool = new ArrayList<PoolItem>(
                plugin.getPoolItems().byChannel(PoolItem.CHANNEL_LOTTERY));
        Map<String, List<DrawOutcome>> wins = new LinkedHashMap<String, List<DrawOutcome>>();
        for (Map.Entry<String, Integer> ce : counts.entrySet()) {
            String who = ce.getKey();
            Player p = online.contains(who) ? Bukkit.getPlayer(java.util.UUID.fromString(who)) : null;
            List<DrawOutcome> picks = new ArrayList<DrawOutcome>();
            wins.put(who, picks);
            for (int i = 0; i < ce.getValue(); i++) {
                DrawOutcome outcome;
                if (p != null && !cardPool.isEmpty()) {
                    int idx = random.nextInt(hiPool.size() + cardPool.size());
                    if (idx < hiPool.size()) {
                        outcome = new DrawOutcome(hiPool.get(idx), null);
                    } else {
                        PoolItem card = cardPool.remove(idx - hiPool.size());
                        outcome = new DrawOutcome(null, card);
                    }
                } else {
                    outcome = new DrawOutcome(hiPool.get(random.nextInt(hiPool.size())), null);
                }
                picks.add(outcome);
                if (p != null) {
                    try {
                        plugin.getGacha().grantOutcome(p, outcome, "大乐透", false, false);
                    } catch (Throwable t) {
                        plugin.getLogger().warning("大乐透发奖失败: " + nameById.get(who) + " " + t);
                    }
                }
            }
        }

        String chosen = null;
        if (joined > plugin.getSettings().lotterySpecialThreshold) {
            List<Map.Entry<String, String>> pool = new ArrayList<Map.Entry<String, String>>();
            for (Map.Entry<String, String> e : entries) {
                if (online.contains(e.getKey())) {
                    pool.add(e);
                }
            }
            if (pool.isEmpty()) {
                pool = entries;
            }
            Map.Entry<String, String> pick = pool.get(random.nextInt(pool.size()));
            chosen = pick.getValue();
            plugin.getGacha().dispatch("thaumcraft warp " + chosen + " set 0 ALL");
            plugin.getLogger().info("大乐透第 " + roundNo + " 期天选之人：" + chosen + "（已清空全部扭曲）");
        }

        say(GachaService.PREFIX + " §d★ 超 级 大 乐 透 开 奖 ★§r");
        say(GachaService.PREFIX + " §d嘻嘻§r，本期就 §e" + joined + "§r 只杂鱼报名，奖品 §c" + slots + "§r 份~ "
                + "§b本姑娘大发慈悲§r从报名杂鱼里乱抽，中几条全看你们的运气，"
                + "§c抽不中的杂鱼可别哭鼻子哦~♡§r");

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
                    names.append("、");
                }
                names.append(outcomeText(picks.get(j)));
            }
            String more = picks.size() > 3 ? " 等" + picks.size() + "件" : "";
            say(GachaService.PREFIX + " §b" + nameById.get(e.getKey()) + "§r §c×" + picks.size()
                    + "§r §e(" + names + more + ")§r");
        }

        if (chosen != null) {
            say(GachaService.PREFIX + " §d★ 天选之人：§f" + chosen + "§r §d★ §b诶嘿~ 就你啦杂鱼！§r"
                    + "§a本姑娘今天心情好，大发慈悲把你身上的扭曲全清了§r，"
                    + "§c还不快双手合十谢谢本姑娘~♡§r");
            Player p = Bukkit.getPlayerExact(chosen);
            if (p != null) {
                p.sendMessage(Text.c("&d[大乐透] ★ 天选之人 ★ §b诶嘿~§r 杂鱼你就是本期的天选之人！"
                        + "§a本姑娘大发慈悲，把你身上的扭曲全清了§r，§c还不快感恩戴德~♡§r"));
            }
        } else {
            say(GachaService.PREFIX + " §d诶——？§r本期才 §e" + joined + "§r 只杂鱼报名，"
                    + "§b特等奖「天选之人 · 清空全部扭曲」§r要超过 §e30§r 人才能开哦？"
                    + "§c连人数都凑不齐，你们这些杂鱼真是没用呢~§r "
                    + "§a下期多叫点杂鱼朋友来，本姑娘心情好就大发慈悲开一次~♡§r");
        }

        for (Map.Entry<String, List<DrawOutcome>> e : wins.entrySet()) {
            Player p = Bukkit.getPlayer(java.util.UUID.fromString(e.getKey()));
            if (p == null) {
                continue;
            }
            List<DrawOutcome> picks = e.getValue();
            StringBuilder lines = new StringBuilder();
            for (int i = 0; i < picks.size() && i < 10; i++) {
                if (i > 0) {
                    lines.append("、");
                }
                lines.append(outcomeText(picks.get(i)));
            }
            if (picks.size() > 10) {
                lines.append(" 等").append(picks.size()).append("件");
            }
            p.sendMessage(Text.c("&a[大乐透] §b诶嘿~§r 杂鱼你中了 §e" + picks.size() + "§r 条！§f" + lines
                    + "§r §d本姑娘大发慈悲赏你的§r，§c还不快磕头谢恩，嘻嘻~♡§r"));
        }

        plugin.getLogger().info("大乐透第 " + roundNo + " 期开奖：" + joined + " 人报名，" + slots + " 个名额，"
                + wins.size() + " 人中奖");
        initRound(now, false);
        return true;
    }

    private static String outcomeText(DrawOutcome outcome) {
        if (outcome.isCard()) {
            return outcome.card.tier.getLabel() + " " + outcome.card.describe() + "（" + outcome.card.donorName + " 投稿）";
        }
        return outcome.pick.tier.getLabel() + " " + outcome.pick.name;
    }

}
