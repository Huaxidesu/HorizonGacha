package dev.dsmnh.horizon.gacha.data;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.inventory.ItemStack;

/** 一个物品红包（塞红包）。 */
public final class RedEnvelope {

    public static final String CLOSE_COMPLETED = "completed";
    public static final String CLOSE_EXPIRED = "expired";
    public static final String CLOSE_CANCELED = "canceled";

    public long id;
    public String creatorId = "";
    public String creatorName = "";
    public long createdAt;
    public long expiresAt;
    /** true = 拼手气（每份件数随机）；false = 平分（最多相差 1 件）。 */
    public boolean lucky = true;
    public boolean closed;
    public String closeReason = "";
    /** 过期或提前撤回时，是否已把未领的份额退回给塞红包的人。 */
    public boolean refunded;
    public long refundedAt;
    /** 本红包一共塞入了多少件物品（用来显示）。 */
    public int totalUnits;
    /** 创建时编辑页占用的格子数（额度按格子计算）。 */
    public int sourceSlots;
    /** 创建时编辑页中物品种类键，用于红包渠道额度统计。 */
    public List<String> sourceTypeKeys = new ArrayList<String>();
    public List<Share> shares = new ArrayList<Share>();

    public static final class Share {
        /** 尚未被抢时保存实际物品；被抢或退回后清空，只留下 summary。 */
        public List<ItemStack> items;
        public String claimedBy = "";
        public String claimedName = "";
        public long claimedAt;
        /** 被抢到时那 一份 的内容摘要。 */
        public String summary = "";
        public boolean refunded;
    }

    public int totalShares() {
        return shares.size();
    }

    public int claimedCount() {
        int n = 0;
        for (Share share : shares) {
            if (share.claimedBy != null && !share.claimedBy.isEmpty()) {
                n++;
            }
        }
        return n;
    }

    public int refundedCount() {
        int n = 0;
        for (Share share : shares) {
            if (share.refunded) {
                n++;
            }
        }
        return n;
    }

    /** 还没有被抢、也没有被退回的份额数量。 */
    public int remainingCount() {
        int n = 0;
        for (Share share : shares) {
            boolean claimed = share.claimedBy != null && !share.claimedBy.isEmpty();
            if (!claimed && !share.refunded) {
                n++;
            }
        }
        return n;
    }

    /** 还没有被抢的份中，剩余物品件数。 */
    public int remainingUnits() {
        int n = 0;
        for (Share share : shares) {
            if ((share.claimedBy == null || share.claimedBy.isEmpty()) && !share.refunded && share.items != null) {
                for (ItemStack stack : share.items) {
                    if (stack != null) {
                        n += stack.getAmount();
                    }
                }
            }
        }
        return n;
    }

    public Share firstUnclaimed() {
        for (Share share : shares) {
            boolean claimed = share.claimedBy != null && !share.claimedBy.isEmpty();
            if (!claimed && !share.refunded) {
                return share;
            }
        }
        return null;
    }

    public boolean hasClaimed(String playerId) {
        if (playerId == null) {
            return false;
        }
        for (Share share : shares) {
            if (playerId.equals(share.claimedBy)) {
                return true;
            }
        }
        return false;
    }

    public Share claimOf(String playerId) {
        if (playerId == null) {
            return null;
        }
        for (Share share : shares) {
            if (playerId.equals(share.claimedBy)) {
                return share;
            }
        }
        return null;
    }

    public boolean isCreator(String playerId) {
        return playerId != null && playerId.equals(creatorId);
    }

    /** 现在还摆在抢红包大厅里、可以被点击的红包。 */
    public boolean isActive(long now) {
        return !closed && remainingCount() > 0 && now < expiresAt;
    }

    /** 是否仍在等待把未领份额退回：只有过期或撤回关闭的红包需要退回。 */
    public boolean needsRefund() {
        if (!closed || refunded) {
            return false;
        }
        return CLOSE_EXPIRED.equals(closeReason) || CLOSE_CANCELED.equals(closeReason);
    }

    /** 给菜单用的状态文案键，由 Messages 解析。 */
    public String statusKey(long now) {
        if (!closed && now >= expiresAt) {
            return "red.status.expired";
        }
        if (CLOSE_COMPLETED.equals(closeReason)) {
            return "red.status.completed";
        }
        if (CLOSE_EXPIRED.equals(closeReason)) {
            return "red.status.expired";
        }
        if (CLOSE_CANCELED.equals(closeReason)) {
            return "red.status.canceled";
        }
        return "red.status.open";
    }
}
