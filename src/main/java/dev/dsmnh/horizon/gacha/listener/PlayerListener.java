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
import dev.dsmnh.horizon.gacha.service.LoginDeliveryGate;

/** 玩家上线延迟补发离线物品、目标上线后 3 秒补抽一次、退出时退回编辑区物品。 */
public final class PlayerListener implements Listener {

    /** 十秒等待窗口加一个 tick 的调度余量，回调时背包同步已完成。 */
    private static final long LOGIN_DELIVERY_DELAY_TICKS = LoginDeliveryGate.DEFAULT_DELAY_MILLIS / 50L + 1L;

    private final HorizonGachaPlugin plugin;

    public PlayerListener(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        final Player player = event.getPlayer();
        // 登录瞬间服务端随后会用客户端背包回包覆盖玩家背包。所有离线待发物品在窗口内保持待发，
        // 由延迟任务到点后统一入账；同一玩家的巡检、菜单入口和实时发奖也受此窗口约束。
        plugin.beginLoginDelivery(player);
        if (plugin.getGroup() != null) {
            try {
                plugin.getGroup().heartbeatNow();
            } catch (Throwable t) {
                plugin.getLogger().warning("上线刷新群组在线状态失败: " + t);
            }
        }
        schedulePendingDelivery(player, LOGIN_DELIVERY_DELAY_TICKS);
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

    /** 在登录等待期结束后依次补发全部离线待发物品；已退出或尚未到期的会话直接跳过。 */
    private void schedulePendingDelivery(final Player player, long delayTicks) {
        Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
            @Override
            public void run() {
                if (!player.isOnline() || !plugin.isPendingDeliveryReady(player)) {
                    return;
                }
                deliverAllPending(player);
            }
        }, delayTicks);
    }

    private void deliverAllPending(Player player) {
        try {
            plugin.getRedEnvelopes().deliverPendingRefunds(player);
        } catch (Throwable t) {
            plugin.getLogger().warning("上线退回红包物品失败: " + t);
        }
        try {
            plugin.getPoolItems().deliverPending(player);
        } catch (Throwable t) {
            plugin.getLogger().warning("上线退回奖池待退物品失败: " + t);
        }
        try {
            plugin.getLottery().deliverPendingAwards(player);
        } catch (Throwable t) {
            plugin.getLogger().warning("上线补发大乐透奖励失败: " + t);
        }
        if (plugin.getGift() != null) {
            try {
                plugin.getGift().deliverPending(player);
            } catch (Throwable t) {
                plugin.getLogger().warning("上线补发指定红包失败: " + t);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        plugin.endLoginDelivery(event.getPlayer());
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
