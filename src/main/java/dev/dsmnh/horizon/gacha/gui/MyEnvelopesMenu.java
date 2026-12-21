package dev.dsmnh.horizon.gacha.gui;

import java.util.List;

import org.bukkit.Material;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.RedEnvelope;
import dev.dsmnh.horizon.gacha.util.TimeText;

/** 我的红包：我塞出的、我抢过的，都可以在这里点进详情。 */
public final class MyEnvelopesMenu extends BaseMenu {

    private static final int LIST_START = 9;
    private static final int PAGE_SIZE = 36;

    private int page;

    public MyEnvelopesMenu(HorizonGachaPlugin plugin, org.bukkit.entity.Player viewer, int page) {
        super(plugin, viewer, "§b我的红包");
        this.page = page;
        render();
    }

    private void render() {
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
        put(4, Icons.make(Material.BOOK, 0, "§b我的红包",
                "§7共 §e" + all.size() + "§7 条与我有关的红包记录。",
                "§7在这里也能查看自己抢到的东西。"));
        if (all.isEmpty()) {
            put(22, Icons.make(Material.PAPER, 0, "§7还没有红包记录",
                    "§7去 §6塞红包§7 发一个，或去 §a抢红包§7 试试手气~"));
        } else {
            int start = page * PAGE_SIZE;
            for (int i = 0; i < PAGE_SIZE && start + i < all.size(); i++) {
                put(LIST_START + i, icon(all.get(start + i)));
            }
        }
        put(45, Icons.arrow());
        if (page > 0) {
            put(48, Icons.prev());
        }
        put(49, Icons.make(Material.PAPER, 0, "§7第 §e" + (page + 1) + "§7 / §e" + pages + "§7 页",
                "§7共 §e" + all.size() + "§7 条红包记录"));
        if (page + 1 < pages) {
            put(50, Icons.next());
        }
        put(53, Icons.refresh());
    }

    private ItemStack icon(RedEnvelope env) {
        long now = System.currentTimeMillis();
        String uid = viewer.getUniqueId().toString();
        boolean creator = env.isCreator(uid);
        boolean claimed = env.hasClaimed(uid);
        Material material = creator ? Material.GOLD_INGOT : Material.WOOL;
        int data = creator ? 0 : 14;
        String title;
        if (creator && claimed) {
            title = "§6我塞的 §7· §a我也抢到了 §f" + env.creatorName + "§7 的" + (env.lucky ? "拼手气" : "平分") + "红包";
        } else if (creator) {
            title = "§6我塞的" + (env.lucky ? "拼手气" : "平分") + "红包 §7#" + env.id;
        } else {
            title = "§f我抢过 §7· §f" + env.creatorName + "§7 的" + (env.lucky ? "拼手气" : "平分") + "红包";
        }
        java.util.ArrayList<String> lore = new java.util.ArrayList<String>();
        lore.add("§7状态：§e" + env.statusText(now) + (env.closed ? "" : " §7· §e剩余 " + TimeText.mmss(env.expiresAt - now)));
        lore.add("§7共 §e" + env.totalShares() + "§7 份 / 已抢 §e" + env.claimedCount() + "§7 份 · 未领件数 §e" + env.remainingUnits());
        RedEnvelope.Share mine = claimed ? env.claimOf(uid) : null;
        if (mine != null) {
            lore.add("§7我抢到：§f" + (mine.summary == null || mine.summary.isEmpty() ? "（记录缺失）" : mine.summary));
        }
        lore.add("§7创建：§e" + TimeText.dateTime(env.createdAt));
        lore.add("§e点击查看详情");
        return Icons.make(material, data, title, lore.toArray(new String[lore.size()]));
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
