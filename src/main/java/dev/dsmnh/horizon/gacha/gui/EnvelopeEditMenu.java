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
import dev.dsmnh.horizon.gacha.data.RedEnvelope;
import dev.dsmnh.horizon.gacha.util.Messages;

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
        super(plugin, viewer, plugin.getMessages().get("rededit.title"));
        this.shares = Math.min(plugin.getSettings().redMaxShares,
                Math.max(1, plugin.getSettings().redDefaultShares));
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

    private void renderControls() {
        Messages msg = plugin.getMessages();
        for (int i = CONTENT_SLOTS; i < SIZE; i++) {
            put(i, Icons.border());
        }
        int total = totalUnits();
        int settingsMax = plugin.getSettings().redMaxShares;
        int maxAllowed = total > 0 ? Math.min(settingsMax, Math.max(1, total)) : settingsMax;

        List<String> shareLore = new ArrayList<String>();
        shareLore.addAll(msg.list("rededit.shares.lore.base", "shares", shares, "total", total, "maxAllowed", maxAllowed));
        if (total <= 0) {
            shareLore.add(msg.get("rededit.shares.lore.empty"));
        }
        if (shares > total && total > 0) {
            shareLore.add(msg.get("rededit.shares.lore.over"));
        }
        shareLore.add(msg.get("rededit.shares.lore.controls"));
        put(29, Icons.make(Material.EXP_BOTTLE, 0, msg.get("rededit.shares.name", "shares", shares), shareLore));

        List<String> modeLore = new ArrayList<String>(msg.list(lucky ? "rededit.mode.lore.lucky" : "rededit.mode.lore.equal"));
        modeLore.add(msg.get("rededit.mode.lore.switch"));
        modeLore.add(msg.get("rededit.mode.lore.example", "example", exampleText(total <= 0 ? 13 : total, 5, lucky)));
        put(31, Icons.make(lucky ? Material.GOLD_NUGGET : Material.IRON_INGOT, 0,
                msg.get(lucky ? "rededit.mode.name.lucky" : "rededit.mode.name.equal"), modeLore));

        put(33, Icons.make(Material.WATCH, 0, msg.get("rededit.expire.name", "minutes", plugin.getSettings().redExpireMinutes),
                msg.list("rededit.expire.lore")));
        put(35, Icons.make(Material.BOOK, 0, msg.get("rededit.help.name"), msg.list("rededit.help.lore")));

        List<String> confirmLore = new ArrayList<String>();
        confirmLore.add(msg.get("rededit.confirm.lore.tip"));
        if (total > 0) {
            confirmLore.add(msg.get("rededit.confirm.lore.ready", "total", total, "shares", shares,
                    "mode", msg.get(lucky ? "red.packet.lucky" : "red.packet.equal")));
        } else {
            confirmLore.add(msg.get("rededit.confirm.lore.empty"));
        }
        confirmLore.add(msg.get("rededit.confirm.lore.check"));
        put(38, Icons.make(Material.EMERALD_BLOCK, 0, msg.get("rededit.confirm.name"), confirmLore));
        put(40, Icons.make(Material.REDSTONE_BLOCK, 0, msg.get("rededit.cancel.name"), msg.list("rededit.cancel.lore")));
        put(42, Icons.arrow(msg));
        put(49, Icons.close(msg));
    }

    private String exampleText(int total, int shares, boolean lucky) {
        Messages msg = plugin.getMessages();
        if (total <= 0) {
            return msg.get("rededit.example.none");
        }
        int useShares = Math.max(1, Math.min(shares, total));
        int base = total / useShares;
        int rem = total % useShares;
        if (lucky) {
            return msg.get("rededit.example.lucky");
        }
        if (rem == 0) {
            return msg.get("rededit.example.equal_exact", "count", base);
        }
        return msg.get("rededit.example.equal_mixed", "rem", rem, "more", base + 1, "base", base);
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
        } else if (raw == 49) {
            viewer.closeInventory();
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
        shares = Math.max(1, Math.min(max, shares + step));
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
        Messages msg = plugin.getMessages();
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
            viewer.sendMessage(msg.get("rededit.msg.empty"));
            return;
        }
        RedEnvelope env;
        try {
            env = plugin.getRedEnvelopes().createEnvelope(viewer, content, shares, lucky);
        } catch (IllegalArgumentException ex) {
            viewer.sendMessage(msg.get("rededit.msg.failed_reason", "reason", ex.getMessage()));
            renderControls();
            return;
        } catch (Throwable t) {
            plugin.getLogger().warning("创建红包失败: " + t);
            viewer.sendMessage(msg.get("rededit.msg.failed_internal"));
            return;
        }
        settled = true;
        if (hasCursor) {
            event.setCursor(null);
        }
        for (int i = 0; i < CONTENT_SLOTS; i++) {
            inventory.setItem(i, null);
        }
        viewer.sendMessage(msg.get("rededit.msg.created", "minutes", plugin.getSettings().redExpireMinutes));
        new EnvelopeDetailMenu(plugin, viewer, env).open();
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
            viewer.sendMessage(msg.get("rededit.msg.backpack_full", "count", dropped));
        }
    }

    private void cancelAndRefund(boolean message) {
        if (settled) {
            return;
        }
        settled = true;
        giveBack(takeContent());
        if (message) {
            viewer.sendMessage(plugin.getMessages().get("rededit.msg.cancelled"));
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
        viewer.sendMessage(plugin.getMessages().get("rededit.msg.closed"));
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
