package dev.dsmnh.horizon.gacha.gui;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;

import dev.dsmnh.horizon.gacha.GachaSettings;
import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.GameData;
import dev.dsmnh.horizon.gacha.util.Messages;
import dev.dsmnh.horizon.gacha.util.TimeText;

/** 玩家输入 /ck 打开的主菜单。图标全部是原版物品，显示名写清对应功能。 */
public final class HubMenu extends BaseMenu {

    public HubMenu(HorizonGachaPlugin plugin, Player viewer) {
        super(plugin, viewer, plugin.getMessages().get("hub.title"));
        render();
    }

    private void render() {
        Messages msg = plugin.getMessages();
        for (int i = 0; i < SIZE; i++) {
            put(i, Icons.border());
        }
        GachaSettings s = plugin.getSettings();
        GameData d = plugin.getData();

        put(10, Icons.make(Material.GOLD_INGOT, 0, msg.get("hub.red.name"), msg.list("hub.red.lore")));
        int active = plugin.getRedEnvelopes().activeCount();
        put(12, Icons.make(Material.CHEST, 0, msg.get("hub.grab.name"), msg.list("hub.grab.lore", "active", active)));
        put(14, Icons.make(Material.BOOK, 0, msg.get("hub.my.name"), msg.list("hub.my.lore")));
        put(16, Icons.make(Material.NAME_TAG, 0, msg.get("hub.pool.name"), msg.list("hub.pool.lore",
                "gacha", plugin.getPoolItems().countChannel("gacha"),
                "lottery", plugin.getPoolItems().countChannel("lottery"))));

        int used = plugin.getGacha().usedToday(viewer);
        int remain = Math.max(0, s.dailyLimit - used);
        long cd = plugin.getGacha().cooldownLeftMillis(viewer);
        List<String> drawLore = new ArrayList<String>(msg.list("hub.draw.lore.base",
                "daily", s.dailyLimit, "cooldown", s.selfCooldownSeconds, "remain", remain));
        if (cd > 0L) {
            drawLore.add(msg.get("hub.draw.lore.cooling", "seconds", (cd + 999L) / 1000L));
        } else {
            drawLore.add(msg.get("hub.draw.lore.ready"));
        }
        drawLore.add(msg.get("hub.draw.lore.tip"));
        put(29, Icons.make(Material.NETHER_STAR, 0, msg.get("hub.draw.name"), drawLore));
        put(30, Icons.make(Material.NAME_TAG, 0, msg.get("hub.gift.name"), msg.list("hub.gift.lore")));

        long now = System.currentTimeMillis();
        int roundNo = plugin.getLottery().currentRoundNo();
        long lotEnd = plugin.getLottery().currentEnd();
        List<String> lotLore = new ArrayList<String>(msg.list("hub.lottery.lore.base",
                "round", roundNo, "phase", plugin.getLottery().phase(now),
                "entered", plugin.getLottery().enteredCount(), "slots", plugin.getLottery().slotCount(),
                "cards", plugin.getPoolItems().countChannel("lottery")));
        if (lotEnd > 0L) {
            lotLore.add(msg.get("hub.lottery.lore.time", "time", TimeText.clock(lotEnd)));
        } else {
            lotLore.add(msg.get("hub.lottery.lore.uninit"));
        }
        put(31, Icons.make(Material.GOLD_BLOCK, 0, msg.get("hub.lottery.name"), lotLore));
        put(33, Icons.make(Material.DIAMOND, 0, msg.get("hub.board.name"), msg.list("hub.board.lore")));
        boolean online = plugin.getGacha().findTargetPlayer() != null;
        String targetText = d.target == null || d.target.trim().isEmpty() ? msg.get("common.unset") : d.target;
        put(35, Icons.make(Material.WATCH, 0, msg.get("hub.status.name"), msg.list("hub.status.lore",
                "state", d.enabled ? msg.get("common.on") : msg.get("common.off"),
                "left", plugin.getGacha().leftText(), "target", targetText,
                "online", online ? msg.get("common.online") : msg.get("common.offline"),
                "afk", d.afk ? msg.get("common.yes_afk") : msg.get("common.no"),
                "count", d.count)));
        put(45, Icons.make(Material.PAPER, 0, msg.get("hub.help.name"), msg.list("hub.help.lore")));
        put(47, Icons.make(Material.BOOK, 0, msg.get("hub.cmdhelp.name"), msg.list("hub.cmdhelp.lore")));
        put(49, Icons.make(Material.REDSTONE_BLOCK, 0, msg.get("common.close.name")));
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
        } else if (raw == 30) {
            new GiftSelectMenu(plugin, viewer, 0).open();
        } else if (raw == 31) {
            new LotteryMenu(plugin, viewer).open();
        } else if (raw == 33) {
            new BoardMenu(plugin, viewer).open();
        } else if (raw == 35) {
            new StatusMenu(plugin, viewer).open();
        } else if (raw == 45) {
            viewer.closeInventory();
            Messages msg = plugin.getMessages();
            viewer.sendMessage(msg.get("hub.help.header"));
            for (String line : msg.list("hub.help.lines",
                    "daily", plugin.getSettings().dailyLimit,
                    "cooldown", plugin.getSettings().selfCooldownSeconds)) {
                viewer.sendMessage(line);
            }
        } else if (raw == 47) {
            viewer.closeInventory();
            Messages msg = plugin.getMessages();
            viewer.sendMessage(msg.get("hub.cmdhelp.header"));
            for (String line : msg.list("hub.cmdhelp.lines")) {
                viewer.sendMessage(line);
            }
        } else if (raw == 49) {
            viewer.closeInventory();
        }
    }
}
