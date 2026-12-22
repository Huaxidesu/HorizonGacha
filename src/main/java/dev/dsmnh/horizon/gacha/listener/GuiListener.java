package dev.dsmnh.horizon.gacha.listener;

import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import dev.dsmnh.horizon.gacha.gui.BaseMenu;

/** 把 Bukkit 的箱子界面事件交给对应菜单对象处理。 */
public final class GuiListener implements Listener {

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent event) {
        Inventory top = event.getView().getTopInventory();
        InventoryHolder holder = top == null ? null : top.getHolder();
        if (!(holder instanceof BaseMenu)) {
            return;
        }
        // 创造模式中键取物会走 InventoryCreativeEvent：一律禁止，且清空可能被复制到光标上的物品。
        if (event instanceof InventoryCreativeEvent) {
            event.setCancelled(true);
            event.setResult(Event.Result.DENY);
            ((InventoryCreativeEvent) event).setCursor(null);
            ((BaseMenu) holder).resyncLater();
            return;
        }
        ((BaseMenu) holder).handleClick(event);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent event) {
        Inventory top = event.getView().getTopInventory();
        InventoryHolder holder = top == null ? null : top.getHolder();
        if (holder instanceof BaseMenu) {
            ((BaseMenu) holder).handleDrag(event);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        InventoryHolder holder = event.getInventory().getHolder();
        if (holder instanceof BaseMenu) {
            ((BaseMenu) holder).handleClose(event);
        }
    }
}
