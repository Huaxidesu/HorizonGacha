package dev.dsmnh.horizon.gacha.gui;

import org.bukkit.Material;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.RedEnvelope;
import dev.dsmnh.horizon.gacha.util.TimeText;

/** 单个红包的详情页：谁抢到了什么、剩余时间、塞红包的人可撤回。 */
public final class EnvelopeDetailMenu extends BaseMenu {

    private final RedEnvelope env;

    public EnvelopeDetailMenu(HorizonGachaPlugin plugin, org.bukkit.entity.Player viewer, RedEnvelope env) {
        super(plugin, viewer, "§6红包详情 #" + env.id);
        this.env = env;
        render();
    }

    private void render() {
        for (int i = 0; i < SIZE; i++) {
            put(i, Icons.border());
        }
        long now = System.currentTimeMillis();
        String uid = viewer.getUniqueId().toString();
        String mode = env.lucky ? "拼手气" : "平分";

        java.util.List<String> lore = new java.util.ArrayList<String>();
        lore.add("§7塞红包的人：§f" + env.creatorName);
        lore.add("§7状态：§e" + env.statusText(now) + "§7 · §e" + mode + "红包");
        lore.add("§7领取：§e" + env.claimedCount() + "§7 / §e" + env.totalShares() + "§7 份");
        lore.add("§7未领件数：§e" + env.remainingUnits() + "§7 件（总 §e" + env.totalUnits + "§7 件）");
        if (!env.closed) {
            lore.add("§7剩余时间：§e" + TimeText.mmss(env.expiresAt - now));
        } else {
            lore.add("§7结束时间：§e" + TimeText.dateTime(env.refundedAt > 0 ? env.refundedAt : env.expiresAt));
        }
        lore.add("§7创建时间：§e" + TimeText.dateTime(env.createdAt));
        if (env.hasClaimed(uid)) {
            RedEnvelope.Share mine = env.claimOf(uid);
            lore.add("§a你抢到了：§f" + (mine == null ? "" : mine.summary));
        } else if (env.isCreator(uid)) {
            lore.add("§7你是这个红包的主人。");
        }
        put(4, Icons.make(env.lucky ? Material.WOOL : Material.IRON_INGOT, env.lucky ? 14 : 0,
                "§6红包 #" + env.id + " §7· " + mode, lore.toArray(new String[lore.size()])));

        // 9..44：最多 36 份（配置里 max-shares 也限制到 36）
        for (int i = 0; i < env.shares.size() && i < 36; i++) {
            RedEnvelope.Share share = env.shares.get(i);
            put(9 + i, shareIcon(share, env));
        }

        put(45, Icons.arrow());
        put(48, Icons.make(Material.CHEST, 0, "§a红包大厅",
                "§7看看还有哪些红包可以抢。"));
        put(49, Icons.make(Material.BOOK, 0, "§b我的红包",
                "§7查看我塞出和抢到的红包。"));
        if (env.isCreator(uid) && env.isActive(now)) {
            put(52, Icons.make(Material.REDSTONE_BLOCK, 0, "§c撤回红包",
                    "§7已抢走的份不会收回，",
                    "§7未领的 §e" + env.remainingCount() + "§7 份会立刻退回给你。",
                    "§7点击立刻撤回。"));
        }
        put(53, Icons.close());
    }

    private ItemStack shareIcon(RedEnvelope.Share share, RedEnvelope env) {
        boolean claimed = share.claimedBy != null && !share.claimedBy.isEmpty();
        if (claimed) {
            String summary = share.summary == null || share.summary.isEmpty() ? "（记录缺失）" : share.summary;
            return Icons.skull(share.claimedName,
                    "§f" + share.claimedName + " §7抢到一份",
                    "§7" + summary,
                    "§7抢到时间：§e" + TimeText.clock(share.claimedAt));
        }
        if (share.refunded) {
            return Icons.make(Material.PAPER, 0, "§7已退回的一份",
                    "§7这一份的物品已退回给塞红包的人。");
        }
        if (env.closed) {
            return Icons.make(Material.PAPER, 0, "§7待退回的一份",
                    "§7红包已结束，等待塞红包的人上线领取退回。");
        }
        return Icons.make(Material.STAINED_GLASS_PANE, 14, "§e待抢的一份",
                "§7这一份还在等有缘人。",
                "§7回红包大厅点这个红包就能抢。");
    }

    @Override
    protected void onClick(InventoryClickEvent event) {
        int raw = event.getRawSlot();
        if (raw < 0 || raw >= SIZE) {
            return;
        }
        if (raw == 45) {
            new HubMenu(plugin, viewer).open();
        } else if (raw == 48) {
            new EnvelopeLobbyMenu(plugin, viewer, 0).open();
        } else if (raw == 49) {
            new MyEnvelopesMenu(plugin, viewer, 0).open();
        } else if (raw == 52) {
            if (env.isCreator(viewer.getUniqueId().toString()) && env.isActive(System.currentTimeMillis())) {
                plugin.getRedEnvelopes().cancelEnvelope(viewer, env);
                render();
            }
        } else if (raw == 53) {
            viewer.closeInventory();
        }
    }
}
