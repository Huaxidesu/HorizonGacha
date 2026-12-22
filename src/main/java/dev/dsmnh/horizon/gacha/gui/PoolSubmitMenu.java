package dev.dsmnh.horizon.gacha.gui;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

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
import dev.dsmnh.horizon.gacha.data.PoolItem;
import dev.dsmnh.horizon.gacha.model.BuffPool;
import dev.dsmnh.horizon.gacha.model.Tier;
import dev.dsmnh.horizon.gacha.service.PoolItemService;
import dev.dsmnh.horizon.gacha.util.Messages;

/** 奖池投稿编辑页：上方 27 格放物品，中间七档虚拟物品选档位，下方确认/取消。 */
public final class PoolSubmitMenu extends BaseMenu {

    public static final int CONTENT_SLOTS = 27;
    private static final int TIER_START = 27;
    private static final int[] TIER_COLORS = {6, 1, 14, 10, 11, 7, 15};

    private final String channel;
    private Tier selectedTier;
    /** 大乐透池专用：false 为默认直接进奖池，true 为本次大乐透开奖必定全部发放。 */
    private boolean guaranteedForDraw;
    private boolean settled;

    public PoolSubmitMenu(HorizonGachaPlugin plugin, Player viewer, String channel) {
        super(plugin, viewer, plugin.getMessages().get(PoolItemService.isLotteryChannel(channel)
                ? "poolsubmit.title.lottery" : "poolsubmit.title.gacha"));
        this.channel = channel;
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
        List<ItemStack> content = content();
        int slots = content.size();
        int types = plugin.getPoolItems().typeKeys(content).size();
        boolean lottery = PoolItemService.isLotteryChannel(channel);

        for (int idx = 0; idx < Tier.values().length; idx++) {
            Tier tier = Tier.values()[idx];
            boolean allowed = plugin.getPoolItems().canUseTier(channel, tier);
            boolean selected = tier == selectedTier;
            if (!allowed) {
                put(TIER_START + idx, Icons.make(Material.STAINED_GLASS_PANE, 14,
                        msg.get("poolsubmit.tier.disabled.name", "tier", tier.getLabel()),
                        msg.list("poolsubmit.tier.disabled.lore")));
                continue;
            }
            List<String> lore = new ArrayList<String>();
            int builtin = lottery ? BuffPool.highTierPool().size() : BuffPool.forTier(tier).size();
            int existing = lottery ? plugin.getPoolItems().countChannel(PoolItem.CHANNEL_LOTTERY)
                    : plugin.getPoolItems().countChannelTier(PoolItem.CHANNEL_GACHA, tier);
            double per = lottery ? 1.0D / Math.max(1, builtin + existing + slots)
                    : (tier.getWeight() / 100.0D) / Math.max(1, builtin + existing + slots);
            String keyBase = lottery ? "poolsubmit.tier.lore.lottery" : "poolsubmit.tier.lore.gacha";
            lore.addAll(msg.list(keyBase, "builtin", builtin, "existing", existing, "slots", slots,
                    "chance", PoolItemService.formatPercent(per)));
            if (selected) {
                lore.add(msg.get("poolsubmit.tier.selected_lore"));
            }
            put(TIER_START + idx, Icons.make(Material.WOOL, TIER_COLORS[idx],
                    msg.get(selected ? "poolsubmit.tier.name.selected" : "poolsubmit.tier.name.normal",
                            "tier", tier.getDisplay(), "weight", tier.getWeight()), lore));
        }

        List<String> info = new ArrayList<String>();
        if (selectedTier == null) {
            info.addAll(msg.list("poolsubmit.info.none"));
        } else {
            info.addAll(msg.list("poolsubmit.info.base", "channel", plugin.getPoolItems().channelLabel(channel),
                    "tier", selectedTier.getDisplay(), "weight", selectedTier.getWeight()));
            if (lottery) {
                if (guaranteedForDraw) {
                    info.addAll(msg.list("poolsubmit.info.calc.lottery.current", "slots", slots));
                } else {
                    int builtin = BuffPool.forTier(selectedTier).size();
                    int existing = plugin.getPoolItems().countNormalLotteryTier(selectedTier);
                    int total = builtin + existing + slots;
                    double per = (selectedTier.getWeight() / 100.0D) / Math.max(1, total);
                    info.addAll(msg.list("poolsubmit.info.calc.lottery.pool", "weight", selectedTier.getWeight(),
                            "builtin", builtin, "existing", existing, "slots", slots, "total", total,
                            "chance", PoolItemService.formatPercent(per)));
                }
            } else {
                int builtin = BuffPool.forTier(selectedTier).size();
                int existing = plugin.getPoolItems().countChannelTier(PoolItem.CHANNEL_GACHA, selectedTier);
                double per = (selectedTier.getWeight() / 100.0D) / Math.max(1, builtin + existing + slots);
                info.addAll(msg.list("poolsubmit.info.calc.gacha", "builtin", builtin, "existing", existing,
                        "slots", slots, "total", builtin + existing + slots,
                        "chance", PoolItemService.formatPercent(per)));
            }
            info.add(msg.get("poolsubmit.info.note"));
        }
        put(36, Icons.make(Material.BOOK, 0, msg.get("poolsubmit.info.name"), info));

        List<String> quota = new ArrayList<String>();
        List<PoolItem> mine = plugin.getPoolItems().byChannelForDonor(viewer, channel);
        if (plugin.getPoolItems().isAdmin(viewer)) {
            quota.addAll(msg.list("poolsubmit.quota.admin", "slots", slots, "types", types));
        } else {
            Set<String> usedTypes = new HashSet<String>();
            for (PoolItem item : mine) {
                usedTypes.add(plugin.getPoolItems().typeKey(item.item));
            }
            Set<String> afterTypes = new HashSet<String>(usedTypes);
            afterTypes.addAll(plugin.getPoolItems().typeKeys(content));
            int maxSlots = plugin.getSettings().poolMaxItems;
            int maxTypes = plugin.getSettings().poolMaxTypes;
            boolean over = mine.size() + slots > maxSlots || afterTypes.size() > maxTypes;
            quota.addAll(msg.list("poolsubmit.quota.lore", "usedSlots", mine.size(), "maxSlots", maxSlots,
                    "usedTypes", usedTypes.size(), "maxTypes", maxTypes, "slots", slots, "types", types,
                    "afterSlots", mine.size() + slots, "afterTypes", afterTypes.size()));
            if (over) {
                quota.add(msg.get("poolsubmit.quota.over"));
            }
        }
        put(37, Icons.make(Material.PAPER, 0, msg.get("poolsubmit.quota.name"), quota));

        List<String> confirm = new ArrayList<String>();
        confirm.add(msg.get("poolsubmit.confirm.lore.tip"));
        if (slots == 0) {
            confirm.add(msg.get("poolsubmit.confirm.lore.empty"));
        } else if (selectedTier == null) {
            confirm.add(msg.get("poolsubmit.confirm.lore.no_tier"));
        } else {
            confirm.add(msg.get("poolsubmit.confirm.lore.ready", "slots", slots, "tier", selectedTier.getDisplay()));
            confirm.add(msg.get("poolsubmit.confirm.lore.submit_tip"));
        }
        put(38, Icons.make(Material.EMERALD_BLOCK, 0, msg.get("poolsubmit.confirm.name"), confirm));
        put(40, Icons.make(Material.REDSTONE_BLOCK, 0, msg.get("poolsubmit.cancel.name"), msg.list("poolsubmit.cancel.lore")));
        put(42, Icons.make(Material.ARROW, 0, msg.get("poolsubmit.back.name"), msg.list("poolsubmit.back.lore")));
        put(49, Icons.close(msg));
        if (PoolItemService.isLotteryChannel(channel)) {
            String modeKey = guaranteedForDraw ? "current" : "pool";
            put(41, Icons.make(guaranteedForDraw ? Material.ENDER_CHEST : Material.CHEST, 0,
                    msg.get("poolsubmit.drawmode.name", "mode", msg.get("poolsubmit.drawmode.mode." + modeKey)),
                    msg.list("poolsubmit.drawmode.lore." + modeKey)));
        }
        if (plugin.getPoolItems().isAdmin(viewer)) {
            put(43, Icons.make(Material.COMMAND_MINECART, 0, msg.get("lottery.admin.button.name"),
                    msg.list("poolsubmit.admin.button.lore")));
        }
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
        if (raw >= TIER_START && raw < TIER_START + Tier.values().length) {
            Tier tier = Tier.values()[raw - TIER_START];
            if (!plugin.getPoolItems().canUseTier(channel, tier)) {
                viewer.sendMessage(plugin.getMessages().get("poolsubmit.msg.tier_disabled"));
                return;
            }
            selectedTier = tier;
            renderControls();
        } else if (raw == 38) {
            confirm(event);
        } else if (raw == 40) {
            cancelAndRefund(true);
        } else if (raw == 41 && PoolItemService.isLotteryChannel(channel)) {
            guaranteedForDraw = !guaranteedForDraw;
            viewer.sendMessage(plugin.getMessages().get(guaranteedForDraw
                    ? "poolsubmit.drawmode.chat.current" : "poolsubmit.drawmode.chat.pool"));
            renderControls();
        } else if (raw == 42) {
            cancelAndRefund(true);
            new PoolHubMenu(plugin, viewer).open();
        } else if (raw == 43 && plugin.getPoolItems().isAdmin(viewer)) {
            cancelAndRefund(true);
            new SpecialPrizeMenu(plugin, viewer).open();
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
                        || viewer.getOpenInventory().getTopInventory().getHolder() != PoolSubmitMenu.this) {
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
        List<ItemStack> content = content();
        ItemStack cursor = event.getCursor();
        boolean hasCursor = cursor != null && cursor.getType() != Material.AIR;
        if (hasCursor) {
            content.add(cursor);
        }
        if (content.isEmpty()) {
            viewer.sendMessage(msg.get("poolsubmit.msg.empty"));
            return;
        }
        if (selectedTier == null) {
            viewer.sendMessage(msg.get("poolsubmit.msg.no_tier"));
            return;
        }
        List<PoolItem> created;
        try {
            created = plugin.getPoolItems().submit(viewer, channel, selectedTier, content, guaranteedForDraw);
        } catch (IllegalArgumentException ex) {
            viewer.sendMessage(msg.get("poolsubmit.msg.failed_reason", "reason", ex.getMessage()));
            renderControls();
            return;
        } catch (Throwable t) {
            plugin.getLogger().warning("奖池投稿失败: " + t);
            viewer.sendMessage(msg.get("poolsubmit.msg.failed_internal"));
            return;
        }
        settled = true;
        if (hasCursor) {
            event.setCursor(null);
        }
        for (int i = 0; i < CONTENT_SLOTS; i++) {
            inventory.setItem(i, null);
        }
        StringBuilder names = new StringBuilder();
        int shown = Math.min(4, created.size());
        for (int i = 0; i < shown; i++) {
            if (i > 0) {
                names.append(msg.get("common.list_sep"));
            }
            names.append(created.get(i).describe());
        }
        if (created.size() > shown) {
            names.append(msg.get("common.more_items", "count", created.size() - shown));
        }
        String quotaText = plugin.getPoolItems().isAdmin(viewer) ? msg.get("poolsubmit.success.quota_admin")
                : msg.get("poolsubmit.success.quota", "used", plugin.getPoolItems().byChannelForDonor(viewer, channel).size(),
                        "max", plugin.getSettings().poolMaxItems);
        boolean guaranteed = PoolItemService.isLotteryChannel(channel) && guaranteedForDraw;
        viewer.sendMessage(msg.get(guaranteed ? "poolsubmit.success.current" : "poolsubmit.success.msg",
                "channel", plugin.getPoolItems().channelLabel(channel),
                "slots", created.size(), "tier", selectedTier.getDisplay(),
                "chance", plugin.getPoolItems().chanceText(created.get(0)),
                "items", names.toString(), "quota", quotaText));
        new PoolListMenu(plugin, viewer, channel, 0).open();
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
            viewer.sendMessage(msg.get("poolsubmit.msg.backpack_full", "count", dropped));
        }
    }

    private void cancelAndRefund(boolean message) {
        if (settled) {
            return;
        }
        settled = true;
        giveBack(takeContent());
        if (message) {
            viewer.sendMessage(plugin.getMessages().get("poolsubmit.msg.cancelled"));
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
        viewer.sendMessage(plugin.getMessages().get("poolsubmit.msg.closed"));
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
