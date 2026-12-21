package dev.dsmnh.horizon.gacha.gui;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.Material;
import org.bukkit.event.inventory.InventoryClickEvent;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.GameData;
import dev.dsmnh.horizon.gacha.model.BuffPool;
import dev.dsmnh.horizon.gacha.model.Tier;
import dev.dsmnh.horizon.gacha.service.PoolItemService;
import dev.dsmnh.horizon.gacha.util.TimeText;

/** 活动状态页：定时抽卡、大乐透、红包与抽卡池的概率一览。 */
public final class StatusMenu extends BaseMenu {

    public StatusMenu(HorizonGachaPlugin plugin, org.bukkit.entity.Player viewer) {
        super(plugin, viewer, "§7活动状态");
        render();
    }

    private void render() {
        for (int i = 0; i < SIZE; i++) {
            put(i, Icons.border());
        }
        long now = System.currentTimeMillis();
        GameData d = plugin.getData();
        boolean online = plugin.getGacha().findTargetPlayer() != null;
        List<String> watchLore = new ArrayList<String>();
        watchLore.add("§7状态：" + (d.enabled ? "§a开启" : "§c关闭"));
        String targetText = d.target == null || d.target.trim().isEmpty() ? "未设置" : d.target;
        watchLore.add("§7目标：§f" + targetText + "§7（" + (online ? "在线" : "未在线") + "）");
        watchLore.add("§7AFK：§f" + (d.afk ? "是（暂停开奖）" : "否"));
        watchLore.add("§7" + plugin.getGacha().leftText());
        watchLore.add("§7每 §e" + plugin.getSettings().intervalSeconds + "§7 秒开一次 · 每次 buff 持续 §e"
                + plugin.getSettings().durationSeconds + "§7 秒");
        watchLore.add("§7已开奖：§e" + d.count + "§7 次");
        put(11, Icons.make(Material.WATCH, 0, "§e定时抽卡", watchLore.toArray(new String[watchLore.size()])));

        List<String> hist = new ArrayList<String>();
        int shown = 0;
        for (String line : d.history) {
            if (shown >= 8) {
                break;
            }
            hist.add("§7" + line);
            shown++;
        }
        if (hist.isEmpty()) {
            hist.add("§8还没有开奖记录");
        } else if (d.history.size() > shown) {
            hist.add("§7… 还有 §e" + (d.history.size() - shown) + "§7 条（管理员用 /ckadmin log 查看）");
        }
        put(13, Icons.make(Material.BOOK, 0, "§7最近开奖记录", hist.toArray(new String[hist.size()])));

        List<String> poolLore = new ArrayList<String>();
        poolLore.add("§7内置 §e" + BuffPool.all().size() + "§7 条 + 玩家投稿 §e"
                + plugin.getPoolItems().countChannel("gacha") + "§7 格。先按档位权重抽档，再在档内等概率抽 1 条：");
        for (Tier tier : Tier.values()) {
            int cards = plugin.getPoolItems().countChannelTier("gacha", tier);
            poolLore.add(tier.getDisplay() + "§7：内置 §e" + BuffPool.forTier(tier).size() + "§7 条 + 投稿 §e"
                    + cards + "§7 格 · 权重 §e" + tier.getWeight() + "%§7 · 每条约 §e"
                    + PoolItemService.formatPercent((tier.getWeight() / 100.0D)
                            / Math.max(1, BuffPool.forTier(tier).size() + cards)));
        }
        poolLore.add("§7点击打开奖池投稿");
        put(15, Icons.make(Material.EXP_BOTTLE, 0, "§d抽卡池与概率", poolLore.toArray(new String[poolLore.size()])));

        put(17, Icons.make(Material.NAME_TAG, 0, "§7最近一次开奖",
                d.last == null || d.last.isEmpty() ? "§8尚未开奖" : "§f" + d.last));

        long lotEnd = plugin.getLottery().currentEnd();
        put(29, Icons.make(Material.GOLD_BLOCK, 0, "§6大乐透 · 第 " + plugin.getLottery().currentRoundNo() + " 期",
                "§7阶段：§e" + plugin.getLottery().phase(now),
                "§7报名：§e" + plugin.getLottery().enteredCount() + "§7 人 · 名额 §e" + plugin.getLottery().slotCount(),
                lotEnd > 0L ? "§7开奖：§e" + TimeText.clock(lotEnd) : "§7尚未初始化",
                "§e点击打开大乐透"));

        int related = plugin.getRedEnvelopes().relatedEnvelopes(viewer).size();
        put(31, Icons.make(Material.CHEST, 0, "§6物品红包",
                "§7大厅可抢：§e" + plugin.getRedEnvelopes().activeCount() + "§7 个",
                "§7与我有关的记录：§e" + related + "§7 条",
                "§7过期未领的份数自动退回给塞红包的人。",
                "§e点击打开红包大厅"));

        put(33, Icons.make(Material.PAPER, 0, "§7规则速览",
                "§7发送 §e抽卡§7 或 §e/抽卡§7：每日 " + plugin.getSettings().dailyLimit + " 次，冷却 "
                        + plugin.getSettings().selfCooldownSeconds + " 秒；",
                "§7菜单里的「抽卡」与聊天「抽卡」共用次数。",
                "§7发送 §e参加§7 或 §e/参加§7：报名大乐透；输入 §e排行榜§7：看欧皇榜。",
                "§7定时开奖每 " + plugin.getSettings().intervalSeconds + " 秒对目标玩家开一次；",
                "§7目标 AFK 时暂停；到期自动停止，需管理员 /ckadmin extend 续场。"));

        if (viewer.hasPermission("horizongacha.admin")) {
            put(49, Icons.make(Material.COMMAND_MINECART, 0, "§c管理员命令",
                    "§7点击在聊天栏查看 /ckadmin 子命令列表。"));
        }
        put(45, Icons.arrow());
        put(53, Icons.refresh());
    }

    @Override
    protected void onClick(InventoryClickEvent event) {
        int raw = event.getRawSlot();
        if (raw == 15) {
            new PoolHubMenu(plugin, viewer).open();
        } else if (raw == 29) {
            new LotteryMenu(plugin, viewer).open();
        } else if (raw == 31) {
            new EnvelopeLobbyMenu(plugin, viewer, 0).open();
        } else if (raw == 45) {
            new HubMenu(plugin, viewer).open();
        } else if (raw == 53) {
            render();
        } else if (raw == 49 && viewer.hasPermission("horizongacha.admin")) {
            viewer.closeInventory();
            viewer.sendMessage(new String[]{
                "§6===== HorizonGacha 管理员命令 =====",
                "§7/ckadmin status | on | off | now | clear | log | rank",
                "§7/ckadmin time | extend [分钟] | end | target <玩家名|auto>",
                "§7/ckadmin afk [on|off] | lottery [start|draw] | cards | stats | reload"
            });
        }
    }
}
