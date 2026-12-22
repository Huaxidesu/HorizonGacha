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
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.SpecialItem;
import dev.dsmnh.horizon.gacha.util.Messages;

/** 管理员设置大乐透天选之人奖项：存入物品、取回已存物品、调整最低参加人数。 */
public final class SpecialPrizeMenu extends BaseMenu {

    public static final int CONTENT_SLOTS = 27;

    private boolean settled;

    public SpecialPrizeMenu(HorizonGachaPlugin plugin, Player viewer) {
        super(plugin, viewer, plugin.getMessages().get("special.title"));
        renderControls();
    }

    private List<ItemStack> content() {
        List<ItemStack> out = new ArrayList<ItemStack>();
        for (int i = 0; i < CONTENT_SLOTS; i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack != null && stack.getType() != Material.AIR && stack.getAmount() > 0) {
                out.add(stack);
            }
        }
        return out;
    }

    private void renderControls() {
        Messages msg = plugin.getMessages();
        for (int i = CONTENT_SLOTS; i < SIZE; i++) {
            put(i, Icons.border());
        }
        int threshold = plugin.getLottery().getSpecialThreshold();
        int joined = plugin.getLottery().enteredCount();
        List<SpecialItem> stored = plugin.getLottery().listSpecialItems();
        List<ItemStack> staging = content();

        put(28, Icons.make(Material.REDSTONE, 0, msg.get("special.btn.minus5.name"), msg.list("special.btn.adjust.lore")));
        put(29, Icons.make(Material.REDSTONE, 0, msg.get("special.btn.minus1.name"), msg.list("special.btn.adjust.lore")));
        put(30, Icons.make(Material.PAPER, 0, msg.get("special.threshold.name", "threshold", threshold),
                msg.list("special.threshold.lore", "threshold", threshold, "joined", joined)));
        put(31, Icons.make(Material.EMERALD, 0, msg.get("special.btn.plus1.name"), msg.list("special.btn.adjust.lore")));
        put(32, Icons.make(Material.EMERALD, 0, msg.get("special.btn.plus5.name"), msg.list("special.btn.adjust.lore")));

        List<String> infoLore = new ArrayList<String>();
        infoLore.addAll(msg.list("special.info.lore.header", "count", stored.size()));
        if (stored.isEmpty()) {
            infoLore.addAll(msg.list("special.info.lore.empty"));
        } else {
            int shown = Math.min(16, stored.size());
            for (int i = 0; i < shown; i++) {
                infoLore.add(msg.get("special.info.lore.item", "item", stored.get(i).describe()));
            }
            if (stored.size() > shown) {
                infoLore.add(msg.get("special.info.lore.more", "count", stored.size() - shown));
            }
            infoLore.add(msg.get("special.info.lore.tip"));
        }
        put(34, Icons.make(Material.BOOK, 0, msg.get("special.info.name", "count", stored.size()), infoLore));

        put(38, Icons.make(Material.EMERALD_BLOCK, 0, msg.get("special.confirm.name"),
                msg.list("special.confirm.lore", "slots", staging.size())));
        put(40, Icons.make(Material.CHEST, 0, msg.get("special.withdraw.name"),
                msg.list("special.withdraw.lore", "count", stored.size())));
        put(42, Icons.make(Material.ARROW, 0, msg.get("special.back.name"), msg.list("special.back.lore")));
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
        if (!plugin.getPoolItems().isAdmin(viewer)) {
            event.setCancelled(true);
            viewer.sendMessage(plugin.getMessages().get("special.msg.not_admin"));
            viewer.closeInventory();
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
        if (raw == 28) {
            adjustThreshold(-5);
        } else if (raw == 29) {
            adjustThreshold(-1);
        } else if (raw == 31) {
            adjustThreshold(1);
        } else if (raw == 32) {
            adjustThreshold(5);
        } else if (raw == 38) {
            confirmAdd(event);
        } else if (raw == 40) {
            withdrawStored();
        } else if (raw == 42) {
            cancelAndRefund(true);
            new LotteryMenu(plugin, viewer).open();
        } else if (raw == 49) {
            viewer.closeInventory();
        }
    }

    @Override
    public void handleDrag(InventoryDragEvent event) {
        for (Integer raw : event.getRawSlots()) {
            if (raw != null && raw >= CONTENT_SLOTS && raw < SIZE) {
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
                        || viewer.getOpenInventory().getTopInventory().getHolder() != SpecialPrizeMenu.this) {
                    return;
                }
                renderControls();
            }
        }, 1L);
    }

    private void adjustThreshold(int delta) {
        Messages msg = plugin.getMessages();
        try {
            int next = plugin.getLottery().adjustSpecialThreshold(delta);
            if (next <= 0) {
                viewer.sendMessage(msg.get("special.msg.threshold_failed"));
            } else {
                viewer.sendMessage(msg.get("special.msg.threshold", "threshold", next));
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("调整天选之人最低参加人数失败: " + t);
            viewer.sendMessage(msg.get("special.msg.threshold_failed"));
        }
        renderControls();
    }

    private void confirmAdd(InventoryClickEvent event) {
        Messages msg = plugin.getMessages();
        List<ItemStack> content = content();
        ItemStack cursor = event.getCursor();
        boolean hasCursor = cursor != null && cursor.getType() != Material.AIR;
        if (hasCursor) {
            content.add(cursor);
        }
        if (content.isEmpty()) {
            viewer.sendMessage(msg.get("special.msg.empty"));
            return;
        }
        List<SpecialItem> created;
        try {
            created = plugin.getLottery().addSpecialItems(viewer, content);
        } catch (IllegalArgumentException ex) {
            viewer.sendMessage(msg.get("special.msg.failed_reason", "reason", ex.getMessage()));
            renderControls();
            return;
        } catch (Throwable t) {
            plugin.getLogger().warning("存入天选之人奖项失败: " + t);
            viewer.sendMessage(msg.get("special.msg.failed_reason", "reason",
                    t.getMessage() == null ? msg.get("special.msg.db_failed") : t.getMessage()));
            renderControls();
            return;
        }
        if (hasCursor) {
            event.setCursor(null);
        }
        for (int i = 0; i < CONTENT_SLOTS; i++) {
            inventory.setItem(i, null);
        }
        int total = plugin.getLottery().listSpecialItems().size();
        viewer.sendMessage(msg.get("special.msg.added", "slots", created.size(), "total", total));
        renderControls();
    }

    private void withdrawStored() {
        Messages msg = plugin.getMessages();
        List<SpecialItem> stored = plugin.getLottery().listSpecialItems();
        if (stored.isEmpty()) {
            viewer.sendMessage(msg.get("special.msg.withdraw_empty"));
            return;
        }
        List<ItemStack> items;
        try {
            items = plugin.getLottery().withdrawSpecialItems();
        } catch (Throwable t) {
            plugin.getLogger().warning("取回天选之人奖项失败: " + t);
            viewer.sendMessage(msg.get("special.msg.failed_reason", "reason",
                    t.getMessage() == null ? msg.get("special.msg.db_failed") : t.getMessage()));
            return;
        }
        giveBack(items);
        viewer.sendMessage(msg.get("special.msg.withdrawn", "count", items.size()));
        renderControls();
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
            viewer.sendMessage(msg.get("special.msg.backpack_full", "count", dropped));
        }
    }

    private void cancelAndRefund(boolean message) {
        if (settled) {
            return;
        }
        settled = true;
        List<ItemStack> rest = takeContent();
        giveBack(rest);
        if (message && !rest.isEmpty()) {
            viewer.sendMessage(plugin.getMessages().get("special.msg.cancelled"));
        }
        viewer.closeInventory();
    }

    @Override
    public void handleClose(InventoryCloseEvent event) {
        if (settled) {
            return;
        }
        settled = true;
        List<ItemStack> rest = takeContent();
        if (!rest.isEmpty()) {
            giveBack(rest);
            viewer.sendMessage(plugin.getMessages().get("special.msg.closed"));
        }
    }

    /** 关服或玩家退出时由插件调用：退回编辑区与光标上的物品。 */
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
