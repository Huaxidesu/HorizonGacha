package dev.dsmnh.horizon.gacha.gui;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.RedEnvelope;
import dev.dsmnh.horizon.gacha.util.ItemText;
import dev.dsmnh.horizon.gacha.util.Text;

/**
 * 塞红包编辑界面：0–26 格可自由放入物品，下方 27–53 格是操作按钮。
 * 玩家关闭界面、点取消、退回主菜单或退出时，尚未确认的物品全部退回。
 */
public final class EnvelopeEditMenu extends BaseMenu {

    public static final int CONTENT_SLOTS = 27;

    private int shares;
    private boolean lucky = true;
    private boolean settled;

    public EnvelopeEditMenu(HorizonGachaPlugin plugin, Player viewer) {
        super(plugin, viewer, "§6塞红包 · 放入物品");
        this.shares = Math.min(plugin.getSettings().redMaxShares,
                Math.max(1, plugin.getSettings().redDefaultShares));
        renderControls();
    }

    // ------------------------------------------------------------------ 界面

    private int totalUnits() {
        int total = 0;
        for (int i = 0; i < CONTENT_SLOTS; i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack != null && stack.getType() != Material.AIR) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    private void renderControls() {
        for (int i = CONTENT_SLOTS; i < SIZE; i++) {
            put(i, Icons.border());
        }
        int total = totalUnits();
        int settingsMax = plugin.getSettings().redMaxShares;
        int maxAllowed = total > 0 ? Math.min(settingsMax, Math.max(1, total)) : settingsMax;

        put(29, Icons.make(Material.EXP_BOTTLE, 0, "§e份数：" + shares,
                "§7可被 §e" + shares + "§7 个人各抢一份。",
                total > 0 ? "§7当前共 §e" + total + "§7 件，最多可分 §e" + maxAllowed + "§7 份。"
                        : "§7还没有放入物品。",
                shares > total && total > 0 ? "§c份数超过物品件数，确认前请减少份数。" : "",
                "§7左键 +1 · 右键 -1 · Shift 每次 ±5"));
        put(31, Icons.make(lucky ? Material.GOLD_NUGGET : Material.IRON_INGOT, 0,
                "§b分配方式：" + (lucky ? "拼手气" : "平分"),
                lucky ? "§7每份件数随机，可能有人多有人少。"
                        : "§7每份件数平分，最多只差 §e1§7 件。",
                "§7点击切换。",
                "§8例：13 件分 5 份 → " + exampleText(total <= 0 ? 13 : total, 5, lucky)));
        put(33, Icons.make(Material.WATCH, 0, "§7有效期：" + plugin.getSettings().redExpireMinutes + " 分钟",
                "§7过期还没被抢完的份数，",
                "§7会自动退回给塞红包的人。"));
        put(35, Icons.make(Material.BOOK, 0, "§6怎么塞红包",
                "§71. 把要发的物品放进上面 27 格。",
                "§72. 用下面的按钮调份数 / 分配方式。",
                "§73. 点 §a确认塞红包§7，别人就能在大厅抢。",
                "§7一份至少 1 件物品；红包里塞的是物品，不是金额。"));
        put(38, Icons.make(Material.EMERALD_BLOCK, 0, "§a确认塞红包",
                "§7点击后红包立刻出现在红包大厅。",
                total > 0 ? "§7共 §e" + total + "§7 件，分 §e" + shares + "§7 份（" + (lucky ? "拼手气" : "平分") + "）。"
                        : "§c还没有放入物品。",
                "§7确认前请检查物品与份数。"));
        put(40, Icons.make(Material.REDSTONE_BLOCK, 0, "§c取消并退回物品",
                "§7关闭界面也会自动退回。"));
        put(42, Icons.arrow());
    }

    private String exampleText(int total, int shares, boolean lucky) {
        if (total <= 0) {
            return "—";
        }
        int useShares = Math.max(1, Math.min(shares, total));
        int base = total / useShares;
        int rem = total % useShares;
        if (lucky) {
            return "随机（每份至少 1 件）";
        }
        return rem == 0 ? "每份 " + base + " 件" : "有 " + rem + " 份 " + (base + 1) + " 件，其余 " + base + " 件";
    }

    // ------------------------------------------------------------------ 点击处理

    @Override
    public void handleClick(InventoryClickEvent event) {
        int raw = event.getRawSlot();
        if (raw == -999) {
            event.setCancelled(true);
            return;
        }
        Inventory clicked = event.getClickedInventory();
        // Crucible 的菜单视图会为箱子界面生成新的 Inventory 包装对象，不能靠 == inventory 判断。
        boolean top = clicked != null && clicked.getHolder() == this;
        if (!top) {
            // 玩家背包内可随意整理；稍后刷新下方份数提示。
            scheduleRefresh();
            return;
        }
        if (raw < CONTENT_SLOTS) {
            // 可编辑区：完全放行原版物品移动（包括 Shift 移入/移出、数字键交换等）。
            scheduleRefresh();
            return;
        }
        event.setCancelled(true);
        if (raw == 29) {
            changeShares(event);
        } else if (raw == 31) {
            lucky = !lucky;
            renderControls();
        } else if (raw == 38) {
            confirm(event);
        } else if (raw == 40) {
            cancelAndRefund(true);
        } else if (raw == 42) {
            cancelAndRefund(true);
            new HubMenu(plugin, viewer).open();
        }
    }

    private void changeShares(InventoryClickEvent event) {
        int step = event.isShiftClick() ? 5 : 1;
        if (event.isRightClick()) {
            step = -step;
        } else if (!event.isLeftClick()) {
            return;
        }
        int max = plugin.getSettings().redMaxShares;
        int next = Math.max(1, Math.min(max, shares + step));
        shares = next;
        renderControls();
    }

    @Override
    public void handleDrag(InventoryDragEvent event) {
        for (Integer raw : event.getRawSlots()) {
            if (raw == null) {
                continue;
            }
            if (raw >= CONTENT_SLOTS && raw < SIZE) {
                event.setCancelled(true);
                return;
            }
        }
        scheduleRefresh();
    }

    private void scheduleRefresh() {
        Bukkit.getScheduler().runTaskLater(plugin, new Runnable() {
            @Override
            public void run() {
                if (settled) {
                    return;
                }
                if (viewer.getOpenInventory() == null
                        || viewer.getOpenInventory().getTopInventory().getHolder() != EnvelopeEditMenu.this) {
                    return;
                }
                renderControls();
            }
        }, 1L);
    }

    private void confirm(InventoryClickEvent event) {
        if (settled) {
            return;
        }
        List<ItemStack> content = new ArrayList<ItemStack>();
        for (int i = 0; i < CONTENT_SLOTS; i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack != null && stack.getType() != Material.AIR) {
                content.add(stack);
            }
        }
        ItemStack cursor = event.getCursor();
        boolean hasCursor = cursor != null && cursor.getType() != Material.AIR;
        if (hasCursor) {
            content.add(cursor);
        }
        if (content.isEmpty()) {
            viewer.sendMessage(Text.c("&c[红包] 红包里还没有放物品，先把物品放进上面的格子吧~"));
            return;
        }
        RedEnvelope env;
        try {
            env = plugin.getRedEnvelopes().createEnvelope(viewer, content, shares, lucky);
        } catch (IllegalArgumentException ex) {
            viewer.sendMessage(Text.c("&c[红包] " + ex.getMessage()));
            renderControls();
            return;
        } catch (Throwable t) {
            plugin.getLogger().warning("创建红包失败: " + t);
            viewer.sendMessage(Text.c("&c[红包] 创建红包失败，请联系管理员查看控制台。"));
            return;
        }
        settled = true;
        if (hasCursor) {
            event.setCursor(null);
        }
        for (int i = 0; i < CONTENT_SLOTS; i++) {
            inventory.setItem(i, null);
        }
        viewer.sendMessage(Text.c("&a[红包] 红包已塞好！剩余 " + plugin.getSettings().redExpireMinutes
                + " 分钟，快来的人有份~"));
        new EnvelopeDetailMenu(plugin, viewer, env).open();
    }

    // ------------------------------------------------------------------ 取消 / 退回

    private List<ItemStack> takeContent() {
        List<ItemStack> out = new ArrayList<ItemStack>();
        for (int i = 0; i < CONTENT_SLOTS; i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack != null && stack.getType() != Material.AIR) {
                out.add(stack);
                inventory.setItem(i, null);
            }
        }
        return out;
    }

    private void giveBack(List<ItemStack> items) {
        int dropped = 0;
        for (ItemStack stack : items) {
            HashMap<Integer, ItemStack> left = viewer.getInventory().addItem(stack);
            if (left != null && !left.isEmpty()) {
                for (ItemStack rest : left.values()) {
                    viewer.getWorld().dropItemNaturally(viewer.getLocation(), rest);
                    dropped += rest.getAmount();
                }
            }
        }
        viewer.updateInventory();
        if (dropped > 0) {
            viewer.sendMessage(Text.c("&e[红包] 背包满了，有 &f" + dropped + "&e 件物品掉在你脚下"));
        }
    }

    private void cancelAndRefund(boolean message) {
        if (settled) {
            return;
        }
        settled = true;
        List<ItemStack> content = takeContent();
        giveBack(content);
        if (message) {
            viewer.sendMessage(Text.c("&e[红包] 已取消塞红包，物品已退回。"));
        }
        viewer.closeInventory();
    }

    @Override
    public void handleClose(InventoryCloseEvent event) {
        if (settled) {
            return;
        }
        settled = true;
        List<ItemStack> content = takeContent();
        giveBack(content);
        viewer.sendMessage(Text.c("&e[红包] 已关闭塞红包界面，物品已退回。"));
    }

    /** 关服或玩家退出时由插件调用：把编辑区与光标上的物品退回。 */
    public void forceRefund(boolean close) {
        if (settled) {
            return;
        }
        settled = true;
        List<ItemStack> content = takeContent();
        try {
            if (viewer.getOpenInventory() != null
                    && viewer.getOpenInventory().getTopInventory().getHolder() == this) {
                ItemStack cursor = viewer.getOpenInventory().getCursor();
                if (cursor != null && cursor.getType() != Material.AIR) {
                    content.add(cursor);
                    viewer.getOpenInventory().setCursor(null);
                }
            }
        } catch (Throwable ignored) {
        }
        giveBack(content);
        if (close && viewer.isOnline()) {
            viewer.closeInventory();
        }
    }

    public boolean isSettled() {
        return settled;
    }
}
