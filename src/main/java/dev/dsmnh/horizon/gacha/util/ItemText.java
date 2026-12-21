package dev.dsmnh.horizon.gacha.util;

import java.lang.reflect.Method;
import java.util.List;

import org.bukkit.ChatColor;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

public final class ItemText {

    private static boolean nmsReady;
    private static Method asNMSCopy;
    private static Method nmsGetDisplayName;

    private ItemText() {
    }

    private static synchronized void initNms() {
        if (nmsReady) {
            return;
        }
        try {
            Class<?> craftItemStack = Class.forName("org.bukkit.craftbukkit.v1_7_R4.inventory.CraftItemStack");
            Class<?> nmsItemStack = Class.forName("net.minecraft.item.ItemStack");
            asNMSCopy = craftItemStack.getMethod("asNMSCopy", ItemStack.class);
            try {
                nmsGetDisplayName = nmsItemStack.getMethod("func_82833_r");
            } catch (NoSuchMethodException ex) {
                nmsGetDisplayName = nmsItemStack.getMethod("getDisplayName");
            }
            nmsReady = true;
        } catch (Throwable ignored) {
            nmsReady = false;
        }
    }

    /** 便于在聊天与菜单里展示的物品名。优先用 GTNH/Forge 的本地化显示名，取不到再用类型名。 */
    public static String nameOf(ItemStack stack) {
        if (stack == null) {
            return "空气";
        }
        initNms();
        if (nmsReady) {
            try {
                Object nms = asNMSCopy.invoke(null, stack);
                Object name = nmsGetDisplayName.invoke(nms);
                if (name != null) {
                    String plain = ChatColor.stripColor(String.valueOf(name)).trim();
                    if (!plain.isEmpty()) {
                        return plain;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        ItemMeta meta = stack.getItemMeta();
        if (meta != null && meta.hasDisplayName() && meta.getDisplayName() != null) {
            String plain = ChatColor.stripColor(meta.getDisplayName()).trim();
            if (!plain.isEmpty()) {
                return plain;
            }
        }
        return stack.getType().name();
    }

    /** 例如 “钻石×3”。 */
    public static String describe(ItemStack stack) {
        if (stack == null) {
            return "";
        }
        String name = nameOf(stack);
        if (stack.getAmount() > 1) {
            return name + "×" + stack.getAmount();
        }
        return name;
    }

    /** 最多列 4 个条目，超出的用“等 N 组”概括。 */
    public static String summary(List<ItemStack> items) {
        if (items == null || items.isEmpty()) {
            return "（空）";
        }
        StringBuilder sb = new StringBuilder();
        int shown = Math.min(4, items.size());
        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                sb.append("、");
            }
            sb.append(describe(items.get(i)));
        }
        if (items.size() > shown) {
            sb.append(" 等 ").append(items.size()).append(" 组");
        }
        return sb.toString();
    }

    public static int countItems(List<ItemStack> items) {
        int total = 0;
        if (items != null) {
            for (ItemStack stack : items) {
                if (stack != null) {
                    total += stack.getAmount();
                }
            }
        }
        return total;
    }
}
