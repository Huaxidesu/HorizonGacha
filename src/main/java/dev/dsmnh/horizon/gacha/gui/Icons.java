package dev.dsmnh.horizon.gacha.gui;

import java.util.Arrays;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

/** 菜单图标构造的小工具。 */
public final class Icons {

    private Icons() {
    }

    public static ItemStack make(Material material, int data, String name, String... lore) {
        ItemStack stack = new ItemStack(material, 1, (short) data);
        ItemMeta meta = stack.getItemMeta();
        if (meta != null) {
            if (name != null) {
                meta.setDisplayName(name);
            }
            if (lore != null && lore.length > 0) {
                meta.setLore(Arrays.asList(lore));
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }

    public static ItemStack pane(int data) {
        return make(Material.STAINED_GLASS_PANE, data, " ");
    }

    public static ItemStack border() {
        return pane(15);
    }

    public static ItemStack arrow() {
        return make(Material.ARROW, 0, "§7返回主菜单", "§e点击返回");
    }

    public static ItemStack prev() {
        return make(Material.ARROW, 0, "§a上一页", "§7点击翻页");
    }

    public static ItemStack next() {
        return make(Material.ARROW, 0, "§a下一页", "§7点击翻页");
    }

    public static ItemStack refresh() {
        return make(Material.FEATHER, 0, "§b刷新列表", "§7点击重新读取");
    }

    public static ItemStack close() {
        return make(Material.REDSTONE_BLOCK, 0, "§c关闭菜单", "§7点击关闭");
    }

    public static ItemStack skull(String owner, String name, String... lore) {
        ItemStack stack = new ItemStack(Material.SKULL_ITEM, 1, (short) 3);
        ItemMeta meta = stack.getItemMeta();
        if (meta instanceof SkullMeta && owner != null && !owner.isEmpty()) {
            try {
                ((SkullMeta) meta).setOwner(owner);
            } catch (Throwable ignored) {
            }
        }
        if (meta != null) {
            meta.setDisplayName(name);
            if (lore != null && lore.length > 0) {
                meta.setLore(Arrays.asList(lore));
            }
            stack.setItemMeta(meta);
        }
        return stack;
    }
}
