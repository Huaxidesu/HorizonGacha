package dev.dsmnh.horizon.gacha.gui;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.PoolItem;
import dev.dsmnh.horizon.gacha.util.Messages;

/** 奖池投稿中心：投稿入口、两类奖池列表、我的投稿。 */
public final class PoolHubMenu extends BaseMenu {

    public PoolHubMenu(HorizonGachaPlugin plugin, Player viewer) {
        super(plugin, viewer, plugin.getMessages().get("poolhub.title"));
        render();
    }

    private void render() {
        Messages msg = plugin.getMessages();
        for (int i = 0; i < SIZE; i++) {
            put(i, Icons.border());
        }
        int gachaCount = plugin.getPoolItems().countChannel(PoolItem.CHANNEL_GACHA);
        int lotteryCount = plugin.getPoolItems().countChannel(PoolItem.CHANNEL_LOTTERY);
        put(10, Icons.make(Material.GOLD_INGOT, 0, msg.get("poolhub.gacha.name"),
                msg.list("poolhub.gacha.lore", "count", gachaCount)));
        put(12, Icons.make(Material.GOLD_BLOCK, 0, msg.get("poolhub.lottery.name"),
                msg.list("poolhub.lottery.lore", "count", lotteryCount)));
        put(14, Icons.make(Material.PAPER, 0, msg.get("poolhub.list.gacha.name"),
                msg.list("poolhub.list.gacha.lore", "count", gachaCount)));
        put(16, Icons.make(Material.PAPER, 0, msg.get("poolhub.list.lottery.name"),
                msg.list("poolhub.list.lottery.lore", "count", lotteryCount)));
        put(28, Icons.make(Material.BOOK, 0, msg.get("poolhub.my.name"), msg.list("poolhub.my.lore")));
        put(45, Icons.arrow(msg));
        put(49, Icons.close(msg));
        put(53, Icons.refresh(msg));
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
