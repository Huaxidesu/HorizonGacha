package dev.dsmnh.horizon.gacha.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.GameData;
import dev.dsmnh.horizon.gacha.model.Tier;

/** 欧皇榜：按 SSR/S/A/B/C/D/E 加权计分（500/200/100/50/20/10/5）。 */
public final class BoardService {

    private final HorizonGachaPlugin plugin;

    public BoardService(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
    }

    public void record(Player player, Tier tier) {
        String id = player.getUniqueId().toString();
        GameData.BoardEntry e = plugin.getData().board.get(id);
        if (e == null) {
            e = new GameData.BoardEntry();
            e.name = player.getName();
            e.first = System.currentTimeMillis();
            plugin.getData().board.put(id, e);
        }
        e.name = player.getName();
        e.count += 1;
        e.tiers[tier.ordinal()] += 1;
        e.last = System.currentTimeMillis();
    }

    public List<GameData.BoardEntry> all() {
        List<GameData.BoardEntry> rows = new ArrayList<GameData.BoardEntry>();
        for (GameData.BoardEntry e : plugin.getData().board.values()) {
            if (e.count > 0) {
                rows.add(e);
            }
        }
        Collections.sort(rows, new Comparator<GameData.BoardEntry>() {
            @Override
            public int compare(GameData.BoardEntry a, GameData.BoardEntry b) {
                int cmp = Integer.compare(b.score(), a.score());
                if (cmp != 0) {
                    return cmp;
                }
                cmp = Integer.compare(b.tiers[Tier.SSR.ordinal()], a.tiers[Tier.SSR.ordinal()]);
                if (cmp != 0) {
                    return cmp;
                }
                cmp = Integer.compare(b.count, a.count);
                if (cmp != 0) {
                    return cmp;
                }
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return rows;
    }

    public List<GameData.BoardEntry> top(int n) {
        List<GameData.BoardEntry> rows = all();
        if (rows.size() > n) {
            return new ArrayList<GameData.BoardEntry>(rows.subList(0, n));
        }
        return rows;
    }

    /** 公屏播报欧皇榜（聊天关键词 排行榜/榜单/rank/欧皇榜 与 /ckadmin rank 共用）。 */
    public void broadcast() {
        List<GameData.BoardEntry> top = top(8);
        Bukkit.broadcastMessage("§6══ " + GachaService.PREFIX + "§6杂鱼欧皇榜~ 哼哼 ♡ ══§r");
        if (top.isEmpty()) {
            Bukkit.broadcastMessage("§7诶——？一只杂鱼都没有？都不会抽卡吗，好可怜哦~♡§r");
            Bukkit.broadcastMessage("§6════════════════════════════§r");
            return;
        }
        int i = 0;
        for (GameData.BoardEntry row : top) {
            i++;
            String medal;
            if (i == 1) {
                medal = "§6🥇";
            } else if (i == 2) {
                medal = "§7🥈";
            } else if (i == 3) {
                medal = "§c🥉";
            } else {
                medal = "§8" + i + ".";
            }
            Bukkit.broadcastMessage(medal + " §f" + row.name + "§r §7· §e" + row.score()
                    + "分§r §7(抽§e" + row.count + "§r §7次·SSR§e"
                    + row.tiers[Tier.SSR.ordinal()] + "§r §7·S§e" + row.tiers[Tier.S.ordinal()]
                    + "§r §7)§r");
        }
        Bukkit.broadcastMessage("§7按欧皇分：SSR500/S200/A100/B50/C20/D10/E5 · 杂鱼们输入抽卡两字上榜~♡§r");
        Bukkit.broadcastMessage("§6════════════════════════════§r");
    }

    /** 供菜单展示：玩家名 -> 记录 */
    public GameData.BoardEntry find(String uuid) {
        return plugin.getData().board.get(uuid);
    }

    public List<Map.Entry<String, GameData.BoardEntry>> entries() {
        return new ArrayList<Map.Entry<String, GameData.BoardEntry>>(plugin.getData().board.entrySet());
    }
}
