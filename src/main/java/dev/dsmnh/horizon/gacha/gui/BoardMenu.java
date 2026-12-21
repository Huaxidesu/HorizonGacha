package dev.dsmnh.horizon.gacha.gui;

import java.util.List;

import org.bukkit.Material;
import org.bukkit.event.inventory.InventoryClickEvent;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.GameData;
import dev.dsmnh.horizon.gacha.model.Tier;

/** 欧皇榜菜单：显示前 8 名及各项抽中次数。 */
public final class BoardMenu extends BaseMenu {

    public BoardMenu(HorizonGachaPlugin plugin, org.bukkit.entity.Player viewer) {
        super(plugin, viewer, "§e欧皇榜");
        render();
    }

    private void render() {
        for (int i = 0; i < SIZE; i++) {
            put(i, Icons.border());
        }
        List<GameData.BoardEntry> top = plugin.getBoard().top(8);
        if (top.isEmpty()) {
            put(22, Icons.make(Material.PAPER, 0, "§7还没有人上榜",
                    "§7在聊天栏输入 §e抽卡§7 试试手气，",
                    "§7抽一次就能上欧皇榜~"));
        } else {
            for (int i = 0; i < top.size(); i++) {
                GameData.BoardEntry e = top.get(i);
                StringBuilder tierText = new StringBuilder();
                Tier[] tiers = Tier.values();
                for (int t = 0; t < tiers.length; t++) {
                    tierText.append(tiers[t].getDisplay()).append("§7×").append(e.tiers[t]);
                    if (t + 1 < tiers.length) {
                        tierText.append(" §7· ");
                    }
                }
                put(10 + i, Icons.skull(e.name,
                        "§6#" + (i + 1) + " §f" + e.name + " §7· §e" + e.score() + "§7 分",
                        "§7抽卡 §e" + e.count + "§7 次",
                        tierText.toString(),
                        "§7首次：§e" + dev.dsmnh.horizon.gacha.util.TimeText.dateTime(e.first)
                                + "§7 · 最近：§e" + dev.dsmnh.horizon.gacha.util.TimeText.dateTime(e.last)));
            }
        }
        put(40, Icons.make(Material.BOOK, 0, "§7欧皇分规则",
                "§dSSR §f500 §7· §6S §f200 §7· §cA §f100 §7· §5B §f50",
                "§9C §f20 §7· §7D §f10 §7· §8E §f5",
                "§7分数相同时，先比 SSR 数量，再比总抽卡次数。",
                "§8榜单只记录实际对玩家生效的抽卡。"));
        put(45, Icons.arrow());
        put(53, Icons.refresh());
    }

    @Override
    protected void onClick(InventoryClickEvent event) {
        int raw = event.getRawSlot();
        if (raw == 45) {
            new HubMenu(plugin, viewer).open();
        } else if (raw == 53) {
            render();
        }
    }
}
