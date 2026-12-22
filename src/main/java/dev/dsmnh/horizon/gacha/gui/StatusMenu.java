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
import dev.dsmnh.horizon.gacha.util.Messages;
import dev.dsmnh.horizon.gacha.util.TimeText;

/** 活动状态页：定时抽卡、大乐透、红包与抽卡池的概率一览。 */
public final class StatusMenu extends BaseMenu {

    public StatusMenu(HorizonGachaPlugin plugin, org.bukkit.entity.Player viewer) {
        super(plugin, viewer, plugin.getMessages().get("status.title"));
        render();
    }

    private void render() {
        Messages msg = plugin.getMessages();
        for (int i = 0; i < SIZE; i++) {
            put(i, Icons.border());
        }
        long now = System.currentTimeMillis();
        GameData d = plugin.getData();
        boolean online = plugin.getGacha().findTargetPlayer() != null;
        String targetText = d.target == null || d.target.trim().isEmpty() ? msg.get("common.unset") : d.target;
        put(11, Icons.make(Material.WATCH, 0, msg.get("status.watch.name"), msg.list("status.watch.lore",
                "state", d.enabled ? msg.get("common.on") : msg.get("common.off"),
                "target", targetText, "online", online ? msg.get("common.online") : msg.get("common.offline"),
                "afk", d.afk ? msg.get("common.yes_afk") : msg.get("common.no"),
                "left", plugin.getGacha().leftText(), "interval", plugin.getSettings().intervalSeconds,
                "duration", plugin.getSettings().durationSeconds, "count", d.count)));

        List<String> hist = new ArrayList<String>();
        int shown = 0;
        for (String line : d.history) {
            if (shown >= 8) {
                break;
            }
            hist.add(msg.get("status.history.line", "line", line));
            shown++;
        }
        if (hist.isEmpty()) {
            hist.add(msg.get("status.history.empty"));
        } else if (d.history.size() > shown) {
            hist.add(msg.get("status.history.more", "count", d.history.size() - shown));
        }
        put(13, Icons.make(Material.BOOK, 0, msg.get("status.history.name"), hist));

        List<String> poolLore = new ArrayList<String>();
        poolLore.add(msg.get("status.pool.intro", "builtin", BuffPool.all().size(),
                "cards", plugin.getPoolItems().countChannel("gacha")));
        for (Tier tier : Tier.values()) {
            int cards = plugin.getPoolItems().countChannelTier("gacha", tier);
            poolLore.add(msg.get("status.pool.line", "tier", tier.getDisplay(),
                    "builtin", BuffPool.forTier(tier).size(), "cards", cards, "weight", tier.getWeight(),
                    "chance", PoolItemService.formatPercent((tier.getWeight() / 100.0D)
                            / Math.max(1, BuffPool.forTier(tier).size() + cards))));
        }
        poolLore.add(msg.get("status.pool.click"));
        put(15, Icons.make(Material.EXP_BOTTLE, 0, msg.get("status.pool.name"), poolLore));

        put(17, Icons.make(Material.NAME_TAG, 0, msg.get("status.last.name"),
                d.last == null || d.last.isEmpty() ? msg.get("status.last.empty") : msg.get("status.last.value", "line", d.last)));

        long lotEnd = plugin.getLottery().currentEnd();
        List<String> lotLore = new ArrayList<String>(msg.list("status.lottery.lore.base",
                "phase", plugin.getLottery().phase(now), "entered", plugin.getLottery().enteredCount(),
                "slots", plugin.getLottery().slotCount()));
        if (lotEnd > 0L) {
            lotLore.add(msg.get("status.lottery.lore.time", "time", TimeText.clock(lotEnd)));
        } else {
            lotLore.add(msg.get("status.lottery.lore.uninit"));
        }
        lotLore.add(msg.get("status.lottery.lore.click"));
        put(29, Icons.make(Material.GOLD_BLOCK, 0, msg.get("status.lottery.name", "round", plugin.getLottery().currentRoundNo()), lotLore));

        int related = plugin.getRedEnvelopes().relatedEnvelopes(viewer).size();
        put(31, Icons.make(Material.CHEST, 0, msg.get("status.red.name"), msg.list("status.red.lore",
                "active", plugin.getRedEnvelopes().activeCount(), "related", related)));

        put(33, Icons.make(Material.PAPER, 0, msg.get("status.rules.name"), msg.list("status.rules.lore",
                "daily", plugin.getSettings().dailyLimit, "cooldown", plugin.getSettings().selfCooldownSeconds,
                "interval", plugin.getSettings().intervalSeconds)));

        if (viewer.hasPermission("horizongacha.admin")) {
            put(49, Icons.make(Material.COMMAND_MINECART, 0, msg.get("status.admin.name"), msg.list("status.admin.lore")));
        }
        put(45, Icons.arrow(msg));
        put(53, Icons.refresh(msg));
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
            Messages msg = plugin.getMessages();
            viewer.sendMessage(msg.get("admin.help.header"));
            for (String line : msg.list("admin.help.lines")) {
                viewer.sendMessage(line);
            }
        }
    }
}
