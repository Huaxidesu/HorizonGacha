package dev.dsmnh.horizon.gacha.model;

import dev.dsmnh.horizon.gacha.data.PoolItem;

/** 一次抽取的结果：内置 buff 或玩家投稿的奖池物品。 */
public final class DrawOutcome {

    public final BuffPick pick;
    public final PoolItem card;

    public DrawOutcome(BuffPick pick, PoolItem card) {
        this.pick = pick;
        this.card = card;
    }

    public boolean isCard() {
        return card != null;
    }

    public Tier tier() {
        return card != null ? card.tier : pick.tier;
    }

    public String name() {
        return card != null ? card.describe() : pick.name;
    }
}
