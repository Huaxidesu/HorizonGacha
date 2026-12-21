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
