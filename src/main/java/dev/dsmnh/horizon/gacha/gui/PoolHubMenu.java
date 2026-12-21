package dev.dsmnh.horizon.gacha.gui;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.PoolItem;
import dev.dsmnh.horizon.gacha.service.PoolItemService;

/** 奖池投稿中心：投稿入口、两类奖池列表、我的投稿。 */
public final class PoolHubMenu extends BaseMenu {

    public PoolHubMenu(HorizonGachaPlugin plugin, Player viewer) {
        super(plugin, viewer, "§6奖池投稿");
        render();
    }

    private void render() {
        for (int i = 0; i < SIZE; i++) {
            put(i, Icons.border());
        }
        int gachaCount = plugin.getPoolItems().countChannel(PoolItem.CHANNEL_GACHA);
        int lotteryCount = plugin.getPoolItems().countChannel(PoolItem.CHANNEL_LOTTERY);
        put(10, Icons.make(Material.GOLD_INGOT, 0, "§6放进抽卡池",
                "§7把物品放进抽卡池，选择 SSR / S / A / B / C / D / E 档。",
                "§7抽卡时按档位概率抽中，抽中的人拿走物品。",
                "§7每个格子算一个独立奖池物品。",
                "§7当前抽卡池：§e" + gachaCount + "§7 格玩家投稿",
                "",
                "§e点击进入投稿页"));
        put(12, Icons.make(Material.GOLD_BLOCK, 0, "§6放进大乐透池",
                "§7把物品放进大乐透奖池，只能选 SSR / S / A / B 档。",
                "§7大乐透开奖时按高档池规则抽取。",
                "§7当前大乐透池：§e" + lotteryCount + "§7 格玩家投稿",
                "",
                "§e点击进入投稿页"));
        put(14, Icons.make(Material.PAPER, 0, "§e抽卡池列表",
                "§7查看玩家放进抽卡池的物品。",
                "§7点击条目会在聊天栏显示物品名称。",
                "§7当前共 §e" + gachaCount + "§7 格",
                "",
                "§e点击查看"));
        put(16, Icons.make(Material.PAPER, 0, "§e大乐透池列表",
                "§7查看玩家放进大乐透池的物品。",
                "§7点击条目会在聊天栏显示物品名称。",
                "§7当前共 §e" + lotteryCount + "§7 格",
                "",
                "§e点击查看"));
        put(28, Icons.make(Material.BOOK, 0, "§b我的投稿",
                "§7查看自己放进去、还没被抽中的物品。",
                "§7右键可以撤回，物品会退回。",
                "",
                "§e点击查看"));
        put(45, Icons.arrow());
        put(49, Icons.close());
        put(53, Icons.refresh());
    }

    @Override
    protected void onClick(InventoryClickEvent event) {
        int raw = event.getRawSlot();
        if (raw == 10) {
            new PoolSubmitMenu(plugin, viewer, PoolItem.CHANNEL_GACHA).open();
        } else if (raw == 12) {
            new PoolSubmitMenu(plugin, viewer, PoolItem.CHANNEL_LOTTERY).open();
        } else if (raw == 14) {
            new PoolListMenu(plugin, viewer, PoolItem.CHANNEL_GACHA, 0).open();
        } else if (raw == 16) {
            new PoolListMenu(plugin, viewer, PoolItem.CHANNEL_LOTTERY, 0).open();
        } else if (raw == 28) {
            new MyPoolMenu(plugin, viewer, 0).open();
        } else if (raw == 45) {
            new HubMenu(plugin, viewer).open();
        } else if (raw == 49) {
            viewer.closeInventory();
        } else if (raw == 53) {
            render();
        }
    }
}
