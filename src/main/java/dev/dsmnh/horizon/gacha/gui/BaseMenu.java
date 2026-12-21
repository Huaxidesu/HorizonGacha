package dev.dsmnh.horizon.gacha.gui;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;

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
        onClick(event);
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
