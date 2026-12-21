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
import dev.dsmnh.horizon.gacha.util.ItemCodec;
import dev.dsmnh.horizon.gacha.util.ItemText;
import dev.dsmnh.horizon.gacha.util.Text;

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

    public static String channelLabel(String channel) {
        return isLotteryChannel(channel) ? "大乐透池" : "抽卡池";
    }

    public boolean canUseTier(String channel, Tier tier) {
        if (tier == null) {
            return false;
        }
        return !isLotteryChannel(channel) || tier.ordinal() <= Tier.B.ordinal();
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
            return "本次放入 " + newSlots + " 格后，" + label + " 将达到 " + totalSlots
                    + " 格，超过每人上限 " + maxSlots + " 格（当前已用 " + existingSlots
                    + " 格，还可放 " + remaining + " 格）。";
        }
        Set<String> types = new HashSet<String>();
        if (existingTypes != null) {
            types.addAll(existingTypes);
        }
        types.addAll(typeKeys(clean));
        if (types.size() > maxTypes) {
            return "本次放入后，" + label + " 将有 " + types.size() + " 种物品，超过每人上限 "
                    + maxTypes + " 种（当前已用 " + (existingTypes == null ? 0 : existingTypes.size())
                    + " 种）。";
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
        return checkQuota(player, slots, types, content, "红包");
    }

    /** 把编辑页中的每个非空格子生成一个独立奖池物品，共用一个档位。 */
    public List<PoolItem> submit(Player donor, String channel, Tier tier, List<ItemStack> content) {
        if (!PoolItem.CHANNEL_GACHA.equals(channel) && !PoolItem.CHANNEL_LOTTERY.equals(channel)) {
            throw new IllegalArgumentException("未知的奖池渠道");
        }
        if (!canUseTier(channel, tier)) {
            throw new IllegalArgumentException("大乐透池只能选择 SSR / S / A / B 档");
        }
        List<ItemStack> clean = cleanContent(content);
        if (clean.isEmpty()) {
            throw new IllegalArgumentException("还没有放入物品");
        }
        if (groupActive()) {
            List<PoolItem> created = plugin.getGroup().submitPoolItem(donor, channel, tier, clean);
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
        Bukkit.broadcastMessage(Text.c("&6[奖池投稿] &f" + donor.getName() + " &7向&e"
                + channelLabel(channel) + "&7投放了 &e" + created.size() + "&7 格 " + tier.getDisplay()
                + "&7 档物品：&f" + names + "&7。输入 &e/ck&7 查看奖池"));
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
        PoolItem item = find(id);
        if (item == null) {
            return "找不到这条投稿，可能已被抽中或撤回";
        }
        if (!player.getUniqueId().toString().equals(item.donorId)) {
            return "这不是你的投稿";
        }
        all().remove(item);
        plugin.getStore().save();
        giveItem(player, item.item);
        player.sendMessage(Text.c("&a[奖池投稿] 已撤回 " + item.tier.getDisplay() + " &f"
                + item.describe() + "&a，物品已退回。"));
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
            donor.sendMessage(Text.c("&e[奖池投稿] 你投稿的 " + item.tier.getDisplay() + " &f"
                    + item.describe() + "&e 已被管理员下架，物品已退回。"));
        } else {
            GameData.PendingItem pending = new GameData.PendingItem();
            pending.playerId = item.donorId;
            pending.playerName = item.donorName;
            pending.note = "管理员下架退回";
            pending.item = item.item.clone();
            plugin.getData().pendingItems.add(pending);
            plugin.getLogger().info("管理员下架投稿 #" + item.id + "，投稿者 " + item.donorName
                    + " 离线，已记录待退物品");
        }
        plugin.getStore().save();
        return item;
    }

    public void deliverPending(Player player) {
        if (player == null || !player.isOnline()) {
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
            player.sendMessage(Text.c("&e[奖池投稿] 已退回你之前投稿的物品：" + ItemText.describe(pending.item)));
        }
    }

    /** 抽中时先从数据移除并保存，再发放物品，避免重复发放。 */
    public void removeForDraw(PoolItem item) {
        all().remove(item);
        plugin.getStore().save();
    }

    public void giveItem(Player player, ItemStack stack) {
        if (player == null || stack == null) {
            return;
        }
        int dropped = 0;
        HashMap<Integer, ItemStack> left = player.getInventory().addItem(stack.clone());
        if (left != null && !left.isEmpty()) {
            for (ItemStack rest : left.values()) {
                player.getWorld().dropItemNaturally(player.getLocation(), rest);
                dropped += rest.getAmount();
            }
        }
        player.updateInventory();
        if (dropped > 0) {
            player.sendMessage(Text.c("&e[奖池投稿] 背包满了，有 &f" + dropped + "&e 个物品掉在你旁边。"));
        }
    }

    public void broadcastWon(Player winner, PoolItem card) {
        Bukkit.broadcastMessage(Text.c("&b[鲸鱼娘]&r &7杂鱼 &f" + winner.getName()
                + " &7抽中 &e" + card.donorName + " &7投稿的 " + card.tier.getDisplay()
                + " &f" + card.describe() + "&7！"));
        Player donor = Bukkit.getPlayerExact(card.donorName);
        if (donor != null && donor.isOnline() && !donor.getName().equals(winner.getName())) {
            donor.sendMessage(Text.c("&6[奖池投稿] &7你投稿的 " + card.tier.getDisplay() + " &f"
                    + card.describe() + "&7 被 &f" + winner.getName() + " &7抽中了！"));
        }
    }

    public double probability(PoolItem item) {
        if (item == null) {
            return 0.0D;
        }
        if (isLotteryChannel(item.channel)) {
            int builtin = BuffPool.highTierPool().size();
            int cards = countChannel(PoolItem.CHANNEL_LOTTERY);
            return 1.0D / Math.max(1, builtin + cards);
        }
        int builtin = BuffPool.forTier(item.tier).size();
        int cards = countChannelTier(PoolItem.CHANNEL_GACHA, item.tier);
        return (item.tier.getWeight() / 100.0D) / Math.max(1, builtin + cards);
    }

    public static String formatPercent(double fraction) {
        String s = String.format(Locale.ROOT, "%.3f", fraction * 100.0D);
        while (s.contains(".") && (s.endsWith("0") || s.endsWith("."))) {
            s = s.substring(0, s.length() - 1);
        }
        return s + "%";
    }
}
