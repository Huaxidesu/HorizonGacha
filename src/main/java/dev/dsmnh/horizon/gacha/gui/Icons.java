package dev.dsmnh.horizon.gacha.gui;

import java.util.Arrays;
import java.util.List;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

import dev.dsmnh.horizon.gacha.util.Messages;

/** 菜单图标构造的小工具。 */
public final class Icons {

    private Icons() {
    }

    public static ItemStack make(Material material, int data, String name, List<String> lore) {
        return make(material, data, name, lore == null ? new String[0] : lore.toArray(new String[lore.size()]));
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

    public static ItemStack arrow(Messages msg) {
        return make(Material.ARROW, 0, msg.get("common.back.name"), msg.list("common.back.lore"));
    }

    public static ItemStack prev(Messages msg) {
        return make(Material.BOOK, 0, msg.get("common.prev.name"), msg.list("common.prev.lore"));
    }

    public static ItemStack next(Messages msg) {
        return make(Material.BOOK, 0, msg.get("common.next.name"), msg.list("common.next.lore"));
    }

    public static ItemStack prevDisabled(Messages msg) {
        return make(Material.BOOK, 0, msg.get("common.prev.disabled.name"), msg.list("common.prev.disabled.lore"));
    }

    public static ItemStack nextDisabled(Messages msg) {
        return make(Material.BOOK, 0, msg.get("common.next.disabled.name"), msg.list("common.next.disabled.lore"));
    }

    public static ItemStack refresh(Messages msg) {
        return make(Material.FEATHER, 0, msg.get("common.refresh.name"), msg.list("common.refresh.lore"));
    }

    public static ItemStack close(Messages msg) {
        return make(Material.REDSTONE_BLOCK, 0, msg.get("common.close.name"), msg.list("common.close.lore"));
    }

    public static ItemStack skull(String owner, String name, List<String> lore) {
        return skull(owner, name, lore == null ? new String[0] : lore.toArray(new String[lore.size()]));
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
