package dev.dsmnh.horizon.gacha.gui;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.Material;
import org.bukkit.event.inventory.InventoryClickEvent;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.SpecialItem;
import dev.dsmnh.horizon.gacha.model.BuffPool;
import dev.dsmnh.horizon.gacha.util.Messages;
import dev.dsmnh.horizon.gacha.util.TimeText;

/** 超级大乐透菜单：查看本期、报名、已报名名单和天选之人条件。 */
public final class LotteryMenu extends BaseMenu {

    public LotteryMenu(HorizonGachaPlugin plugin, org.bukkit.entity.Player viewer) {
        super(plugin, viewer, plugin.getMessages().get("lotmenu.title"));
        render();
    }

    private void render() {
        Messages msg = plugin.getMessages();
        for (int i = 0; i < SIZE; i++) {
            put(i, Icons.border());
        }
        long now = System.currentTimeMillis();
        int roundNo = plugin.getLottery().currentRoundNo();
        long start = plugin.getLottery().currentStart();
        long end = plugin.getLottery().currentEnd();
        int joined = plugin.getLottery().enteredCount();
        int slots = plugin.getLottery().slotCount();
        String phase = plugin.getLottery().phase(now);
        boolean mine = plugin.getLottery().hasJoined(viewer);
        int cards = plugin.getPoolItems().countChannel("lottery");

        List<String> headerLore = new ArrayList<String>();
        headerLore.add(msg.get("lotmenu.header.lore.phase", "phase", phase));
        if (end > 0L) {
            if (now >= end) {
                headerLore.add(msg.get("lotmenu.header.lore.draw_pending"));
            } else {
                headerLore.add(msg.get("lotmenu.header.lore.draw_time", "time", TimeText.clock(end),
                        "left", TimeText.mmss(end - now)));
            }
        }
        headerLore.add(msg.get("lotmenu.header.lore.joined", "joined", joined));
        headerLore.add(msg.get("lotmenu.header.lore.slots", "slots", slots, "min", plugin.getSettings().lotteryMinSlots));
        headerLore.add(msg.get("lotmenu.header.lore.pool", "builtin", BuffPool.highTierPool().size(), "cards", cards));
        headerLore.add(msg.get("lotmenu.header.lore.period", "hours", plugin.getSettings().lotteryPeriodHours));
        put(4, Icons.make(Material.GOLD_BLOCK, 0, msg.get("lotmenu.header.name", "round", roundNo), headerLore));

        if (mine) {
            put(20, Icons.make(Material.EMERALD_BLOCK, 0, msg.get("lotmenu.mine.name"),
                    msg.list("lotmenu.mine.lore", "round", roundNo)));
        } else if (end == 0L || now < start || now >= end) {
            put(20, Icons.make(Material.REDSTONE_BLOCK, 0, msg.get("lotmenu.closed.name"),
                    msg.list("lotmenu.closed.lore", "next", TimeText.clockShort(plugin.getLottery().nextStart(now)))));
        } else {
            put(20, Icons.make(Material.EMERALD_BLOCK, 0, msg.get("lotmenu.join.name"), msg.list("lotmenu.join.lore")));
        }

        List<String> names = plugin.getLottery().enteredNames();
        List<String> listLore = new ArrayList<String>();
        if (names.isEmpty()) {
            listLore.add(msg.get("lotmenu.list.empty"));
        } else {
            StringBuilder line = new StringBuilder();
            int shown = 0;
            for (String name : names) {
                if (shown >= 40) {
                    break;
                }
                if (shown > 0 && shown % 6 == 0) {
                    listLore.add(msg.get("lotmenu.list.line", "names", line.toString()));
                    line = new StringBuilder();
                } else if (shown > 0) {
                    line.append(msg.get("common.list_sep"));
                }
                line.append(name);
                shown++;
            }
            if (line.length() > 0) {
                listLore.add(msg.get("lotmenu.list.line", "names", line.toString()));
            }
            if (names.size() > shown) {
                listLore.add(msg.get("lotmenu.list.more", "count", names.size() - shown));
            }
        }
        put(22, Icons.make(Material.BOOK, 0, msg.get("lotmenu.list.name", "joined", joined), listLore));

        int threshold = plugin.getLottery().getSpecialThreshold();
        List<SpecialItem> specialItems = plugin.getLottery().listSpecialItems();
        String prizeSummary = specialPrizeSummary(msg, specialItems);
        put(24, Icons.make(Material.NETHER_STAR, 0, msg.get("lotmenu.special.name"),
                msg.list("lotmenu.special.lore", "threshold", threshold, "joined", joined,
                        "need", Math.max(0, threshold - joined), "count", specialItems.size(),
                        "items", prizeSummary)));
        if (plugin.getPoolItems().isAdmin(viewer)) {
            put(16, Icons.make(Material.COMMAND_MINECART, 0, msg.get("lottery.admin.button.name"),
                    msg.list("lottery.admin.button.lore", "threshold", threshold, "count", specialItems.size())));
        }
        put(40, Icons.make(Material.GOLD_INGOT, 0, msg.get("lotmenu.rules.name"),
                msg.list("lotmenu.rules.lore", "min", plugin.getSettings().lotteryMinSlots,
                        "per", plugin.getSettings().lotterySlotsPerEntry)));
        put(42, Icons.make(Material.NAME_TAG, 0, msg.get("lotmenu.pool.name"),
                msg.list("lotmenu.pool.lore", "cards", cards)));
        put(45, Icons.arrow(msg));
        put(53, Icons.refresh(msg));
    }

    @Override
    protected void onClick(InventoryClickEvent event) {
        int raw = event.getRawSlot();
        if (raw == 20) {
            plugin.getLottery().join(viewer);
            render();
        } else if (raw == 16 && plugin.getPoolItems().isAdmin(viewer)) {
            new SpecialPrizeMenu(plugin, viewer).open();
        } else if (raw == 42) {
            new PoolHubMenu(plugin, viewer).open();
        } else if (raw == 45) {
            new HubMenu(plugin, viewer).open();
        } else if (raw == 53) {
            render();
        }
    }

    static String specialPrizeSummary(Messages msg, List<SpecialItem> items) {
        if (items == null || items.isEmpty()) {
            return msg.get("lotmenu.special.items.none");
        }
        StringBuilder sb = new StringBuilder();
        int shown = Math.min(4, items.size());
        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                sb.append(msg.get("common.list_sep"));
            }
            sb.append(items.get(i).describe());
        }
        if (items.size() > shown) {
            sb.append(msg.get("common.more_items", "count", items.size() - shown));
        }
        return sb.toString();
    }
}
