package dev.dsmnh.horizon.gacha.gui;

import java.util.List;

import org.bukkit.Material;
import org.bukkit.event.inventory.InventoryClickEvent;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.GameData;
import dev.dsmnh.horizon.gacha.model.Tier;
import dev.dsmnh.horizon.gacha.util.Messages;
import dev.dsmnh.horizon.gacha.util.TimeText;

/** 欧皇榜菜单：显示前 8 名及各项抽中次数。 */
public final class BoardMenu extends BaseMenu {

    public BoardMenu(HorizonGachaPlugin plugin, org.bukkit.entity.Player viewer) {
        super(plugin, viewer, plugin.getMessages().get("board.title"));
        render();
    }

    private void render() {
        Messages msg = plugin.getMessages();
        for (int i = 0; i < SIZE; i++) {
            put(i, Icons.border());
        }
        List<GameData.BoardEntry> top = plugin.getBoard().top(8);
        if (top.isEmpty()) {
            put(22, Icons.make(Material.PAPER, 0, msg.get("board.empty.name"), msg.list("board.empty.lore")));
        } else {
            for (int i = 0; i < top.size(); i++) {
                GameData.BoardEntry e = top.get(i);
                StringBuilder tierText = new StringBuilder();
                Tier[] tiers = Tier.values();
                for (int t = 0; t < tiers.length; t++) {
                    tierText.append(tiers[t].getDisplay()).append(msg.get("board.score.times", "count", e.tiers[t]));
                    if (t + 1 < tiers.length) {
                        tierText.append(msg.get("common.list_sep"));
                    }
                }
                put(10 + i, Icons.skull(e.name, msg.get("board.entry.name", "rank", i + 1, "player", e.name, "score", e.score()),
                        msg.get("board.entry.draws", "count", e.count), tierText.toString(),
                        msg.get("board.entry.time", "first", TimeText.dateTime(e.first), "last", TimeText.dateTime(e.last))));
            }
        }
        put(40, Icons.make(Material.BOOK, 0, msg.get("board.rules.name"), msg.list("board.rules.lore")));
        put(45, Icons.arrow(msg));
        put(53, Icons.refresh(msg));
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
