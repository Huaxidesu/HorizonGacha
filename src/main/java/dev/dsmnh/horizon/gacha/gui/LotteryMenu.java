package dev.dsmnh.horizon.gacha.gui;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.Material;
import org.bukkit.event.inventory.InventoryClickEvent;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.GameData;
import dev.dsmnh.horizon.gacha.model.BuffPool;
import dev.dsmnh.horizon.gacha.util.TimeText;

/** 超级大乐透菜单：查看本期、报名、已报名名单和天选之人条件。 */
public final class LotteryMenu extends BaseMenu {

    public LotteryMenu(HorizonGachaPlugin plugin, org.bukkit.entity.Player viewer) {
        super(plugin, viewer, "§6超级大乐透");
        render();
    }

    private void render() {
        for (int i = 0; i < SIZE; i++) {
            put(i, Icons.border());
        }
        long now = System.currentTimeMillis();
        GameData.Lottery lot = plugin.getData().lottery;
        int joined = lot.entered.size();
        int slots = plugin.getLottery().slotCount();
        String phase = plugin.getLottery().phase(now);
        String uid = viewer.getUniqueId().toString();
        boolean mine = lot.entered.containsKey(uid);

        List<String> headerLore = new ArrayList<String>();
        headerLore.add("§7阶段：§e" + phase);
        if (lot.end > 0L) {
            headerLore.add(now >= lot.end ? "§7开奖：§e待开奖"
                    : "§7开奖：§e" + TimeText.clock(lot.end) + "§7（还剩 §e" + TimeText.mmss(lot.end - now) + "§7）");
        }
        headerLore.add("§7报名人数：§e" + joined + "§7 人");
        headerLore.add("§7本期名额：§e" + slots + "§7 条（保底 " + plugin.getSettings().lotteryMinSlots + "）");
        int cards = plugin.getPoolItems().countChannel("lottery");
        headerLore.add("§7奖池：§dSSR§7 / §6S§7 / §cA§7 / §5B§7 四个高档，内置 §e" + BuffPool.highTierPool().size() + "§7 条 + 玩家投稿 §e" + cards + "§7 格");
        headerLore.add("§7每 §e" + plugin.getSettings().lotteryPeriodHours + "§7 小时一期，从报名者中有放回随机。");
        put(4, Icons.make(Material.GOLD_BLOCK, 0, "§6超级大乐透 · 第 " + lot.round + " 期",
                headerLore.toArray(new String[headerLore.size()])));

        if (mine) {
            put(20, Icons.make(Material.EMERALD_BLOCK, 0, "§a已报名 · 等待开奖",
                    "§7你已在第 " + lot.round + " 期名单里。",
                    "§7开奖时每个名额都会从报名者里有放回抽取。"));
        } else if (lot.end == 0L || now < lot.start || now >= lot.end) {
            put(20, Icons.make(Material.REDSTONE_BLOCK, 0, "§c现在不在报名期",
                    "§7下一期开始：§e" + TimeText.clockShort(plugin.getLottery().nextStart(now)),
                    "§7报名方式：开期后发送 §e参加§7 或 §e/参加§7，或点这里。"));
        } else {
            put(20, Icons.make(Material.EMERALD_BLOCK, 0, "§a点击报名参加",
                    "§7报名后即可参与本期开奖。",
                    "§7也可以直接发送 §e参加§7 或 §e/参加§7。"));
        }

        List<String> names = new ArrayList<String>(lot.entered.values());
        List<String> listLore = new ArrayList<String>();
        if (names.isEmpty()) {
            listLore.add("§7还没有人报名，快来抢第一个位置~");
        } else {
            StringBuilder line = new StringBuilder();
            int shown = 0;
            for (String name : names) {
                if (shown >= 40) {
                    break;
                }
                if (shown > 0 && shown % 6 == 0) {
                    listLore.add("§f" + line);
                    line = new StringBuilder();
                } else if (shown > 0) {
                    line.append("§7、");
                }
                line.append(name);
                shown++;
            }
            if (line.length() > 0) {
                listLore.add("§f" + line);
            }
            if (names.size() > shown) {
                listLore.add("§7… 还有 §e" + (names.size() - shown) + "§7 人");
            }
        }
        put(22, Icons.make(Material.BOOK, 0, "§e已报名名单 §7（" + joined + " 人）",
                listLore.toArray(new String[listLore.size()])));

        int threshold = plugin.getSettings().lotterySpecialThreshold;
        List<String> specialLore = new ArrayList<String>();
        specialLore.add("§7报名人数超过 §e" + threshold + "§7 时，额外抽 1 名「天选之人」，");
        specialLore.add("§7清空 TA 的全部神秘时代扭曲（thaumcraft warp set 0 ALL）。");
        specialLore.add("§7当前：§e" + joined + "§7 人 / 阈值 §e" + threshold + "§7 人");
        put(24, Icons.make(Material.NETHER_STAR, 0, "§d天选之人（特等奖）",
                specialLore.toArray(new String[specialLore.size()])));

        put(40, Icons.make(Material.GOLD_INGOT, 0, "§7开奖规则",
                "§7名额 = max(§e" + plugin.getSettings().lotteryMinSlots + "§7, 报名人数 × §e"
                        + plugin.getSettings().lotterySlotsPerEntry + "§7)",
                "§7每个名额从所有报名者中独立随机（有放回），",
                "§7因此同一人可能中多条。",
                "§7开奖结果只在公屏公布前 3 名，中奖明细私聊。"));
        put(42, Icons.make(Material.NAME_TAG, 0, "§d大乐透奖池投稿",
                "§7把物品放进大乐透奖池，只能选 SSR / S / A / B 档。",
                "§7当前大乐透池有 §e" + cards + "§7 格玩家投稿。",
                "",
                "§e点击进入投稿"));
        put(45, Icons.arrow());
        put(53, Icons.refresh());
    }

    @Override
    protected void onClick(InventoryClickEvent event) {
        int raw = event.getRawSlot();
        if (raw == 20) {
            plugin.getLottery().join(viewer);
            render();
        } else if (raw == 42) {
            new PoolHubMenu(plugin, viewer).open();
        } else if (raw == 45) {
            new HubMenu(plugin, viewer).open();
        } else if (raw == 53) {
            render();
        }
    }
}
