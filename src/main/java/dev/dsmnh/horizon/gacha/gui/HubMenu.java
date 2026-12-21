package dev.dsmnh.horizon.gacha.gui;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;

import dev.dsmnh.horizon.gacha.GachaSettings;
import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.GameData;
import dev.dsmnh.horizon.gacha.util.TimeText;

/** 玩家输入 /红包 打开的主菜单。图标全部是原版物品，显示名写清对应功能。 */
public final class HubMenu extends BaseMenu {

    public HubMenu(HorizonGachaPlugin plugin, Player viewer) {
        super(plugin, viewer, "§8鲸鱼娘 · 抽卡与红包");
        render();
    }

    private void render() {
        for (int i = 0; i < SIZE; i++) {
            put(i, Icons.border());
        }
        GachaSettings s = plugin.getSettings();
        GameData d = plugin.getData();

        put(10, Icons.make(Material.GOLD_INGOT, 0, "§6塞红包",
                "§7把背包里的物品塞进红包，",
                "§7设好份数和分配方式，全服来抢。",
                "§7塞的是物品，不是金额。",
                "",
                "§e点击打开塞红包界面"));
        int active = plugin.getRedEnvelopes().activeCount();
        put(12, Icons.make(Material.CHEST, 0, "§a抢红包",
                "§7红包大厅里现在有 §e" + active + "§7 个红包可以抢。",
                "§7点一份，手快有手慢无。",
                "",
                "§e点击进入红包大厅"));
        put(14, Icons.make(Material.BOOK, 0, "§b我的红包",
                "§7查看我塞出的红包和抢到的记录。",
                "§7可以撤回还没被抢完的红包。",
                "",
                "§e点击查看"));
        int used = plugin.getGacha().usedToday(viewer);
        int remain = Math.max(0, s.dailyLimit - used);
        long cd = plugin.getGacha().cooldownLeftMillis(viewer);
        put(16, Icons.make(Material.NAME_TAG, 0, "§d奖池投稿",
                "§7把自己背包里的物品放进抽卡池或大乐透池。",
                "§7每个格子算一个独立奖池物品，选好档位后确认放入。",
                "§7抽卡池当前 §e" + plugin.getPoolItems().countChannel("gacha") + "§7 格投稿",
                "§7大乐透池当前 §e" + plugin.getPoolItems().countChannel("lottery") + "§7 格投稿",
                "",
                "§e点击进入奖池投稿"));
        put(29, Icons.make(Material.NETHER_STAR, 0, "§d抽卡",
                "§7每日 §e" + s.dailyLimit + "§7 次，冷却 §e" + s.selfCooldownSeconds + "§7 秒。",
                "§7今日剩余：§e" + remain + "§7 次",
                cd > 0L ? "§7冷却中：§e" + ((cd + 999L) / 1000L) + "§7 秒后可用" : "§a现在就可以抽",
                "§7奖池内含内置 buff 与玩家投稿物品",
                "",
                "§e点击立即抽一次"));

        long now = System.currentTimeMillis();
        int roundNo = plugin.getLottery().currentRoundNo();
        long lotEnd = plugin.getLottery().currentEnd();
        put(31, Icons.make(Material.GOLD_BLOCK, 0, "§6超级大乐透",
                "§7第 §e" + roundNo + "§7 期 · §e" + plugin.getLottery().phase(now),
                "§7报名 §e" + plugin.getLottery().enteredCount() + "§7 人 · 奖池 §e" + plugin.getLottery().slotCount() + "§7 条",
                "§7玩家投稿 §e" + plugin.getPoolItems().countChannel("lottery") + "§7 格",
                lotEnd > 0L ? "§7开奖：§e" + TimeText.clock(lotEnd) : "§7尚未初始化",
                "",
                "§e点击查看 / 报名"));
        put(33, Icons.make(Material.DIAMOND, 0, "§e欧皇榜",
                "§7按抽卡分级算欧皇分：",
                "§7SSR 500 · S 200 · A 100 · B 50",
                "§7C 20 · D 10 · E 5",
                "",
                "§e点击查看前 8 名"));
        boolean online = plugin.getGacha().findTargetPlayer() != null;
        String targetText = d.target == null || d.target.trim().isEmpty() ? "未设置" : d.target;
        put(35, Icons.make(Material.WATCH, 0, "§7定时抽卡 · 活动状态",
                "§7状态：§e" + (d.enabled ? "开启" : "关闭") + "§7 · §e" + plugin.getGacha().leftText(),
                "§7目标：§f" + targetText + "§7（" + (online ? "在线" : "未在线") + "）",
                "§7AFK：§f" + (d.afk ? "是（暂停开奖）" : "否"),
                "§7已开奖 §e" + d.count + "§7 次",
                "",
                "§e点击查看完整状态"));
        put(45, Icons.make(Material.PAPER, 0, "§7玩法说明",
                "§7发送 §e抽卡§7 或 §e/抽卡§7：自助抽一次（每日限次）",
                "§7发送 §e参加§7 或 §e/参加§7：报名大乐透",
                "§7聊天栏输入 §e排行榜§7：公屏看欧皇榜",
                "",
                "§e点击在聊天栏查看详细说明"));
        put(49, Icons.close());
    }

    @Override
    protected void onClick(InventoryClickEvent event) {
        int raw = event.getRawSlot();
        if (raw < 0 || raw >= SIZE) {
            return;
        }
        if (raw == 10) {
            new EnvelopeEditMenu(plugin, viewer).open();
        } else if (raw == 12) {
            new EnvelopeLobbyMenu(plugin, viewer, 0).open();
        } else if (raw == 14) {
            new MyEnvelopesMenu(plugin, viewer, 0).open();
        } else if (raw == 16) {
            new PoolHubMenu(plugin, viewer).open();
        } else if (raw == 29) {
            plugin.getGacha().selfDraw(viewer);
            render();
        } else if (raw == 31) {
            new LotteryMenu(plugin, viewer).open();
        } else if (raw == 33) {
            new BoardMenu(plugin, viewer).open();
        } else if (raw == 35) {
            new StatusMenu(plugin, viewer).open();
        } else if (raw == 45) {
            viewer.closeInventory();
            viewer.sendMessage(new String[]{
                "§6===== 鲸鱼娘 · 抽卡与红包 玩法说明 =====",
                "§7· §e/ck§7（别名 hb、redpacket、redbag、hongbao、红包）：打开主菜单。",
                "§7· §6塞红包§7：放入物品 → 调份数 / 分配方式 → 确认。只塞物品，不塞金额。",
                "§7· §a抢红包§7：大厅里点一个红包，随机抢一份。每人每个红包只能抢一份。",
                "§7· §b我的红包§7：查看我塞出去的红包；塞红包的人可以撤回未领的份。",
                "§7· §d奖池投稿§7：把物品放进抽卡池或大乐透池，每个格子算一个独立奖池物品，点档位图标选择档位。",
                "§7· 奖池物品列表只显示占位图标，点击条目会把物品名称发送到聊天栏。",
                "§7· 发送 §e抽卡§7 或 §e/抽卡§7：每日 " + plugin.getSettings().dailyLimit + " 次，冷却 "
                    + plugin.getSettings().selfCooldownSeconds + " 秒。",
                "§7· 发送 §e参加§7 或 §e/参加§7：报名超级大乐透；输入 §e排行榜§7：查看欧皇榜。",
                "§7· 管理员命令 §e/ckadmin§7：status、on、off、now、extend、end、target、afk、lottery、cards、stats 等。"
            });
        } else if (raw == 49) {
            viewer.closeInventory();
        }
    }
}
