package dev.dsmnh.horizon.gacha.util;

import org.bukkit.ChatColor;

public final class Text {

    private Text() {
    }

    /** 把 & 颜色码转换为 § 颜色码。 */
    public static String c(String text) {
        return ChatColor.translateAlternateColorCodes('&', text);
    }

    public static String plain(String text) {
        return ChatColor.stripColor(text);
    }
}
