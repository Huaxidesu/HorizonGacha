package dev.dsmnh.horizon.gacha.gui;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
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
import dev.dsmnh.horizon.gacha.util.Text;

/** 奖池投稿编辑页：上方 27 格放物品，中间七档虚拟物品选档位，下方确认/取消。 */
public final class PoolSubmitMenu extends BaseMenu {

    public static final int CONTENT_SLOTS = 27;
    private static final int TIER_START = 27;
    private static final int[] TIER_COLORS = {6, 1, 14, 10, 11, 7, 15};

    private final String channel;
    private Tier selectedTier;
    private boolean settled;

    public PoolSubmitMenu(HorizonGachaPlugin plugin, Player viewer, String channel) {
        super(plugin, viewer, "§6奖池投稿 · " + PoolItemService.channelLabel(channel));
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
            String name;
            List<String> lore = new ArrayList<String>();
            if (!allowed) {
                name = "§8" + tier.getLabel() + " 档 · 大乐透池不可用";
                lore.add("§c大乐透池只接收 SSR / S / A / B 档。");
                lore.add("§7本档只能放进抽卡池。");
                put(TIER_START + idx, Icons.make(Material.STAINED_GLASS_PANE, 14, name, lore.toArray(new String[0])));
                continue;
            }
            name = (selected ? "§a✔ 已选 " : "") + tier.getDisplay() + "§7 档 · 权重 " + tier.getWeight() + "%";
            lore.add("§7点击选择本档");
            int builtin = lottery ? BuffPool.highTierPool().size() : BuffPool.forTier(tier).size();
            int existing = lottery ? plugin.getPoolItems().countChannel(PoolItem.CHANNEL_LOTTERY)
                    : plugin.getPoolItems().countChannelTier(PoolItem.CHANNEL_GACHA, tier);
            if (lottery) {
                lore.add("§7大乐透高档内置 buff：§f" + builtin + "§7 条");
                lore.add("§7当前大乐透池玩家投稿：§f" + existing + "§7 格");
                double per = 1.0D / Math.max(1, builtin + existing + slots);
                lore.add("§7加入本页 §e" + slots + "§7 格后，每条命中率约 §e" + PoolItemService.formatPercent(per));
            } else {
                lore.add("§7本档内置 buff：§f" + builtin + "§7 条");
                lore.add("§7本档当前玩家投稿：§f" + existing + "§7 格");
                double per = (tier.getWeight() / 100.0D) / Math.max(1, builtin + existing + slots);
                lore.add("§7加入本页 §e" + slots + "§7 格后，每条命中率约 §e" + PoolItemService.formatPercent(per));
            }
            if (selected) {
                lore.add("§a✔ 已选择本档，点下方「确认放入」提交");
            }
            put(TIER_START + idx, Icons.make(Material.WOOL, TIER_COLORS[idx], name, lore.toArray(new String[0])));
        }

        // 当前档位与概率说明
        List<String> info = new ArrayList<String>();
        if (selectedTier == null) {
            info.add("§c还没有选择档位。");
            info.add("§7请点击上方一排档位图标，");
            info.add("§7例如「SSR 档 · 权重 2%」。");
            info.add("§7每个格子算一个独立奖池物品，");
            info.add("§7一组物品放一格也只算一个。");
        } else {
            info.add("§7渠道：§f" + PoolItemService.channelLabel(channel));
            info.add("§7已选档位：" + selectedTier.getDisplay() + "§7（权重 " + selectedTier.getWeight() + "%）");
            if (lottery) {
                int builtin = BuffPool.highTierPool().size();
                int existing = plugin.getPoolItems().countChannel(PoolItem.CHANNEL_LOTTERY);
                double per = 1.0D / Math.max(1, builtin + existing + slots);
                info.add("§7高档内置 " + builtin + " 条 + 玩家投稿 " + existing + " 格");
                info.add("§7本页加入 " + slots + " 格后共 " + (builtin + existing + slots) + " 条");
                info.add("§7每条命中率约 §e" + PoolItemService.formatPercent(per));
            } else {
                int builtin = BuffPool.forTier(selectedTier).size();
                int existing = plugin.getPoolItems().countChannelTier(PoolItem.CHANNEL_GACHA, selectedTier);
                double per = (selectedTier.getWeight() / 100.0D) / Math.max(1, builtin + existing + slots);
                info.add("§7本档内置 " + builtin + " 条 + 玩家投稿 " + existing + " 格");
                info.add("§7本页加入 " + slots + " 格后共 " + (builtin + existing + slots) + " 条");
                info.add("§7每条命中率约 §e" + PoolItemService.formatPercent(per));
            }
            info.add("§8概率会随其他玩家投稿变化，以抽卡时为准。");
        }
        put(36, Icons.make(Material.BOOK, 0, "§6当前档位与概率", info.toArray(new String[0])));

        // 额度说明
        List<String> quota = new ArrayList<String>();
        List<PoolItem> mine = plugin.getPoolItems().byChannelForDonor(viewer, channel);
        if (plugin.getPoolItems().isAdmin(viewer)) {
            quota.add("§a管理员不受投稿上限限制。");
            quota.add("§7当前本页放入：§e" + slots + "§7 格 · §e" + types + "§7 种");
        } else {
            Set<String> usedTypes = new HashSet<String>();
            for (PoolItem item : mine) {
                usedTypes.add(plugin.getPoolItems().typeKey(item.item));
            }
            Set<String> afterTypes = new HashSet<String>(usedTypes);
            afterTypes.addAll(plugin.getPoolItems().typeKeys(content));
            int maxSlots = plugin.getSettings().poolMaxItems;
            int maxTypes = plugin.getSettings().poolMaxTypes;
            quota.add("§7本渠道已用：§e" + mine.size() + "§7 / " + maxSlots + " 格");
            quota.add("§7已用种类：§e" + usedTypes.size() + "§7 / " + maxTypes + " 种");
            quota.add("§7本页放入：§e" + slots + "§7 格 · §e" + types + "§7 种");
            quota.add((mine.size() + slots > maxSlots || afterTypes.size() > maxTypes ? "§c" : "§7")
                    + "放入后：§e" + (mine.size() + slots) + "§7 格 · §e" + afterTypes.size() + "§7 种");
            if (mine.size() + slots > maxSlots || afterTypes.size() > maxTypes) {
                quota.add("§c超出上限，请减少物品后再确认。");
            }
        }
        put(37, Icons.make(Material.PAPER, 0, "§7投稿额度", quota.toArray(new String[0])));

        List<String> confirm = new ArrayList<String>();
        confirm.add("§7点击后把上方每个格子作为一个独立奖池物品。");
        if (slots == 0) {
            confirm.add("§c还没有放入物品。");
        } else if (selectedTier == null) {
            confirm.add("§c请先点击档位图标选择档位。");
        } else {
            confirm.add("§7将放入：§e" + slots + "§7 格 " + selectedTier.getDisplay() + "§7 档物品。");
            confirm.add("§7提交后物品进入奖池，编辑区清空。");
        }
        put(38, Icons.make(Material.EMERALD_BLOCK, 0, "§a确认放入", confirm.toArray(new String[0])));
        put(40, Icons.make(Material.REDSTONE_BLOCK, 0, "§c取消并退回物品", "§7关闭界面也会自动退回。"));
        put(42, Icons.make(Material.ARROW, 0, "§7返回奖池投稿中心", "§7物品会自动退回。"));
        put(49, Icons.close());
    }

    @Override
    public void handleClick(InventoryClickEvent event) {
        int raw = event.getRawSlot();
        if (raw == -999) {
            event.setCancelled(true);
            return;
        }
        Inventory clicked = event.getClickedInventory();
        boolean top = clicked != null && clicked.getHolder() == this;
        if (!top) {
            scheduleRefresh();
            return;
        }
        if (raw < CONTENT_SLOTS) {
            scheduleRefresh();
            return;
        }
        event.setCancelled(true);
        if (raw >= TIER_START && raw < TIER_START + Tier.values().length) {
            Tier tier = Tier.values()[raw - TIER_START];
            if (!plugin.getPoolItems().canUseTier(channel, tier)) {
                viewer.sendMessage(Text.c("&c[奖池投稿] 大乐透池只能选择 SSR / S / A / B 档。"));
                return;
            }
            selectedTier = tier;
            renderControls();
        } else if (raw == 38) {
            confirm(event);
        } else if (raw == 40) {
            cancelAndRefund(true);
        } else if (raw == 42) {
            cancelAndRefund(true);
            new PoolHubMenu(plugin, viewer).open();
        } else if (raw == 49) {
            viewer.closeInventory();
        }
    }

    @Override
    public void handleDrag(InventoryDragEvent event) {
        for (Integer raw : event.getRawSlots()) {
            if (raw != null && raw >= CONTENT_SLOTS && raw < SIZE) {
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
        List<ItemStack> content = content();
        ItemStack cursor = event.getCursor();
        boolean hasCursor = cursor != null && cursor.getType() != Material.AIR;
        if (hasCursor) {
            content.add(cursor);
        }
        if (content.isEmpty()) {
            viewer.sendMessage(Text.c("&c[奖池投稿] 还没有放入物品，先把物品放进上面的格子吧。"));
            return;
        }
        if (selectedTier == null) {
            viewer.sendMessage(Text.c("&c[奖池投稿] 请先点击对应档位的虚拟物品选择档位，例如「SSR 档 · 权重 2%」。"));
            return;
        }
        List<PoolItem> created;
        try {
            created = plugin.getPoolItems().submit(viewer, channel, selectedTier, content);
        } catch (IllegalArgumentException ex) {
            viewer.sendMessage(Text.c("&c[奖池投稿] " + ex.getMessage()));
            renderControls();
            return;
        } catch (Throwable t) {
            plugin.getLogger().warning("奖池投稿失败: " + t);
            viewer.sendMessage(Text.c("&c[奖池投稿] 提交失败，请稍后重试或联系管理员。"));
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
                names.append("、");
            }
            names.append(created.get(i).describe());
        }
        if (created.size() > shown) {
            names.append(" 等 ").append(created.size()).append(" 格");
        }
        String quotaText = plugin.getPoolItems().isAdmin(viewer) ? "管理员不受上限限制"
                : "本渠道已用 " + plugin.getPoolItems().byChannelForDonor(viewer, channel).size()
                        + "/" + plugin.getSettings().poolMaxItems + " 格";
        viewer.sendMessage(Text.c("&a[奖池投稿] 已放入&e" + PoolItemService.channelLabel(channel) + "&a：&e"
                + created.size() + "&a 格 " + selectedTier.getDisplay() + "&a 档物品，预计命中率约 &e"
                + PoolItemService.formatPercent(plugin.getPoolItems().probability(created.get(0)))
                + "&a；物品：&f" + names + "&a；" + quotaText + "。"));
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
            viewer.sendMessage(Text.c("&e[奖池投稿] 背包满了，有 &f" + dropped + "&e 个物品掉在你旁边。"));
        }
    }

    private void cancelAndRefund(boolean message) {
        if (settled) {
            return;
        }
        settled = true;
        giveBack(takeContent());
        if (message) {
            viewer.sendMessage(Text.c("&e[奖池投稿] 已取消投稿，物品已退回。"));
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
        viewer.sendMessage(Text.c("&e[奖池投稿] 已关闭投稿界面，物品已退回。"));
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
