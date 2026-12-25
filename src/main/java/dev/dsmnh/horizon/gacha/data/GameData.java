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
