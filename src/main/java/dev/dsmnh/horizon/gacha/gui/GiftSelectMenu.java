package dev.dsmnh.horizon.gacha.gui;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.service.GiftService;
import dev.dsmnh.horizon.gacha.util.Messages;

/** 指定红包收件人选择界面：列出同组在线玩家，点击进入定向编辑界面。 */
public final class GiftSelectMenu extends BaseMenu {

    private static final int PAGE_SIZE = 45;
    private final int page;
    private List<GiftService.Recipient> shown = new ArrayList<GiftService.Recipient>();

    public GiftSelectMenu(HorizonGachaPlugin plugin, Player viewer, int page) {
        super(plugin, viewer, plugin.getMessages().get("giftselect.title"));
        this.page = Math.max(0, page);
        render();
    }

    private void render() {
        Messages msg = plugin.getMessages();
        for (int i = 0; i < SIZE; i++) {
            put(i, Icons.border());
        }
        List<GiftService.Recipient> all = plugin.getGift().onlineRecipients(viewer);
        int from = Math.min(page * PAGE_SIZE, all.size());
        int to = Math.min(from + PAGE_SIZE, all.size());
        shown = new ArrayList<GiftService.Recipient>(all.subList(from, to));
        for (int i = 0; i < shown.size(); i++) {
            GiftService.Recipient r = shown.get(i);
            String server = r.server == null || r.server.isEmpty() ? msg.get("gift.server.unknown") : r.server;
            put(i, Icons.skull(r.name, msg.get("giftselect.item.name", "player", r.name),
                    msg.list("giftselect.item.lore", "server", server)));
        }
        if (all.isEmpty()) {
            put(22, Icons.make(Material.PAPER, 0, msg.get("giftselect.empty.name"), msg.list("giftselect.empty.lore")));
        }
        boolean hasPrev = page > 0;
        boolean hasNext = to < all.size();
        put(45, hasPrev ? Icons.prev(msg) : Icons.prevDisabled(msg));
        put(47, Icons.make(Material.ARROW, 0, msg.get("giftselect.back.name"), msg.list("giftselect.back.lore")));
        put(49, Icons.close(msg));
        put(51, Icons.make(Material.BOOK, 0, msg.get("giftselect.help.name"), msg.list("giftselect.help.lore")));
        put(53, hasNext ? Icons.next(msg) : Icons.nextDisabled(msg));
    }

    @Override
    protected void onClick(InventoryClickEvent event) {
        int raw = event.getRawSlot();
        if (raw < 0 || raw >= SIZE) {
            return;
        }
        if (raw >= 0 && raw < shown.size() && raw < PAGE_SIZE) {
            new GiftEditMenu(plugin, viewer, shown.get(raw)).open();
        } else if (raw == 45 && page > 0) {
            new GiftSelectMenu(plugin, viewer, page - 1).open();
        } else if (raw == 47) {
            new HubMenu(plugin, viewer).open();
        } else if (raw == 49) {
            viewer.closeInventory();
        } else if (raw == 51) {
            plugin.getGift().sendGuide(viewer);
        } else if (raw == 53) {
            new GiftSelectMenu(plugin, viewer, page + 1).open();
        }
    }
}
