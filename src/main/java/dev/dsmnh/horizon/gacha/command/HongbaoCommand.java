package dev.dsmnh.horizon.gacha.command;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.gui.HubMenu;

/** /ck（别名 hb、redpacket、redbag、hongbao、红包）：打开抽卡、红包与奖池投稿主菜单。 */
public final class HongbaoCommand implements CommandExecutor {

    private final HorizonGachaPlugin plugin;

    public HongbaoCommand(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(plugin.getMessages().get("common.player_only"));
            return true;
        }
        Player player = (Player) sender;
        try {
            plugin.getRedEnvelopes().deliverPendingRefunds(player);
            plugin.getPoolItems().deliverPending(player);
            plugin.getLottery().deliverPendingAwards(player);
            if (plugin.getGift() != null) {
                plugin.getGift().deliverPending(player);
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("打开菜单时退回待退物品失败: " + t);
        }
        new HubMenu(plugin, player).open();
        return true;
    }
}
