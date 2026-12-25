package dev.dsmnh.horizon.gacha.gui;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.ItemStack;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.service.GiftService;
import dev.dsmnh.horizon.gacha.util.Messages;

/** 指定红包编辑界面：0–26 格放入要发送的物品；取消、关闭或退出全部退回。 */
public final class GiftEditMenu extends BaseMenu {

    public static final int CONTENT_SLOTS = 27;
    private final GiftService.Recipient target;
    private boolean settled;

    public GiftEditMenu(HorizonGachaPlugin plugin, Player viewer, GiftService.Recipient target) {
        super(plugin, viewer, plugin.getMessages().get("giftedit.title", "target", target == null ? "" : target.name));
        this.target = target;
        renderControls();
    }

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

    private int totalStacks() {
        int n = 0;
        for (int i = 0; i < CONTENT_SLOTS; i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack != null && stack.getType() != Material.AIR) {
                n++;
            }
        }
        return n;
    }

    private void renderControls() {
        Messages msg = plugin.getMessages();
        for (int i = CONTENT_SLOTS; i < SIZE; i++) {
            put(i, Icons.border());
        }
        boolean online = target != null && plugin.getGift().isOnlineAnywhere(target);
        String server = target == null || target.server == null || target.server.isEmpty() ? msg.get("gift.server.unknown") : target.server;
        put(28, Icons.skull(target == null ? "" : target.name, msg.get("giftedit.recipient.name", "target", target == null ? "" : target.name),
                msg.list("giftedit.recipient.lore", "state", online ? msg.get("common.online") : msg.get("common.offline"), "server", server)));
        int stacks = totalStacks();
        int units = totalUnits();
        put(30, Icons.make(Material.PAPER, 0, msg.get("giftedit.stats.name"),
                msg.list("giftedit.stats.lore", "stacks", stacks, "units", units, "max", plugin.getSettings().giftMaxStacks)));
        put(32, Icons.make(Material.BOOK, 0, msg.get("giftedit.help.name"), msg.list("giftedit.help.lore")));
        List<String> confirmLore = new ArrayList<String>();
        if (stacks > 0) {
            confirmLore.addAll(msg.list("giftedit.confirm.lore.ready", "stacks", stacks, "units", units,
                    "target", target == null ? "" : target.name));
        } else {
            confirmLore.add(msg.get("giftedit.confirm.lore.empty"));
        }
        put(38, Icons.make(Material.EMERALD_BLOCK, 0, msg.get("giftedit.confirm.name"), confirmLore));
        put(40, Icons.make(Material.REDSTONE_BLOCK, 0, msg.get("giftedit.cancel.name"), msg.list("giftedit.cancel.lore")));
        put(42, Icons.make(Material.ARROW, 0, msg.get("giftedit.back.name"), msg.list("giftedit.back.lore")));
        put(49, Icons.close(msg));
    }

    @Override
    public void handleClick(InventoryClickEvent event) {
        if (denyDangerousEditAction(event)) {
            return;
        }
        int raw = event.getRawSlot();
        if (raw < 0) {
            event.setCancelled(true);
            event.setResult(Event.Result.DENY);
            return;
        }
        boolean top = raw < SIZE;
        if (!top) {
            if (handleBottomShiftIntoContent(event, CONTENT_SLOTS)) {
                renderControls();
            } else {
                scheduleRefresh();
            }
            return;
        }
        if (raw < CONTENT_SLOTS) {
            scheduleRefresh();
            return;
        }
        event.setCancelled(true);
        event.setResult(Event.Result.DENY);
        if (raw == 32) {
            plugin.getGift().sendGuide(viewer);
        } else if (raw == 38) {
            confirm(event);
        } else if (raw == 40) {
            cancelAndRefund(true);
        } else if (raw == 42) {
            cancelAndRefund(false);
            if (viewer.isOnline()) {
                new GiftSelectMenu(plugin, viewer, 0).open();
            }
        } else if (raw == 49) {
            viewer.closeInventory();
        }
    }

    @Override
    public void handleDrag(InventoryDragEvent event) {
        for (Integer raw : event.getRawSlots()) {
            if (raw == null) {
                continue;
            }
            if (raw >= CONTENT_SLOTS && raw < SIZE) {
                event.setCancelled(true);
                event.setResult(Event.Result.DENY);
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
                        || viewer.getOpenInventory().getTopInventory().getHolder() != GiftEditMenu.this) {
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
        Messages msg = plugin.getMessages();
        List<ItemStack> content = new ArrayList<ItemStack>();
        for (int i = 0; i < CONTENT_SLOTS; i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack != null && stack.getType() != Material.AIR) {
                content.add(stack.clone());
            }
        }
        ItemStack cursor = event.getCursor();
        boolean hasCursor = cursor != null && cursor.getType() != Material.AIR;
        if (hasCursor) {
            content.add(cursor.clone());
        }
        if (content.isEmpty()) {
            viewer.sendMessage(msg.get("giftedit.msg.empty"));
            return;
        }
        if (!plugin.getGift().sendFromGui(viewer, target, content)) {
            renderControls();
            return;
        }
        settled = true;
        if (hasCursor) {
            event.setCursor(null);
        }
        for (int i = 0; i < CONTENT_SLOTS; i++) {
            inventory.setItem(i, null);
        }
        viewer.closeInventory();
    }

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
        Messages msg = plugin.getMessages();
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
            viewer.sendMessage(msg.get("giftedit.msg.backpack_full", "count", dropped));
        }
    }

    private void cancelAndRefund(boolean message) {
        if (settled) {
            return;
        }
        settled = true;
        giveBack(takeContent());
        if (message) {
            viewer.sendMessage(plugin.getMessages().get("giftedit.msg.cancelled"));
        }
        viewer.closeInventory();
    }

    @Override
    public void handleClose(InventoryCloseEvent event) {
        if (settled) {
            return;
        }
        settled = true;
        giveBack(takeContent());
        if (viewer.isOnline()) {
            viewer.sendMessage(plugin.getMessages().get("giftedit.msg.closed"));
        }
    }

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
