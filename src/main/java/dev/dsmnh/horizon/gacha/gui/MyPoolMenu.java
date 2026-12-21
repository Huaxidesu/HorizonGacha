package dev.dsmnh.horizon.gacha.gui;

import java.util.List;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.PoolItem;
import dev.dsmnh.horizon.gacha.service.PoolItemService;
import dev.dsmnh.horizon.gacha.util.Text;
import dev.dsmnh.horizon.gacha.util.TimeText;

/** 我的投稿：左键把名称发到聊天栏，右键撤回未抽中的物品。 */
public final class MyPoolMenu extends BaseMenu {

    public static final int PAGE_SIZE = 36;
    private static final int LIST_START = 9;

    private int page;

    public MyPoolMenu(HorizonGachaPlugin plugin, Player viewer, int page) {
        super(plugin, viewer, "§6我的投稿");
        this.page = page;
        render();
    }

    private void render() {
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
            put(22, Icons.make(Material.PAPER, 0, "§7你还没有投稿",
                    "§7点击返回，再点「放进抽卡池」或「放进大乐透池」。"));
        }
        for (int i = 0; i < PAGE_SIZE; i++) {
            int idx = page * PAGE_SIZE + i;
            if (idx >= all.size()) {
                break;
            }
            PoolItem card = all.get(idx);
            put(LIST_START + i, Icons.make(Material.PAPER, 0, "§e我的投稿 · 点击查看名称",
                    "§7渠道：§f" + PoolItemService.channelLabel(card.channel),
                    "§7档位：" + card.tier.getDisplay(),
                    "§7数量：§f" + card.totalUnits() + " 个（1 格）",
                    "§7当前命中率：§e" + PoolItemService.formatPercent(plugin.getPoolItems().probability(card)),
                    "§7放入时间：§f" + TimeText.dateTime(card.createdAt),
                    "",
                    "§e左键：把物品名称发到聊天栏",
                    "§c右键：撤回这件投稿（物品退回）"));
        }
        put(45, Icons.arrow());
        put(48, page > 0 ? Icons.make(Material.BOOK, 0, "§a上一页", "§7点击翻到上一页")
                : Icons.make(Material.BOOK, 0, "§7上一页", "§8已经是第一页"));
        put(49, Icons.make(Material.PAPER, 0, "§e第 " + (page + 1) + " / " + pages + " 页",
                "§7我的投稿共 " + all.size() + " 格"));
        put(50, page + 1 < pages ? Icons.make(Material.BOOK, 0, "§a下一页", "§7点击翻到下一页")
                : Icons.make(Material.BOOK, 0, "§7下一页", "§8已经是最后一页"));
        put(53, Icons.refresh());
    }

    @Override
    protected void onClick(InventoryClickEvent event) {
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
                    viewer.sendMessage(Text.c("&c[奖池投稿] " + err));
                }
                render();
            } else {
                viewer.sendMessage(Text.c("&e[奖池物品] &f" + card.describe()));
            }
        }
    }
}
