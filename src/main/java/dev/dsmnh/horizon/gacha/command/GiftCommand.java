package dev.dsmnh.horizon.gacha.command;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.gui.GiftEditMenu;
import dev.dsmnh.horizon.gacha.service.GiftService;

/** ASCII 兼容指令：/gift <玩家名> 直发主手整组物品；/sendgift <玩家名> 打开指定红包编辑界面。 */
public final class GiftCommand implements CommandExecutor {

    private final HorizonGachaPlugin plugin;

    public GiftCommand(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            sender.sendMessage(plugin.getMessages().get("common.player_only"));
            return true;
        }
        Player player = (Player) sender;
        if (!player.hasPermission("horizongacha.use")) {
            player.sendMessage(plugin.getMessages().get("gift.no_permission"));
            return true;
        }
        if (args.length < 1 || args[0].trim().isEmpty() || "help".equalsIgnoreCase(args[0]) || "?".equals(args[0])) {
            plugin.getGift().sendGuide(player);
            return true;
        }
        String targetName = args[0].trim();
        boolean openGui = "sendgift".equalsIgnoreCase(label) || "定向红包".equalsIgnoreCase(label);
        if (openGui) {
            GiftService.Recipient target = plugin.getGift().resolveTarget(player, targetName);
            if (target == null) {
                player.sendMessage(plugin.getMessages().get("gift.target_unknown", "target", targetName));
                player.sendMessage(plugin.getMessages().get("gift.hint_guide"));
                return true;
            }
            new GiftEditMenu(plugin, player, target).open();
            return true;
        }
        plugin.getGift().sendHeld(player, targetName);
        return true;
    }
}
