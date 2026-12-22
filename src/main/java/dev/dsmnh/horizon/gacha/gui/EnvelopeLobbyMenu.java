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

/** 抢红包大厅：每页 36 个可抢红包，左键抢一份或查看详情。 */
public final class EnvelopeLobbyMenu extends BaseMenu {

    private static final int LIST_START = 9;
    private static final int PAGE_SIZE = 36;
    private static final int PAGE_FIRST = 9;
    private static final int PAGE_LAST = PAGE_FIRST + PAGE_SIZE - 1;

    private int page;

    public EnvelopeLobbyMenu(HorizonGachaPlugin plugin, org.bukkit.entity.Player viewer, int page) {
        super(plugin, viewer, plugin.getMessages().get("envlobby.title"));
        this.page = page;
        render();
    }

    private void render() {
        Messages msg = plugin.getMessages();
        for (int i = 0; i < SIZE; i++) {
            put(i, Icons.border());
        }
        List<RedEnvelope> all = new ArrayList<RedEnvelope>(plugin.getRedEnvelopes().activeEnvelopes(System.currentTimeMillis()));
        int pages = Math.max(1, (all.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        if (page >= pages) {
            page = pages - 1;
        }
        if (page < 0) {
            page = 0;
        }

        put(4, Icons.make(Material.CHEST, 0, msg.get("envlobby.header.name"), msg.list("envlobby.header.lore", "count", all.size())));
        if (all.isEmpty()) {
            put(22, Icons.make(Material.PAPER, 0, msg.get("envlobby.empty.name"), msg.list("envlobby.empty.lore")));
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
        put(49, Icons.make(Material.PAPER, 0, msg.get("envlobby.page.name", "page", page + 1, "pages", pages),
                msg.list("envlobby.page.lore", "total", all.size())));
        if (page + 1 < pages) {
            put(50, Icons.next(msg));
        }
        put(53, Icons.refresh(msg));
    }

    private ItemStack icon(RedEnvelope env) {
        Messages msg = plugin.getMessages();
        long now = System.currentTimeMillis();
        String mode = msg.get(env.lucky ? "envlobby.icon.lucky" : "envlobby.icon.equal");
        ArrayList<String> lore = new ArrayList<String>(msg.list("envlobby.icon.lore.base",
                "remaining", env.remainingCount(), "shares", env.totalShares(), "units", env.totalUnits,
                "remainingUnits", env.remainingUnits(), "left", TimeText.mmss(env.expiresAt - now)));
        String uid = viewer.getUniqueId().toString();
        if (env.isCreator(uid) && !plugin.getSettings().redAllowCreatorClaim) {
            lore.add(msg.get("envlobby.icon.lore.own"));
            lore.add(msg.get("envlobby.icon.lore.click_detail"));
        } else if (env.hasClaimed(uid)) {
            lore.add(msg.get("envlobby.icon.lore.claimed"));
            lore.add(msg.get("envlobby.icon.lore.click_detail"));
        } else {
            lore.add(msg.get("envlobby.icon.lore.click_claim"));
        }
        return Icons.make(Material.WOOL, env.lucky ? 14 : 1,
                msg.get("envlobby.icon.name", "creator", env.creatorName, "mode", mode), lore);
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
        if (raw < LIST_START || raw > PAGE_LAST) {
            return;
        }
        int index = page * PAGE_SIZE + (raw - LIST_START);
        List<RedEnvelope> all = plugin.getRedEnvelopes().activeEnvelopes(System.currentTimeMillis());
        if (index < 0 || index >= all.size()) {
            return;
        }
        RedEnvelope env = all.get(index);
        String uid = viewer.getUniqueId().toString();
        if (!(env.isCreator(uid) && !plugin.getSettings().redAllowCreatorClaim) && !env.hasClaimed(uid)) {
            plugin.getRedEnvelopes().claim(viewer, env);
        }
        new EnvelopeDetailMenu(plugin, viewer, env).open();
    }
}
