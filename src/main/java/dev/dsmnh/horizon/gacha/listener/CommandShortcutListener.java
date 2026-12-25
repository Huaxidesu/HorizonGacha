package dev.dsmnh.horizon.gacha.listener;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;

/** 玩家指令快捷方式：/抽卡、/参加、/抢红包，与聊天关键词走同一入口。 */
public final class CommandShortcutListener implements Listener {

    private final HorizonGachaPlugin plugin;

    public CommandShortcutListener(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        String raw = event.getMessage();
        if (raw == null) {
            return;
        }
        String trimmed = raw.trim();
        if (!trimmed.startsWith("/")) {
            return;
        }
        final String body = trimmed.substring(1).trim();
        final boolean draw = "抽卡".equals(body);
        final boolean join = "参加".equals(body);
        final boolean grab = "抢红包".equals(body);
        final boolean sendRed = "送红包".equals(body) || body.startsWith("送红包 ");
        final boolean openRed = "定向红包".equals(body) || body.startsWith("定向红包 ");
        if (!draw && !join && !grab && !sendRed && !openRed) {
            return;
        }
        event.setCancelled(true);
        final Player player = event.getPlayer();
        final String[] parts = body.split("\\s+");
        final String targetArg = parts.length >= 2 ? parts[1] : "";
        Bukkit.getScheduler().runTask(plugin, new Runnable() {
            @Override
            public void run() {
                if (!player.isOnline()) {
                    return;
                }
                try {
                    if (draw) {
                        plugin.getGacha().selfDraw(player);
                    } else if (join) {
                        plugin.getLottery().join(player);
                    } else if (grab) {
                        plugin.getRedEnvelopes().claimAny(player);
                    } else if (sendRed) {
                        if (targetArg.isEmpty() || "help".equalsIgnoreCase(targetArg)) {
                            plugin.getGift().sendGuide(player);
                        } else {
                            plugin.getGift().sendHeld(player, targetArg);
                        }
                    } else if (openRed) {
                        if (targetArg.isEmpty() || "help".equalsIgnoreCase(targetArg)) {
                            plugin.getGift().sendGuide(player);
                        } else {
                            dev.dsmnh.horizon.gacha.service.GiftService.Recipient target = plugin.getGift().resolveTarget(player, targetArg);
                            if (target == null) {
                                player.sendMessage(plugin.getMessages().get("gift.target_unknown", "target", targetArg));
                                player.sendMessage(plugin.getMessages().get("gift.hint_guide"));
                            } else {
                                new dev.dsmnh.horizon.gacha.gui.GiftEditMenu(plugin, player, target).open();
                            }
                        }
                    }
                } catch (Throwable t) {
                    plugin.getLogger().warning("处理指令快捷方式失败: " + t);
                }
            }
        });
    }
}
