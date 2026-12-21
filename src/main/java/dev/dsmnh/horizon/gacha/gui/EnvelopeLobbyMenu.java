package dev.dsmnh.horizon.gacha.gui;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.Material;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.RedEnvelope;
import dev.dsmnh.horizon.gacha.util.TimeText;

/** 抢红包大厅：每页 36 个可抢红包，左键抢一份或查看详情。 */
public final class EnvelopeLobbyMenu extends BaseMenu {

    private static final int LIST_START = 9;
    private static final int PAGE_SIZE = 36;
    private static final int PAGE_FIRST = 9;
    private static final int PAGE_LAST = PAGE_FIRST + PAGE_SIZE - 1;

    private int page;

    public EnvelopeLobbyMenu(HorizonGachaPlugin plugin, org.bukkit.entity.Player viewer, int page) {
        super(plugin, viewer, "§a抢红包 · 大厅");
        this.page = page;
        render();
    }

    private void render() {
        for (int i = 0; i < SIZE; i++) {
            put(i, Icons.border());
        }
        List<RedEnvelope> all = new ArrayList<RedEnvelope>();
        for (RedEnvelope env : plugin.getRedEnvelopes().activeEnvelopes(System.currentTimeMillis())) {
            all.add(env);
        }
        int pages = Math.max(1, (all.size() + PAGE_SIZE - 1) / PAGE_SIZE);
        if (page >= pages) {
            page = pages - 1;
        }
        if (page < 0) {
            page = 0;
        }

        put(4, Icons.make(Material.CHEST, 0, "§a红包大厅",
                "§7当前有 §e" + all.size() + "§7 个可抢红包。",
                "§7点击红包即抢一份，手快有手慢无。",
                "§7每个红包每人只能抢一份。",
                "§7过去没抢完的份数会自动退回。"));
        if (all.isEmpty()) {
            put(22, Icons.make(Material.PAPER, 0, "§7暂时还没有可抢的红包",
                    "§7输入 §e/红包§7 → 点 §6塞红包§7 发一个吧~"));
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
                "§7共 §e" + all.size() + "§7 个可抢红包"));
        if (page + 1 < pages) {
            put(50, Icons.next());
        }
        put(53, Icons.refresh());
    }

    private ItemStack icon(RedEnvelope env) {
        long now = System.currentTimeMillis();
        String mode = env.lucky ? "§6拼手气红包" : "§e平分红包";
        ArrayList<String> lore = new ArrayList<String>();
        lore.add("§7剩余 §e" + env.remainingCount() + "§7 / 共 §e" + env.totalShares() + "§7 份");
        lore.add("§7总件数 §e" + env.totalUnits + "§7 · 未抢 §e" + env.remainingUnits() + "§7 件");
        lore.add("§7剩余时间 §e" + TimeText.mmss(env.expiresAt - now));
        String uid = viewer.getUniqueId().toString();
        if (env.isCreator(uid) && !plugin.getSettings().redAllowCreatorClaim) {
            lore.add("§7这是你自己塞的红包，不能自己抢");
            lore.add("§e点击查看详情");
        } else if (env.hasClaimed(uid)) {
            lore.add("§7你已抢过这个红包");
            lore.add("§e点击查看详情");
        } else {
            lore.add("§a左键点击抢一份！");
        }
        return Icons.make(Material.WOOL, env.lucky ? 14 : 1,
                "§f" + env.creatorName + "§7 的" + mode, lore.toArray(new String[lore.size()]));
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
