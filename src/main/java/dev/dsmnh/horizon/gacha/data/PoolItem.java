package dev.dsmnh.horizon.gacha.data;

import org.bukkit.inventory.ItemStack;

import dev.dsmnh.horizon.gacha.model.Tier;
import dev.dsmnh.horizon.gacha.util.ItemText;

/** 玩家投稿进奖池的一个格子：一格就是一个独立奖池物品，抽中时整组发放。 */
public final class PoolItem {

    public static final String CHANNEL_GACHA = "gacha";
    public static final String CHANNEL_LOTTERY = "lottery";

    public long id;
    public String channel = CHANNEL_GACHA;
    public String donorId = "";
    public String donorName = "";
    public Tier tier = Tier.E;
    public long createdAt;
    /** true 表示玩家投稿时选择「本次大乐透开奖」，本期开奖必定全部发放；false 为默认直接进奖池。 */
    public boolean guaranteed;
    /** 完整 NBT 的整组物品。 */
    public ItemStack item;

    public int totalUnits() {
        return item == null ? 0 : item.getAmount();
    }

    public String displayName() {
        return ItemText.nameOf(item);
    }

    public String describe() {
        return ItemText.describe(item);
    }
}
