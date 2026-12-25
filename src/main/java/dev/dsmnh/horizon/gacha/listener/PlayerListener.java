package dev.dsmnh.horizon.gacha.listener;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.gui.EnvelopeEditMenu;
import dev.dsmnh.horizon.gacha.gui.PoolSubmitMenu;
import dev.dsmnh.horizon.gacha.gui.SpecialPrizeMenu;

/** 玩家上线退回红包、目标上线后 3 秒补抽一次、退出时退回编辑区物品。 */
public final class PlayerListener implements Listener {

    private final HorizonGachaPlugin plugin;

    public PlayerListener(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        final Player player = event.getPlayer();
        try {
            plugin.getRedEnvelopes().deliverPendingRefunds(player);
            plugin.getPoolItems().deliverPending(player);
            plugin.getLottery().deliverPendingAwards(player);
            if (plugin.getGift() != null) {
                plugin.getGift().deliverPending(player);
            }
            if (plugin.getGroup() != null) {
                plugin.getGroup().heartbeatNow();
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("上线退回待退物品失败: " + t);
        }
        if (plugin.getData().enabled && player.getName().equalsIgnoreCase(plugin.getData().target)) {
            Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
                @Override
                public void run() {
                    if (!player.isOnline() || !plugin.getData().enabled) {
                        return;
                    }
                    if (plugin.getGacha().findTargetPlayer() == player) {
                        plugin.getGacha().manualApply("gacha.reason.login");
                    }
                }
            }, 60L);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        try {
            Inventory top = event.getPlayer().getOpenInventory() == null ? null
                    : event.getPlayer().getOpenInventory().getTopInventory();
            if (top != null && top.getHolder() instanceof EnvelopeEditMenu) {
                ((EnvelopeEditMenu) top.getHolder()).forceRefund(false);
            }
            if (top != null && top.getHolder() instanceof PoolSubmitMenu) {
                ((PoolSubmitMenu) top.getHolder()).forceRefund(false);
            }
            if (top != null && top.getHolder() instanceof SpecialPrizeMenu) {
                ((SpecialPrizeMenu) top.getHolder()).forceRefund(false);
            }
            if (top != null && top.getHolder() instanceof dev.dsmnh.horizon.gacha.gui.GiftEditMenu) {
                ((dev.dsmnh.horizon.gacha.gui.GiftEditMenu) top.getHolder()).forceRefund(false);
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("退出退回塞红包物品失败: " + t);
        }
        if (plugin.getGroup() != null) {
            Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
                @Override
                public void run() {
                    plugin.getGroup().heartbeatNow();
                }
            }, 1L);
        }
    }
}
