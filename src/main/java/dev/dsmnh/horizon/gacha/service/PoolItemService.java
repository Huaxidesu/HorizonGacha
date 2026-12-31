package dev.dsmnh.horizon.gacha.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.GameData;
import dev.dsmnh.horizon.gacha.data.PoolItem;
import dev.dsmnh.horizon.gacha.data.RedEnvelope;
import dev.dsmnh.horizon.gacha.model.BuffPool;
import dev.dsmnh.horizon.gacha.model.Tier;
import dev.dsmnh.horizon.gacha.util.ChatButtons;
import dev.dsmnh.horizon.gacha.util.ItemCodec;
import dev.dsmnh.horizon.gacha.util.ItemText;
import dev.dsmnh.horizon.gacha.util.Messages;

/** 奖池投稿：玩家把物品放进抽卡池 / 大乐透池，按档位参与抽取。 */
public final class PoolItemService {

    private final HorizonGachaPlugin plugin;

    public PoolItemService(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isAdmin(Player player) {
        return player != null && (player.hasPermission("horizongacha.admin") || player.isOp());
    }

    public static boolean isLotteryChannel(String channel) {
        return PoolItem.CHANNEL_LOTTERY.equals(channel);
    }

    public String channelLabel(String channel) {
        return plugin.getMessages().get(isLotteryChannel(channel) ? "pool.channel.lottery" : "pool.channel.gacha");
    }

    /** 抽卡池与大乐透池都接受全部七个档位。 */
    public boolean canUseTier(String channel, Tier tier) {
        return tier != null;
    }

    private boolean groupActive() {
        return plugin.getGroup() != null && plugin.getGroup().isActive();
    }

    public List<PoolItem> all() {
        if (groupActive()) {
            return plugin.getGroup().listAll();
        }
        return plugin.getData().poolItems;
    }

    public List<PoolItem> byChannel(String channel) {
        if (groupActive()) {
            return plugin.getGroup().listChannel(channel);
        }
        List<PoolItem> out = new ArrayList<PoolItem>();
        for (PoolItem item : all()) {
            if (channel == null ? item.channel == null : channel.equals(item.channel)) {
                out.add(item);
            }
        }
        Collections.sort(out, new Comparator<PoolItem>() {
            @Override
            public int compare(PoolItem a, PoolItem b) {
                return Long.compare(b.id, a.id);
            }
        });
        return out;
    }

    public List<PoolItem> byDonor(Player player) {
        if (groupActive()) {
            return plugin.getGroup().listByDonor(player.getUniqueId());
        }
        List<PoolItem> out = new ArrayList<PoolItem>();
        String id = player.getUniqueId().toString();
        for (PoolItem item : all()) {
            if (id.equals(item.donorId)) {
                out.add(item);
            }
        }
        Collections.sort(out, new Comparator<PoolItem>() {
            @Override
            public int compare(PoolItem a, PoolItem b) {
                return Long.compare(b.id, a.id);
            }
        });
        return out;
    }

    public int countChannel(String channel) {
        if (groupActive()) {
            return plugin.getGroup().countChannel(channel);
        }
        int n = 0;
        for (PoolItem item : all()) {
            if (channel.equals(item.channel)) {
                n++;
            }
        }
        return n;
    }

    public int countChannelTier(String channel, Tier tier) {
        if (groupActive()) {
            return plugin.getGroup().countChannelTier(channel, tier);
        }
        int n = 0;
        for (PoolItem item : all()) {
            if (channel.equals(item.channel) && item.tier == tier) {
                n++;
            }
        }
        return n;
    }

    public List<PoolItem> cardsForTier(String channel, Tier tier) {
        if (groupActive()) {
            return plugin.getGroup().cardsForTier(channel, tier);
        }
        List<PoolItem> out = new ArrayList<PoolItem>();
        for (PoolItem item : all()) {
            if (channel.equals(item.channel) && item.tier == tier) {
                out.add(item);
            }
        }
        return out;
    }

    public List<PoolItem> byChannelForDonor(Player player, String channel) {
        if (groupActive()) {
            return plugin.getGroup().listChannelForDonor(player.getUniqueId(), channel);
        }
        List<PoolItem> out = new ArrayList<PoolItem>();
        String id = player.getUniqueId().toString();
        for (PoolItem item : all()) {
            if (channel.equals(item.channel) && id.equals(item.donorId)) {
                out.add(item);
            }
        }
        return out;
    }

    /** 物品种类键：物品 ID + 数据值 + 完整 NBT（忽略堆叠数量）。 */
    public String typeKey(ItemStack stack) {
        if (stack == null || stack.getType() == Material.AIR) {
            return "";
        }
        try {
            ItemStack one = stack.clone();
            one.setAmount(1);
            String encoded = ItemCodec.encode(one);
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(encoded.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(String.format("%02x", b & 0xFF));
            }
            return hex.toString();
        } catch (Throwable t) {
            return stack.getTypeId() + ":" + stack.getDurability();
        }
    }

    public Set<String> typeKeys(List<ItemStack> stacks) {
        Set<String> keys = new HashSet<String>();
        if (stacks != null) {
            for (ItemStack stack : stacks) {
                String k = typeKey(stack);
                if (!k.isEmpty()) {
                    keys.add(k);
                }
            }
        }
        return keys;
    }

    public List<ItemStack> cleanContent(List<ItemStack> content) {
        List<ItemStack> out = new ArrayList<ItemStack>();
        if (content != null) {
            for (ItemStack stack : content) {
                if (stack != null && stack.getType() != Material.AIR && stack.getAmount() > 0) {
                    out.add(stack);
                }
            }
        }
        return out;
    }

    /** 通用额度校验：现有占用 + 本次放入，不得超过每玩家每渠道上限。管理员不受限。 */
    public String checkQuota(Player player, int existingSlots, Set<String> existingTypes,
            List<ItemStack> content, String label) {
        if (isAdmin(player)) {
            return null;
        }
        int maxSlots = plugin.getSettings().poolMaxItems;
        int maxTypes = plugin.getSettings().poolMaxTypes;
        List<ItemStack> clean = cleanContent(content);
        int newSlots = clean.size();
        int totalSlots = existingSlots + newSlots;
        if (totalSlots > maxSlots) {
            int remaining = Math.max(0, maxSlots - existingSlots);
            return plugin.getMessages().get("pool.quota.slots_exceeded", "label", label, "newSlots", newSlots,
                    "totalSlots", totalSlots, "maxSlots", maxSlots, "existingSlots", existingSlots, "remaining", remaining);
        }
        Set<String> types = new HashSet<String>();
        if (existingTypes != null) {
            types.addAll(existingTypes);
        }
        types.addAll(typeKeys(clean));
        if (types.size() > maxTypes) {
            return plugin.getMessages().get("pool.quota.types_exceeded", "label", label, "types", types.size(),
                    "maxTypes", maxTypes, "existingTypes", existingTypes == null ? 0 : existingTypes.size());
        }
        return null;
    }

    public String checkQuotaForChannel(Player player, String channel, List<ItemStack> content) {
        if (groupActive()) {
            return plugin.getGroup().checkQuotaForChannel(player, channel, content);
        }
        List<PoolItem> existing = byChannelForDonor(player, channel);
        Set<String> types = new HashSet<String>();
        for (PoolItem item : existing) {
            types.add(typeKey(item.item));
        }
        return checkQuota(player, existing.size(), types, content, channelLabel(channel));
    }

    public String checkQuotaForEnvelopes(Player player, List<ItemStack> content) {
        int slots = 0;
        Set<String> types = new HashSet<String>();
        String id = player.getUniqueId().toString();
        for (RedEnvelope env : plugin.getData().envelopes) {
            if (env.closed || !id.equals(env.creatorId)) {
                continue;
            }
            slots += env.sourceSlots;
            if (env.sourceTypeKeys != null) {
                types.addAll(env.sourceTypeKeys);
            }
        }
        return checkQuota(player, slots, types, content, plugin.getMessages().get("pool.channel.red"));
    }

    /** 把编辑页中的每个非空格子生成一个独立奖池物品，共用一个档位；guaranteed 仅对大乐透池有效。 */
    public List<PoolItem> submit(Player donor, String channel, Tier tier, List<ItemStack> content, boolean guaranteed) {
        Messages msg = plugin.getMessages();
        guaranteed = guaranteed && isLotteryChannel(channel);
        if (!PoolItem.CHANNEL_GACHA.equals(channel) && !PoolItem.CHANNEL_LOTTERY.equals(channel)) {
            throw new IllegalArgumentException(msg.get("pool.error.unknown_channel"));
        }
        if (!canUseTier(channel, tier)) {
            throw new IllegalArgumentException(msg.get("pool.error.no_tier"));
        }
        List<ItemStack> clean = cleanContent(content);
        if (clean.isEmpty()) {
            throw new IllegalArgumentException(msg.get("pool.error.empty"));
        }
        if (groupActive()) {
            List<PoolItem> created = plugin.getGroup().submitPoolItem(donor, channel, tier, clean, guaranteed);
            plugin.getLogger().info("玩家 " + donor.getName() + " 向群组" + channelLabel(channel) + "投稿 "
                    + created.size() + " 格 " + tier.getLabel() + " 档物品");
            return created;
        }
        String quotaError = checkQuotaForChannel(donor, channel, clean);
        if (quotaError != null) {
            throw new IllegalArgumentException(quotaError);
        }
        GameData d = plugin.getData();
        long now = System.currentTimeMillis();
        List<PoolItem> created = new ArrayList<PoolItem>();
        for (ItemStack stack : clean) {
            PoolItem item = new PoolItem();
            item.id = d.nextPoolItemId++;
            item.channel = channel;
            item.donorId = donor.getUniqueId().toString();
            item.donorName = donor.getName();
            item.tier = tier;
            item.createdAt = now;
            item.guaranteed = guaranteed;
            item.item = stack.clone();
            d.poolItems.add(item);
            created.add(item);
        }
        plugin.getStore().save();
        broadcastCreated(donor, channel, tier, created);
        plugin.getLogger().info("玩家 " + donor.getName() + " 向" + channelLabel(channel) + "投稿 "
                + created.size() + " 格 " + tier.getLabel() + " 档物品");
        return created;
    }

    private void broadcastCreated(Player donor, String channel, Tier tier, List<PoolItem> created) {
        Messages msg = plugin.getMessages();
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
        boolean lottery = isLotteryChannel(channel);
        boolean guaranteed = lottery && !created.isEmpty() && created.get(0).guaranteed;
        String broadcastKey = lottery ? (guaranteed ? "pool.broadcast.lottery_current" : "pool.broadcast.lottery") : "pool.broadcast.gacha";
        String text = msg.get(broadcastKey,
                "player", donor.getName(), "channel", channelLabel(channel), "slots", created.size(),
                "tier", tier.getDisplay(), "items", names.toString());
        ChatButtons.broadcastWithButton(text, msg.get(lottery ? "button.join" : "button.draw"),
                lottery ? "/参加" : "/抽卡");
    }

    public PoolItem find(long id) {
        for (PoolItem item : all()) {
            if (item.id == id) {
                return item;
            }
        }
        return null;
    }

    /** 投稿者撤回：返回 null 表示成功，否则为错误提示。 */
    public String withdraw(Player player, long id) {
        if (groupActive()) {
            return plugin.getGroup().withdrawPoolItem(player, id);
        }
        Messages msg = plugin.getMessages();
        PoolItem item = find(id);
        if (item == null) {
            return msg.get("pool.error.not_found");
        }
        if (!player.getUniqueId().toString().equals(item.donorId)) {
            return msg.get("pool.error.not_yours");
        }
        all().remove(item);
        plugin.getStore().save();
        giveItem(player, item.item);
        player.sendMessage(msg.get("pool.withdraw.success", "tier", item.tier.getDisplay(), "item", item.describe()));
        return null;
    }

    /** 管理员下架：退回给投稿者；离线时进入待退队列，上线或打开 /ck 时退回。 */
    public PoolItem adminRemove(long id) {
        if (groupActive()) {
            return plugin.getGroup().adminRemovePoolItem(id);
        }
        PoolItem item = find(id);
        if (item == null) {
            return null;
        }
        all().remove(item);
        Player donor = Bukkit.getPlayerExact(item.donorName);
        if (donor != null && donor.isOnline()) {
            giveItem(donor, item.item);
            donor.sendMessage(plugin.getMessages().get("pool.admin_removed", "tier", item.tier.getDisplay(), "item", item.describe()));
        } else {
            GameData.PendingItem pending = new GameData.PendingItem();
            pending.playerId = item.donorId;
            pending.playerName = item.donorName;
            pending.note = plugin.getMessages().get("pool.pending_note");
            pending.item = item.item.clone();
            plugin.getData().pendingItems.add(pending);
            plugin.getLogger().info("管理员下架投稿 #" + item.id + "，投稿者 " + item.donorName
                    + " 离线，已记录待退物品");
        }
        plugin.getStore().save();
        return item;
    }

    public void deliverPending(Player player) {
        if (player == null || !player.isOnline() || !plugin.isPendingDeliveryReady(player)) {
            return;
        }
        if (groupActive()) {
            plugin.getGroup().deliverPendingAwards(player);
            return;
        }
        String id = player.getUniqueId().toString();
        List<GameData.PendingItem> matches = new ArrayList<GameData.PendingItem>();
        for (GameData.PendingItem pending : plugin.getData().pendingItems) {
            if (id.equals(pending.playerId)) {
                matches.add(pending);
            }
        }
        if (matches.isEmpty()) {
            return;
        }
        plugin.getData().pendingItems.removeAll(matches);
        plugin.getStore().save();
        for (GameData.PendingItem pending : matches) {
            giveItem(player, pending.item);
            player.sendMessage(plugin.getMessages().get("pool.refund.delivered", "item", ItemText.describe(pending.item)));
        }
    }

    /** 抽中时先从数据移除并保存，再发放物品，避免重复发放。 */
    public void removeForDraw(PoolItem item) {
        all().remove(item);
        plugin.getStore().save();
    }

    /** 详细投放结果：分配量恒等于入包 + 落地 + 失败。 */
    public static final class DeliveryResult {
        public final int allocatedUnits;
        public final int inventoryUnits;
        public final int droppedUnits;
        public final int failedUnits;
        public final String errorCode;
        public final String errorMessage;

        DeliveryResult(int allocatedUnits, int inventoryUnits, int droppedUnits, int failedUnits,
                String errorCode, String errorMessage) {
            this.allocatedUnits = allocatedUnits;
            this.inventoryUnits = inventoryUnits;
            this.droppedUnits = droppedUnits;
            this.failedUnits = failedUnits;
            this.errorCode = errorCode;
            this.errorMessage = errorMessage;
        }

        public int deliveredUnits() {
            return inventoryUnits + droppedUnits;
        }

        public boolean fullyDelivered() {
            return allocatedUnits > 0 && failedUnits == 0 && inventoryUnits + droppedUnits == allocatedUnits;
        }
    }

    /** 兼容旧调用：投放一个物品堆，返回详细计数。 */
    public DeliveryResult giveItem(Player player, ItemStack stack) {
        return giveItemsDetailed(player, stack == null ? null : Collections.singletonList(stack));
    }

    /**
     * 统一详细投放：物品克隆后投放到背包，背包放不下的按既有行为掉落在玩家脚下；
     * 实际入包计 inventoryUnits，实际落地计 droppedUnits，玩家离线或异常未送出的计 failedUnits。
     */
    public DeliveryResult giveItemsDetailed(Player player, List<ItemStack> stacks) {
        int allocated = 0;
        if (stacks != null) {
            for (ItemStack stack : stacks) {
                if (stack != null && stack.getType() != Material.AIR && stack.getAmount() > 0) {
                    allocated += stack.getAmount();
                }
            }
        }
        if (allocated == 0) {
            return new DeliveryResult(0, 0, 0, 0, null, null);
        }
        if (player == null || !player.isOnline()) {
            return new DeliveryResult(allocated, 0, 0, allocated, "TARGET_OFFLINE", "玩家在投放前已离线或不存在");
        }
        int inventory = 0;
        int dropped = 0;
        int failed = 0;
        String lastError = null;
        for (ItemStack stack : stacks) {
            if (stack == null || stack.getType() == Material.AIR || stack.getAmount() <= 0) {
                continue;
            }
            int amount = stack.getAmount();
            HashMap<Integer, ItemStack> left;
            try {
                left = player.getInventory().addItem(stack.clone());
            } catch (Throwable t) {
                failed += amount;
                lastError = "放入背包异常: " + t;
                plugin.getLogger().warning("附属奖励放入背包异常: " + t);
                continue;
            }
            int leftover = 0;
            if (left != null) {
                for (ItemStack rest : left.values()) {
                    if (rest != null) {
                        leftover += rest.getAmount();
                    }
                }
            }
            inventory += amount - leftover;
            if (left != null && !left.isEmpty()) {
                for (ItemStack rest : left.values()) {
                    if (rest == null || rest.getAmount() <= 0) {
                        continue;
                    }
                    try {
                        player.getWorld().dropItemNaturally(player.getLocation(), rest);
                        dropped += rest.getAmount();
                    } catch (Throwable t) {
                        failed += rest.getAmount();
                        lastError = "落地投放异常: " + t;
                        plugin.getLogger().warning("附属奖励落地投放异常: " + t);
                    }
                }
            }
        }
        try {
            player.updateInventory();
        } catch (Throwable t) {
            plugin.getLogger().warning("刷新玩家背包显示失败（物品已在背包中，不影响下次登录）: " + t);
        }
        if (dropped > 0) {
            try {
                player.sendMessage(plugin.getMessages().get("pool.backpack_full", "count", dropped));
            } catch (Throwable ignored) {
            }
        }
        String code = null;
        String message = null;
        if (failed > 0) {
            boolean anySent = inventory + dropped > 0;
            code = anySent ? "DELIVERY_PARTIAL" : "DELIVERY_FAILED";
            message = anySent ? "部分物品未送达，失败 " + failed + " 单位" : "物品未能送达，失败 " + failed + " 单位";
            if (lastError != null) {
                message += "（" + lastError + "）";
            }
        }
        return new DeliveryResult(allocated, inventory, dropped, failed, code, message);
    }

    public void broadcastWon(Player winner, PoolItem card) {
        Messages msg = plugin.getMessages();
        msg.broadcast("pool.broadcast.won", "winner", winner.getName(), "donor", card.donorName,
                "tier", card.tier.getDisplay(), "item", card.describe());
        Player donor = Bukkit.getPlayerExact(card.donorName);
        if (donor != null && donor.isOnline() && !donor.getName().equals(winner.getName())) {
            donor.sendMessage(msg.get("pool.broadcast.won_donor", "winner", winner.getName(),
                    "tier", card.tier.getDisplay(), "item", card.describe()));
        }
    }

    public double probability(PoolItem item) {
        if (item == null) {
            return 0.0D;
        }
        if (isLotteryChannel(item.channel)) {
            if (item.guaranteed) {
                return 1.0D;
            }
            int builtin = BuffPool.forTier(item.tier).size();
            int cards = countNormalLotteryTier(item.tier);
            return (item.tier.getWeight() / 100.0D) / Math.max(1, builtin + cards);
        }
        int builtin = BuffPool.forTier(item.tier).size();
        int cards = countChannelTier(PoolItem.CHANNEL_GACHA, item.tier);
        return (item.tier.getWeight() / 100.0D) / Math.max(1, builtin + cards);
    }

    /** 列表与投稿成功提示使用的展示文本；必发投稿显示 100%（本期必定发放）。 */
    /** 大乐透直接进奖池的普通投稿按档位统计格数，必发投稿不参与档位概率。 */
    public int countNormalLotteryTier(Tier tier) {
        int count = 0;
        for (PoolItem other : byChannel(PoolItem.CHANNEL_LOTTERY)) {
            if (!other.guaranteed && other.tier == tier) {
                count++;
            }
        }
        return count;
    }

    public String chanceText(PoolItem item) {
        if (item != null && isLotteryChannel(item.channel) && item.guaranteed) {
            return plugin.getMessages().get("pool.chance.guaranteed");
        }
        return formatPercent(probability(item));
    }

    public static String formatPercent(double fraction) {
        String s = String.format(Locale.ROOT, "%.3f", fraction * 100.0D);
        while (s.contains(".") && (s.endsWith("0") || s.endsWith("."))) {
            s = s.substring(0, s.length() - 1);
        }
        return s + "%";
    }
}
