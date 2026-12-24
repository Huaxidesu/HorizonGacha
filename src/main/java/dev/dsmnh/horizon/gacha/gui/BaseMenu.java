package dev.dsmnh.horizon.gacha.gui;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.util.BogoSortGuard;

/** 54 格箱子菜单基类：默认吞掉所有点击并交给子类处理。 */
public abstract class BaseMenu implements InventoryHolder {

    public static final int SIZE = 54;

    protected final HorizonGachaPlugin plugin;
    protected final Player viewer;
    protected final Inventory inventory;

    protected BaseMenu(HorizonGachaPlugin plugin, Player viewer, String title) {
        this.plugin = plugin;
        this.viewer = viewer;
        this.inventory = Bukkit.createInventory(this, SIZE, title);
        BogoSortGuard guard = plugin.getSortGuard();
        if (guard != null) {
            guard.protect(this.inventory);
        }
    }

    @Override
    public Inventory getInventory() {
        return inventory;
    }

    public void open() {
        viewer.openInventory(inventory);
    }

    public void handleClick(InventoryClickEvent event) {
        event.setCancelled(true);
        event.setResult(Event.Result.DENY);
        onClick(event);
        resyncLater();
    }

    /**
     * 编辑界面专用的危险动作拦截：双击收集（会把全容器同材质物品吸到光标，包含只读图标）、
     * 创造模式克隆、未知动作一律取消并刷新客户端。
     */
    protected boolean denyDangerousEditAction(InventoryClickEvent event) {
        InventoryAction action = event.getAction();
        if (action == InventoryAction.COLLECT_TO_CURSOR || action == InventoryAction.CLONE_STACK
                || action == InventoryAction.UNKNOWN) {
            event.setCancelled(true);
            event.setResult(Event.Result.DENY);
            resyncLater();
            return true;
        }
        return false;
    }

    /**
     * 编辑界面中从玩家背包 Shift 点击时，取消原版跨容器自动移动，只把物品合并/放入内容区，
     * 避免自动整理或 Shift 点击把按钮区物品带走。返回 true 表示事件已处理，调用方应刷新按钮。
     */
    protected boolean handleBottomShiftIntoContent(InventoryClickEvent event, int contentSlots) {
        if (!event.isShiftClick()) {
            return false;
        }
        event.setCancelled(true);
        event.setResult(Event.Result.DENY);
        Inventory clicked = event.getClickedInventory();
        if (clicked == null) {
            return true;
        }
        ItemStack moving = clicked.getItem(event.getSlot());
        if (moving == null || moving.getType() == Material.AIR || moving.getAmount() <= 0) {
            return true;
        }
        ItemStack remaining = moving.clone();
        for (int i = 0; i < contentSlots && remaining.getAmount() > 0; i++) {
            ItemStack slot = inventory.getItem(i);
            if (slot == null || slot.getType() == Material.AIR) {
                inventory.setItem(i, remaining.clone());
                remaining.setAmount(0);
                break;
            }
            if (slot.isSimilar(remaining)) {
                int max = Math.min(64, slot.getMaxStackSize());
                if (slot.getAmount() < max) {
                    int can = Math.min(remaining.getAmount(), max - slot.getAmount());
                    ItemStack merged = slot.clone();
                    merged.setAmount(slot.getAmount() + can);
                    inventory.setItem(i, merged);
                    remaining.setAmount(remaining.getAmount() - can);
                }
            }
        }
        clicked.setItem(event.getSlot(), remaining.getAmount() > 0 ? remaining : null);
        viewer.updateInventory();
        return true;
    }

    /** 取消点击或拖拽后下一 tick 刷新客户端，避免残留幽灵物品。 */
    public void resyncLater() {
        Bukkit.getScheduler().runTask(plugin, new Runnable() {
            @Override
            public void run() {
                if (viewer != null && viewer.isOnline()) {
                    viewer.updateInventory();
                }
            }
        });
    }

    protected void onClick(InventoryClickEvent event) {
    }

    public void handleDrag(InventoryDragEvent event) {
        event.setCancelled(true);
    }

    public void handleClose(InventoryCloseEvent event) {
    }

    protected void fillBorder() {
        for (int i = 0; i < SIZE; i++) {
            if (inventory.getItem(i) == null) {
                inventory.setItem(i, Icons.border());
            }
        }
    }

    protected void put(int slot, org.bukkit.inventory.ItemStack item) {
        inventory.setItem(slot, item);
    }
}
