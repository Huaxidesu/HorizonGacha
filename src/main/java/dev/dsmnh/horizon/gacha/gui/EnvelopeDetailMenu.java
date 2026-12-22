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

/** 单个红包的详情页：谁抢到了什么、剩余时间、塞红包的人可撤回。 */
public final class EnvelopeDetailMenu extends BaseMenu {

    private final RedEnvelope env;

    public EnvelopeDetailMenu(HorizonGachaPlugin plugin, org.bukkit.entity.Player viewer, RedEnvelope env) {
        super(plugin, viewer, plugin.getMessages().get("envdetail.title", "id", env.id));
        this.env = env;
        render();
    }

    private void render() {
        Messages msg = plugin.getMessages();
        for (int i = 0; i < SIZE; i++) {
            put(i, Icons.border());
        }
        long now = System.currentTimeMillis();
        String uid = viewer.getUniqueId().toString();
        String mode = msg.get(env.lucky ? "red.packet.lucky" : "red.packet.equal");

        List<String> lore = new ArrayList<String>(msg.list("envdetail.summary.base",
                "creator", env.creatorName, "status", msg.get(env.statusKey(now)), "mode", mode,
                "claimed", env.claimedCount(), "shares", env.totalShares(),
                "remainingUnits", env.remainingUnits(), "totalUnits", env.totalUnits));
        if (!env.closed) {
            lore.add(msg.get("envdetail.summary.time_left", "left", TimeText.mmss(env.expiresAt - now)));
        } else {
            lore.add(msg.get("envdetail.summary.time_end",
                    "time", TimeText.dateTime(env.refundedAt > 0 ? env.refundedAt : env.expiresAt)));
        }
        lore.add(msg.get("envdetail.summary.created", "time", TimeText.dateTime(env.createdAt)));
        if (env.hasClaimed(uid)) {
            RedEnvelope.Share mine = env.claimOf(uid);
            lore.add(msg.get("envdetail.summary.mine", "summary", mine == null ? "" : mine.summary));
        } else if (env.isCreator(uid)) {
            lore.add(msg.get("envdetail.summary.owner"));
        }
        put(4, Icons.make(env.lucky ? Material.WOOL : Material.IRON_INGOT, env.lucky ? 14 : 0,
                msg.get("envdetail.summary.name", "id", env.id, "mode", mode), lore));

        for (int i = 0; i < env.shares.size() && i < 36; i++) {
            RedEnvelope.Share share = env.shares.get(i);
            put(9 + i, shareIcon(share, env));
        }

        put(45, Icons.arrow(msg));
        put(48, Icons.make(Material.CHEST, 0, msg.get("envdetail.lobby.name"), msg.list("envdetail.lobby.lore")));
        put(49, Icons.make(Material.BOOK, 0, msg.get("envdetail.my.name"), msg.list("envdetail.my.lore")));
        if (env.isCreator(uid) && env.isActive(now)) {
            put(52, Icons.make(Material.REDSTONE_BLOCK, 0, msg.get("envdetail.recall.name"),
                    msg.list("envdetail.recall.lore", "remaining", env.remainingCount())));
        }
        put(53, Icons.close(msg));
    }

    private ItemStack shareIcon(RedEnvelope.Share share, RedEnvelope env) {
        Messages msg = plugin.getMessages();
        boolean claimed = share.claimedBy != null && !share.claimedBy.isEmpty();
        if (claimed) {
            String summary = share.summary == null || share.summary.isEmpty()
                    ? msg.get("envdetail.share.missing") : share.summary;
            return Icons.skull(share.claimedName, msg.get("envdetail.share.claimed.name", "player", share.claimedName),
                    msg.get("envdetail.share.claimed.summary", "summary", summary),
                    msg.get("envdetail.share.claimed.time", "time", TimeText.clock(share.claimedAt)));
        }
        if (share.refunded) {
            return Icons.make(Material.PAPER, 0, msg.get("envdetail.share.refunded.name"),
                    msg.list("envdetail.share.refunded.lore"));
        }
        if (env.closed) {
            return Icons.make(Material.PAPER, 0, msg.get("envdetail.share.pending.name"),
                    msg.list("envdetail.share.pending.lore"));
        }
        return Icons.make(Material.STAINED_GLASS_PANE, 14, msg.get("envdetail.share.waiting.name"),
                msg.list("envdetail.share.waiting.lore"));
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
