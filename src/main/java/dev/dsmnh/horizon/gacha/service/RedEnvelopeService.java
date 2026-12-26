package dev.dsmnh.horizon.gacha.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.GameData;
import dev.dsmnh.horizon.gacha.data.RedEnvelope;
import dev.dsmnh.horizon.gacha.util.ChatButtons;
import dev.dsmnh.horizon.gacha.util.ItemText;
import dev.dsmnh.horizon.gacha.util.Messages;

/** 物品红包（塞红包 / 抢红包 / 我的红包 / 过期退回）的核心逻辑。 */
public final class RedEnvelopeService {

    private final HorizonGachaPlugin plugin;
    private final Random random = new Random();

    public RedEnvelopeService(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ 创建

    public RedEnvelope createEnvelope(Player creator, List<ItemStack> content, int shares, boolean lucky) {
        List<ItemStack> clean = new ArrayList<ItemStack>();
        for (ItemStack stack : content) {
            if (stack != null && stack.getType() != Material.AIR && stack.getAmount() > 0) {
                clean.add(stack);
            }
        }
        Messages msg = plugin.getMessages();
        int total = ItemText.countItems(clean);
        if (total == 0) {
            throw new IllegalArgumentException(msg.get("red.error.empty"));
        }
        if (total > plugin.getSettings().redMaxItems) {
            throw new IllegalArgumentException(msg.get("red.error.too_many", "max", plugin.getSettings().redMaxItems));
        }
        if (shares < 1 || shares > plugin.getSettings().redMaxShares) {
            throw new IllegalArgumentException(msg.get("red.error.shares_range", "max", plugin.getSettings().redMaxShares));
        }
        if (shares > total) {
            throw new IllegalArgumentException(msg.get("red.error.shares_over", "shares", shares, "total", total));
        }
        String quotaError = plugin.getPoolItems().checkQuotaForEnvelopes(creator, clean);
        if (quotaError != null) {
            throw new IllegalArgumentException(quotaError);
        }

        List<List<ItemStack>> parts = ItemPartition.split(clean, shares, lucky, random);
        long now = System.currentTimeMillis();
        RedEnvelope env = new RedEnvelope();
        env.id = plugin.getData().nextEnvelopeId++;
        env.creatorId = creator.getUniqueId().toString();
        env.creatorName = creator.getName();
        env.createdAt = now;
        env.expiresAt = now + plugin.getSettings().redExpireMillis();
        env.lucky = lucky;
        env.totalUnits = total;
        env.sourceSlots = clean.size();
        env.sourceTypeKeys = new ArrayList<String>(plugin.getPoolItems().typeKeys(clean));
        for (List<ItemStack> part : parts) {
            RedEnvelope.Share share = new RedEnvelope.Share();
            share.items = part;
            env.shares.add(share);
        }
        plugin.getData().envelopes.add(env);
        trimHistory();
        plugin.getStore().save();

        if (plugin.getSettings().redBroadcastCreate) {
            String text = msg.get("red.broadcast.create", "player", creator.getName(), "mode", modeName(env),
                    "shares", shares, "total", total);
            ChatButtons.broadcastWithButton(text, msg.get("button.grab"), "/抢红包");
        }
        plugin.getLogger().info("玩家 " + creator.getName() + " 塞了红包 #" + env.id + "："
                + shares + " 份 / " + total + " 件 / " + (lucky ? "拼手气" : "平分"));
        return env;
    }

    private void trimHistory() {
        GameData d = plugin.getData();
        int max = plugin.getSettings().redMaxHistory;
        while (d.envelopes.size() > max) {
            RedEnvelope oldest = null;
            for (RedEnvelope env : d.envelopes) {
                if (env.closed && env.refunded && (oldest == null || env.id < oldest.id)) {
                    oldest = env;
                }
            }
            if (oldest == null) {
                break;
            }
            d.envelopes.remove(oldest);
        }
    }

    public String modeName(RedEnvelope env) {
        return plugin.getMessages().get(env.lucky ? "red.packet.lucky" : "red.packet.equal");
    }

    // ------------------------------------------------------------------ 抢红包

    public static final class ClaimResult {
        public final boolean success;
        public final String message;
        public final String summary;
        public final int units;
        public final boolean completed;

        public ClaimResult(boolean success, String message, String summary, int units, boolean completed) {
            this.success = success;
            this.message = message;
            this.summary = summary;
            this.units = units;
            this.completed = completed;
        }
    }

    private ClaimResult fail(Player player, String message) {
        player.sendMessage(message);
        return new ClaimResult(false, message, null, 0, false);
    }

    public ClaimResult claim(Player player, RedEnvelope env) {
        long now = System.currentTimeMillis();
        if (!env.closed && now >= env.expiresAt) {
            closeForRefund(env, RedEnvelope.CLOSE_EXPIRED, now);
        }
        Messages msg = plugin.getMessages();
        if (env.closed) {
            if (RedEnvelope.CLOSE_COMPLETED.equals(env.closeReason)) {
                return fail(player, msg.get("red.claim.fail.completed"));
            }
            if (RedEnvelope.CLOSE_CANCELED.equals(env.closeReason)) {
                return fail(player, msg.get("red.claim.fail.canceled"));
            }
            return fail(player, msg.get("red.claim.fail.expired"));
        }
        String id = player.getUniqueId().toString();
        if (env.isCreator(id) && !plugin.getSettings().redAllowCreatorClaim) {
            return fail(player, msg.get("red.claim.fail.own"));
        }
        if (env.hasClaimed(id)) {
            return fail(player, msg.get("red.claim.fail.already"));
        }
        RedEnvelope.Share share = env.firstUnclaimed();
        if (share == null) {
            return fail(player, msg.get("red.claim.fail.completed"));
        }

        int units = ItemText.countItems(share.items);
        String summary = ItemText.summary(share.items);
        List<ItemStack> prize = share.items;
        share.items = null;
        share.claimedBy = id;
        share.claimedName = player.getName();
        share.claimedAt = now;
        share.summary = summary;
        boolean completed = false;
        if (env.remainingCount() == 0) {
            env.closed = true;
            env.closeReason = RedEnvelope.CLOSE_COMPLETED;
            completed = true;
        }
        // 先落盘“已被抢”再发物品：即使随后崩服也不会重复发放；发物品失败则掉落在脚下。
        plugin.getStore().save();

        giveItems(player, prize);
        player.sendMessage(msg.get("red.claim.success", "summary", summary, "units", units));
        plugin.getLogger().info("玩家 " + player.getName() + " 抢了 " + env.creatorName + " 的红包 #" + env.id
                + "：" + summary);

        if (plugin.getSettings().redBroadcastClaim) {
            msg.broadcast("red.claim.broadcast", "player", player.getName(), "creator", env.creatorName,
                    "mode", modeName(env), "units", units);
        }
        if (completed) {
            Player creator = Bukkit.getPlayer(UUID.fromString(env.creatorId));
            if (creator != null && !creator.getUniqueId().equals(player.getUniqueId())) {
                creator.sendMessage(msg.get("red.claim.completed_creator", "mode", modeName(env)));
            }
        }
        return new ClaimResult(true, "抢到 " + summary, summary, units, completed);
    }

    private void giveItems(Player player, List<ItemStack> items) {
        int dropped = 0;
        if (items != null) {
            for (ItemStack stack : items) {
                if (stack == null) {
                    continue;
                }
                HashMap<Integer, ItemStack> left = player.getInventory().addItem(stack);
                if (left != null && !left.isEmpty()) {
                    for (ItemStack rest : left.values()) {
                        player.getWorld().dropItemNaturally(player.getLocation(), rest);
                        dropped += rest.getAmount();
                    }
                }
            }
        }
        player.updateInventory();
        if (dropped > 0) {
            player.sendMessage(plugin.getMessages().get("red.claim.backpack_full", "count", dropped));
        }
    }

    /** 聊天关键词「抢红包」与指令 /抢红包：自动抢当前最新一个可抢红包的一份。 */
    public boolean claimAny(Player player) {
        Messages msg = plugin.getMessages();
        String id = player.getUniqueId().toString();
        boolean sawOwn = false;
        boolean sawClaimed = false;
        for (RedEnvelope env : activeEnvelopes(System.currentTimeMillis())) {
            if (env.closed) {
                continue;
            }
            if (env.isCreator(id) && !plugin.getSettings().redAllowCreatorClaim) {
                sawOwn = true;
                continue;
            }
            if (env.hasClaimed(id)) {
                sawClaimed = true;
                continue;
            }
            if (env.firstUnclaimed() == null) {
                continue;
            }
            ClaimResult result = claim(player, env);
            if (result.success) {
                return true;
            }
        }
        String key = sawOwn ? "red.claim.none.own" : (sawClaimed ? "red.claim.none.claimed" : "red.claim.none.any");
        player.sendMessage(msg.get(key));
        return false;
    }

    // ------------------------------------------------------------------ 过期 / 撤回 / 退回

    /** 把尚未被领走的份标记为关闭；若塞红包的人在线则立刻退回。 */
    public void closeForRefund(RedEnvelope env, String reason, long now) {
        if (env.closed) {
            return;
        }
        env.closed = true;
        env.closeReason = reason;
        plugin.getStore().save();
        tryDeliverRefund(env, now);
    }

    /**
     * 尝试把未领的份额退给塞红包的人。塞红包的人不在线时返回 false，数据保留等上线再退。
     */
    private boolean tryDeliverRefund(RedEnvelope env, long now) {
        if (!env.needsRefund()) {
            return false;
        }
        Player creator;
        try {
            creator = Bukkit.getPlayer(UUID.fromString(env.creatorId));
        } catch (Exception ex) {
            return false;
        }
        if (creator == null || !plugin.isPendingDeliveryReady(creator)) {
            return false;
        }
        List<ItemStack> back = new ArrayList<ItemStack>();
        int shares = 0;
        for (RedEnvelope.Share share : env.shares) {
            boolean claimed = share.claimedBy != null && !share.claimedBy.isEmpty();
            if (!claimed && !share.refunded) {
                if (share.items != null) {
                    back.addAll(share.items);
                }
                share.items = null;
                share.refunded = true;
                shares++;
            }
        }
        env.refunded = true;
        env.refundedAt = now;
        plugin.getStore().save();
        giveItems(creator, back);
        String how = plugin.getMessages().get(RedEnvelope.CLOSE_CANCELED.equals(env.closeReason)
                ? "red.refund.how.canceled" : "red.refund.how.expired");
        creator.sendMessage(plugin.getMessages().get("red.refund.message", "mode", modeName(env), "how", how,
                "shares", shares, "units", ItemText.countItems(back)));
        return true;
    }

    /** 塞红包的人主动撤回：未被领走的份立刻退回，已经抢到的保持不动。 */
    public boolean cancelEnvelope(Player player, RedEnvelope env) {
        long now = System.currentTimeMillis();
        Messages msg = plugin.getMessages();
        if (!env.isCreator(player.getUniqueId().toString())) {
            player.sendMessage(msg.get("red.cancel.not_owner"));
            return false;
        }
        if (env.closed) {
            player.sendMessage(msg.get("red.cancel.closed"));
            return false;
        }
        if (now >= env.expiresAt) {
            closeForRefund(env, RedEnvelope.CLOSE_EXPIRED, now);
            player.sendMessage(msg.get("red.cancel.expired"));
            return false;
        }
        closeForRefund(env, RedEnvelope.CLOSE_CANCELED, now);
        msg.broadcast("red.cancel.broadcast", "player", player.getName());
        return true;
    }

    /** 每秒巡检：过期关闭 + 给重新上线的塞红包人退回。 */
    public void tick(long now) {
        List<RedEnvelope> all = new ArrayList<RedEnvelope>(plugin.getData().envelopes);
        boolean changed = false;
        for (RedEnvelope env : all) {
            if (!env.closed && now >= env.expiresAt) {
                env.closed = true;
                env.closeReason = RedEnvelope.CLOSE_EXPIRED;
                changed = true;
            }
        }
        if (changed) {
            plugin.getStore().save();
        }
        for (RedEnvelope env : new ArrayList<RedEnvelope>(plugin.getData().envelopes)) {
            if (env.needsRefund()) {
                tryDeliverRefund(env, now);
            }
        }
    }

    /** 玩家上线或打开菜单时，把过期/撤回待退回的红包退给他。 */
    public void deliverPendingRefunds(Player player) {
        String id = player.getUniqueId().toString();
        for (RedEnvelope env : new ArrayList<RedEnvelope>(plugin.getData().envelopes)) {
            if (env.needsRefund() && id.equals(env.creatorId)) {
                tryDeliverRefund(env, System.currentTimeMillis());
            }
        }
    }

    // ------------------------------------------------------------------ 查询

    public List<RedEnvelope> activeEnvelopes(long now) {
        List<RedEnvelope> out = new ArrayList<RedEnvelope>();
        if (now >= 0L) {
            for (RedEnvelope env : plugin.getData().envelopes) {
                if (env.isActive(now)) {
                    out.add(env);
                }
            }
        }
        Collections.sort(out, new Comparator<RedEnvelope>() {
            @Override
            public int compare(RedEnvelope a, RedEnvelope b) {
                return Long.compare(b.id, a.id);
            }
        });
        return out;
    }

    public List<RedEnvelope> relatedEnvelopes(Player player) {
        String id = player.getUniqueId().toString();
        List<RedEnvelope> out = new ArrayList<RedEnvelope>();
        for (RedEnvelope env : plugin.getData().envelopes) {
            if (env.isCreator(id) || env.hasClaimed(id)) {
                out.add(env);
            }
        }
        Collections.sort(out, new Comparator<RedEnvelope>() {
            @Override
            public int compare(RedEnvelope a, RedEnvelope b) {
                return Long.compare(b.createdAt, a.createdAt);
            }
        });
        return out;
    }

    public int activeCount() {
        return activeEnvelopes(System.currentTimeMillis()).size();
    }

    /** 测试用：返回某条玩家已抢的摘要，没抢过返回 null。 */
    public String claimedSummary(RedEnvelope env, Player player) {
        RedEnvelope.Share sh = env.claimOf(player.getUniqueId().toString());
        return sh == null ? null : sh.summary;
    }
}
