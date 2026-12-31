package dev.dsmnh.horizon.gacha.data;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.bukkit.inventory.ItemStack;

import dev.dsmnh.horizon.gacha.model.Tier;

/** 整个插件的数据快照，由 DataStore 读写 data.yml。 */
public final class GameData {

    // ------------------------------------------------ 定时抽卡
    public long deadline;
    public boolean enabled;
    public boolean afk;
    public long nextDrawAt;
    public int count;
    public String last = "";
    public List<String> history = new ArrayList<String>();
    /** 附属赠抽的结构化内部审计；不依赖 history 自由文本。 */
    public List<AddonDrawAudit> addonDraws = new ArrayList<AddonDrawAudit>();
    public String target = "";
    /** UUID -> 每日自助抽卡次数 */
    public Map<String, Daily> daily = new HashMap<String, Daily>();
    /** UUID -> 欧皇榜记录 */
    public Map<String, BoardEntry> board = new HashMap<String, BoardEntry>();
    public Lottery lottery = new Lottery();

    // ------------------------------------------------ 物品红包
    public long nextEnvelopeId = 1L;
    public List<RedEnvelope> envelopes = new ArrayList<RedEnvelope>();

    // ------------------------------------------------ 指定红包（定向发送物品）
    public long nextGiftId = 1L;
    public List<GiftPacket> gifts = new ArrayList<GiftPacket>();

    // ------------------------------------------------ 奖池投稿
    public long nextPoolItemId = 1L;
    public List<PoolItem> poolItems = new ArrayList<PoolItem>();
    public List<PendingItem> pendingItems = new ArrayList<PendingItem>();

    public static final class PendingItem {
        public String playerId = "";
        public String playerName = "";
        public String note = "";
        public ItemStack item;
    }

    // ------------------------------------------------ 大乐透待发奖励（离线中奖者上线补发）
    public long nextLotteryAwardId = 1L;
    public List<LotteryAward> lotteryAwards = new ArrayList<LotteryAward>();

    // ------------------------------------------------ 天选之人奖项（管理员存入）
    public int lotterySpecialThreshold = 0;
    public long nextSpecialItemId = 1L;
    public List<SpecialItem> specialItems = new ArrayList<SpecialItem>();

    public static final class LotteryAward {
        public long id;
        public int roundNo;
        public String playerId = "";
        public String playerName = "";
        /** buff / item / warp / special_item */
        public String prizeType = "buff";
        public String buffTier = "";
        public int buffId;
        public int amplifier;
        public String buffName = "";
        public String buffAction = "POTION";
        public String extra = "";
        public ItemStack item;
        public long createdAt;
    }

    /** 一条附属赠抽成功的结构化记录。 */
    public static final class AddonDrawAudit {
        public String receiptId = "";
        public String grantId = "";
        public String namespace = "";
        public String sourceType = "";
        public String jobId = "";
        public String description = "";
        public int index;
        public int requested;
        public String playerUuid = "";
        public String playerName = "";
        public String outcomeKind = "";
        public String tier = "";
        public String displayName = "";
        public boolean submissionItem;
        public boolean fallback;
        public long completedAt;
    }

    // ------------------------------------------------ 附属受限红包本地审计（单服或群组数据库未连接时）
    public List<PacketGrant> packetGrants = new ArrayList<PacketGrant>();

    public static final class PacketGrant {
        public String packetId = "";
        public String namespace = "";
        public String description = "";
        public boolean lucky;
        public int totalUnits;
        public int eligibleCount;
        public int shares;
        public int allocatedUnits;
        public int inventoryUnits;
        public int droppedUnits;
        public int failedUnits;
        public String status = "";
        public long createdAt;
        public long updatedAt;
        public long completedAt;
        public List<PacketShare> sharesList = new ArrayList<PacketShare>();
    }

    public static final class PacketShare {
        public String playerUuid = "";
        public String playerName = "";
        public int shareOrder;
        public int allocatedUnits;
        public int allocatedStacks;
        public int inventoryUnits;
        public int droppedUnits;
        public int failedUnits;
        public String status = "";
        public String errorCode = "";
        public String errorMessage = "";
        public long deliveredAt;
        public List<String> itemBlobs = new ArrayList<String>();
        public List<String> itemSummaries = new ArrayList<String>();
    }

    public static final class Daily {
        public String date = "";
        public int used;
    }

    public static final class BoardEntry {
        public String name = "";
        public int count;
        public int[] tiers = new int[Tier.values().length];
        public long first;
        public long last;

        public int score() {
            int score = 0;
            Tier[] all = Tier.values();
            for (int i = 0; i < all.length && i < tiers.length; i++) {
                score += tiers[i] * all[i].getRankScore();
            }
            return score;
        }
    }

    public static final class Lottery {
        public int round;
        public long start;
        public long end;
        public boolean announced;
        public boolean remindHalf;
        public boolean remindTen;
        /** UUID -> 玩家名（按报名先后） */
        public Map<String, String> entered = new LinkedHashMap<String, String>();
    }
}
