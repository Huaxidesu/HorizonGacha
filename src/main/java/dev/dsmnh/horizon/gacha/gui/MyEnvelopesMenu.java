package dev.dsmnh.horizon.gacha.gui;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.Material;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.RedEnvelope;
import dev.dsmnh.horizon.gacha.util.Messages;
import dev.dsmnh.horizon.gacha.util.TimeText;

/** 我的红包：我塞出的、我抢过的，都可以在这里点进详情。 */
public final class MyEnvelopesMenu extends BaseMenu {

    private static final int LIST_START = 9;
    private static final int PAGE_SIZE = 36;

    private int page;

    public MyEnvelopesMenu(HorizonGachaPlugin plugin, org.bukkit.entity.Player viewer, int page) {
        super(plugin, viewer, plugin.getMessages().get("myenv.title"));
        this.page = page;
        render();
    }

    private void render() {
        Messages msg = plugin.getMessages();
        for (int i = 0; i < SIZE; i++) {
            put(i, Icons.border());
        }
        List<RedEnvelope> all = plugin.getRedEnvelopes().relatedEnvelopes(viewer);
        int pages = Math.max(1, (all.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        if (page >= pages) {
            page = pages - 1;
        }
        if (page < 0) {
            page = 0;
        }
        put(4, Icons.make(Material.BOOK, 0, msg.get("myenv.header.name"), msg.list("myenv.header.lore", "total", all.size())));
        if (all.isEmpty()) {
            put(22, Icons.make(Material.PAPER, 0, msg.get("myenv.empty.name"), msg.list("myenv.empty.lore")));
        } else {
            int start = page * PAGE_SIZE;
            for (int i = 0; i < PAGE_SIZE && start + i < all.size(); i++) {
                put(LIST_START + i, icon(all.get(start + i)));
            }
        }
        put(45, Icons.arrow(msg));
        if (page > 0) {
            put(48, Icons.prev(msg));
        }
        put(49, Icons.make(Material.PAPER, 0, msg.get("myenv.page.name", "page", page + 1, "pages", pages),
                msg.list("myenv.page.lore", "total", all.size())));
        if (page + 1 < pages) {
            put(50, Icons.next(msg));
        }
        put(53, Icons.refresh(msg));
    }

    private ItemStack icon(RedEnvelope env) {
        Messages msg = plugin.getMessages();
        long now = System.currentTimeMillis();
        String uid = viewer.getUniqueId().toString();
        boolean creator = env.isCreator(uid);
        boolean claimed = env.hasClaimed(uid);
        Material material = creator ? Material.GOLD_INGOT : Material.WOOL;
        int data = creator ? 0 : 14;
        String mode = msg.get(env.lucky ? "red.packet.lucky" : "red.packet.equal");
        String title;
        if (creator && claimed) {
            title = msg.get("myenv.icon.title.creator_claimed", "creator", env.creatorName, "mode", mode);
        } else if (creator) {
            title = msg.get("myenv.icon.title.creator", "mode", mode, "id", env.id);
        } else {
            title = msg.get("myenv.icon.title.claimed", "creator", env.creatorName, "mode", mode);
        }
        List<String> lore = new ArrayList<String>();
        String status = msg.get(env.statusKey(now)) + (env.closed ? "" : msg.get("myenv.icon.lore.left_suffix",
                "left", TimeText.mmss(env.expiresAt - now)));
        lore.add(msg.get("myenv.icon.lore.status", "status", status));
        lore.add(msg.get("myenv.icon.lore.counts", "shares", env.totalShares(), "claimed", env.claimedCount(),
                "remainingUnits", env.remainingUnits()));
        RedEnvelope.Share mine = claimed ? env.claimOf(uid) : null;
        if (mine != null) {
            lore.add(msg.get("myenv.icon.lore.mine", "summary",
                    mine.summary == null || mine.summary.isEmpty() ? msg.get("envdetail.share.missing") : mine.summary));
        }
        lore.add(msg.get("myenv.icon.lore.created", "time", TimeText.dateTime(env.createdAt)));
        lore.add(msg.get("myenv.icon.lore.click"));
        return Icons.make(material, data, title, lore);
    }

    @Override
    protected void onClick(InventoryClickEvent event) {
        int raw = event.getRawSlot();
        if (raw < 0 || raw >= SIZE) {
            return;
        }
        if (raw == 45) {
            new HubMenu(plugin, viewer).open();
            return;
        }
        if (raw == 48) {
            page = Math.max(0, page - 1);
            render();
            return;
        }
        if (raw == 50) {
            page = page + 1;
            render();
            return;
        }
        if (raw == 53) {
            render();
            return;
        }
        if (raw < LIST_START) {
            return;
        }
        int index = page * PAGE_SIZE + (raw - LIST_START);
        List<RedEnvelope> all = plugin.getRedEnvelopes().relatedEnvelopes(viewer);
        if (index < 0 || index >= all.size()) {
            return;
        }
        new EnvelopeDetailMenu(plugin, viewer, all.get(index)).open();
    }
}
