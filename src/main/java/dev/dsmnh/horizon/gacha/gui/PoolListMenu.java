package dev.dsmnh.horizon.gacha.gui;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.PoolItem;
import dev.dsmnh.horizon.gacha.service.PoolItemService;
import dev.dsmnh.horizon.gacha.util.Messages;
import dev.dsmnh.horizon.gacha.util.TimeText;

/** 奖池物品列表：只读占位图标，点击把物品名称发送到聊天栏；支持翻页。 */
public final class PoolListMenu extends BaseMenu {

    public static final int PAGE_SIZE = 36;
    private static final int LIST_START = 9;

    private final String channel;
    private int page;

    public PoolListMenu(HorizonGachaPlugin plugin, Player viewer, String channel, int page) {
        super(plugin, viewer, plugin.getMessages().get(PoolItemService.isLotteryChannel(channel)
                ? "poollist.title.lottery" : "poollist.title.gacha"));
        this.channel = channel;
        this.page = page;
        render();
    }

    private void render() {
        Messages msg = plugin.getMessages();
        for (int i = 0; i < SIZE; i++) {
            put(i, Icons.border());
        }
        List<PoolItem> all = plugin.getPoolItems().byChannel(channel);
        int pages = Math.max(1, (all.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        if (page >= pages) {
            page = pages - 1;
        }
        if (page < 0) {
            page = 0;
        }
        if (all.isEmpty()) {
            put(22, Icons.make(Material.PAPER, 0, msg.get("poollist.empty.name"), msg.list("poollist.empty.lore")));
        }
        for (int i = 0; i < PAGE_SIZE; i++) {
            int idx = page * PAGE_SIZE + i;
            if (idx >= all.size()) {
                break;
            }
            PoolItem card = all.get(idx);
            List<String> lore = new ArrayList<String>(msg.list("poollist.item.lore", "donor", card.donorName,
                    "tier", card.tier.getDisplay(), "count", card.totalUnits(),
                    "chance", plugin.getPoolItems().chanceText(card),
                    "time", TimeText.dateTime(card.createdAt)));
            if (card.guaranteed) {
                lore.add(msg.get("pool.tag.guaranteed"));
            }
            put(LIST_START + i, Icons.make(Material.PAPER, 0, msg.get("poollist.item.name"), lore));
        }
        put(45, Icons.arrow(msg));
        put(48, page > 0 ? Icons.prev(msg) : Icons.prevDisabled(msg));
        put(49, Icons.make(Material.PAPER, 0, msg.get("poollist.page.name", "page", page + 1, "pages", pages),
                msg.list("poollist.page.lore", "total", all.size())));
        put(50, page + 1 < pages ? Icons.next(msg) : Icons.nextDisabled(msg));
        put(53, Icons.refresh(msg));
    }

    @Override
    protected void onClick(InventoryClickEvent event) {
        Messages msg = plugin.getMessages();
        int raw = event.getRawSlot();
        if (raw < 0 || raw >= SIZE) {
            return;
        }
        if (raw == 45) {
            new PoolHubMenu(plugin, viewer).open();
            return;
        }
        if (raw == 48) {
            if (page > 0) {
                new PoolListMenu(plugin, viewer, channel, page - 1).open();
            }
            return;
        }
        if (raw == 50) {
            List<PoolItem> all = plugin.getPoolItems().byChannel(channel);
            int pages = Math.max(1, (all.size() + PAGE_SIZE - 1) / PAGE_SIZE);
            if (page + 1 < pages) {
                new PoolListMenu(plugin, viewer, channel, page + 1).open();
            }
            return;
        }
        if (raw == 53) {
            render();
            return;
        }
        if (raw >= LIST_START && raw < LIST_START + PAGE_SIZE) {
            List<PoolItem> all = plugin.getPoolItems().byChannel(channel);
            int idx = page * PAGE_SIZE + (raw - LIST_START);
            if (idx < 0 || idx >= all.size()) {
                return;
            }
            PoolItem card = all.get(idx);
            viewer.sendMessage(msg.get("poollist.click.chat", "item", card.describe()));
        }
    }
}
