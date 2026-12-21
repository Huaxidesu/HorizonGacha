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

/** 奖池物品列表：只读占位图标，点击把物品名称发送到聊天栏；支持翻页。 */
public final class PoolListMenu extends BaseMenu {

    public static final int PAGE_SIZE = 36;
    private static final int LIST_START = 9;

    private final String channel;
    private int page;

    public PoolListMenu(HorizonGachaPlugin plugin, Player viewer, String channel, int page) {
        super(plugin, viewer, "§6" + PoolItemService.channelLabel(channel) + " · 奖池物品");
        this.channel = channel;
        this.page = page;
        render();
    }

    private void render() {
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
            put(22, Icons.make(Material.PAPER, 0, "§7当前还没有玩家投稿",
                    "§7点击返回，再点「放进抽卡池」或「放进大乐透池」。"));
        }
        for (int i = 0; i < PAGE_SIZE; i++) {
            int idx = page * PAGE_SIZE + i;
            if (idx >= all.size()) {
                break;
            }
            PoolItem card = all.get(idx);
            put(LIST_START + i, Icons.make(Material.PAPER, 0, "§e点击查看物品名称",
                    "§7投稿者：§f" + card.donorName,
                    "§7档位：" + card.tier.getDisplay(),
                    "§7数量：§f" + card.totalUnits() + " 个（1 格）",
                    "§7当前命中率：§e" + PoolItemService.formatPercent(plugin.getPoolItems().probability(card)),
                    "§7放入时间：§f" + TimeText.dateTime(card.createdAt),
                    "",
                    "§e点击在聊天栏显示物品名称与数量"));
        }
        put(45, Icons.arrow());
        put(48, page > 0 ? Icons.make(Material.BOOK, 0, "§a上一页", "§7点击翻到上一页")
                : Icons.make(Material.BOOK, 0, "§7上一页", "§8已经是第一页"));
        put(49, Icons.make(Material.PAPER, 0, "§e第 " + (page + 1) + " / " + pages + " 页",
                "§7共 " + all.size() + " 格玩家投稿物品"));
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
            // 只发送纯文字名称与数量，不把真实物品对象放入只读界面或聊天组件。
            viewer.sendMessage(Text.c("&e[奖池物品] &f" + card.describe()));
        }
    }
}
