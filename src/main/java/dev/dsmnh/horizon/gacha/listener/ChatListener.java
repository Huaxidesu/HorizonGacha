package dev.dsmnh.horizon.gacha.listener;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;

/**
 * 监听聊天关键词「抽卡」「参加」「抢红包」「排行榜」等。
 * Bukkit 侧改为监听 AsyncPlayerChatEvent，再切回主线程操作数据与发奖。
 *
 * 注意：AEMobile 手机端聊天走自定义网络通道，不触发 AsyncPlayerChatEvent，
 * 用正则忽略 [AEMobile] 消息。
 */
public final class ChatListener implements Listener {

    private final HorizonGachaPlugin plugin;

    public ChatListener(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChat(AsyncPlayerChatEvent event) {
        String message = event.getMessage();
        if (message == null) {
            return;
        }
        final String compact = message.replace(" ", "").trim();
        final Player player = event.getPlayer();
        boolean rank = compact.equalsIgnoreCase("rank")
                || compact.equals("排行榜")
                || compact.equals("榜单")
                || compact.equals("欧皇榜");
        final boolean self = compact.equals("抽卡");
        final boolean join = compact.equals("参加");
        final boolean grab = compact.equals("抢红包");
        if (!self && !join && !rank && !grab) {
            return;
        }
        Bukkit.getScheduler().runTask(plugin, new Runnable() {
            @Override
            public void run() {
                if (!player.isOnline()) {
                    return;
                }
                try {
                    if (self) {
                        plugin.getGacha().selfDraw(player);
                    } else if (join) {
                        plugin.getLottery().join(player);
                    } else if (grab) {
                        plugin.getRedEnvelopes().claimAny(player);
                    } else {
                        plugin.getBoard().broadcast();
                    }
                } catch (Throwable t) {
                    plugin.getLogger().warning("处理聊天关键词失败: " + t);
                }
            }
        });
    }
}
