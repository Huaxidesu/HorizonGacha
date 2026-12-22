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

/** 我的投稿：左键把名称发到聊天栏，右键撤回未抽中的物品。 */
public final class MyPoolMenu extends BaseMenu {

    public static final int PAGE_SIZE = 36;
    private static final int LIST_START = 9;

    private int page;

    public MyPoolMenu(HorizonGachaPlugin plugin, Player viewer, int page) {
        super(plugin, viewer, plugin.getMessages().get("mypool.title"));
        this.page = page;
        render();
    }

    private void render() {
        Messages msg = plugin.getMessages();
        for (int i = 0; i < SIZE; i++) {
            put(i, Icons.border());
        }
        List<PoolItem> all = plugin.getPoolItems().byDonor(viewer);
        int pages = Math.max(1, (all.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        if (page >= pages) {
            page = pages - 1;
        }
        if (page < 0) {
            page = 0;
        }
        if (all.isEmpty()) {
            put(22, Icons.make(Material.PAPER, 0, msg.get("mypool.empty.name"), msg.list("mypool.empty.lore")));
        }
        for (int i = 0; i < PAGE_SIZE; i++) {
            int idx = page * PAGE_SIZE + i;
            if (idx >= all.size()) {
                break;
            }
            PoolItem card = all.get(idx);
            List<String> lore = new ArrayList<String>(msg.list("mypool.item.lore", "channel",
                    plugin.getPoolItems().channelLabel(card.channel), "tier", card.tier.getDisplay(),
                    "count", card.totalUnits(), "chance", plugin.getPoolItems().chanceText(card),
                    "time", TimeText.dateTime(card.createdAt)));
            if (card.guaranteed) {
                lore.add(msg.get("pool.tag.guaranteed"));
            }
            put(LIST_START + i, Icons.make(Material.PAPER, 0, msg.get("mypool.item.name"), lore));
        }
        put(45, Icons.arrow(msg));
        put(48, page > 0 ? Icons.prev(msg) : Icons.prevDisabled(msg));
        put(49, Icons.make(Material.PAPER, 0, msg.get("mypool.page.name", "page", page + 1, "pages", pages),
                msg.list("mypool.page.lore", "total", all.size())));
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
                new MyPoolMenu(plugin, viewer, page - 1).open();
            }
            return;
        }
        if (raw == 50) {
            List<PoolItem> all = plugin.getPoolItems().byDonor(viewer);
            int pages = Math.max(1, (all.size() + PAGE_SIZE - 1) / PAGE_SIZE);
            if (page + 1 < pages) {
                new MyPoolMenu(plugin, viewer, page + 1).open();
            }
            return;
        }
        if (raw == 53) {
            render();
            return;
        }
        if (raw >= LIST_START && raw < LIST_START + PAGE_SIZE) {
            List<PoolItem> all = plugin.getPoolItems().byDonor(viewer);
            int idx = page * PAGE_SIZE + (raw - LIST_START);
            if (idx < 0 || idx >= all.size()) {
                return;
            }
            PoolItem card = all.get(idx);
            if (event.isRightClick()) {
                String err = plugin.getPoolItems().withdraw(viewer, card.id);
                if (err != null) {
                    viewer.sendMessage(msg.get("mypool.withdraw.error", "reason", err));
                }
                render();
            } else {
                viewer.sendMessage(msg.get("mypool.click.chat", "item", card.describe()));
            }
        }
    }
}
