package dev.dsmnh.horizon.gacha.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import dev.dsmnh.horizon.gacha.data.PoolItem;
import dev.dsmnh.horizon.gacha.model.BuffPick;
import dev.dsmnh.horizon.gacha.model.BuffPool;
import dev.dsmnh.horizon.gacha.model.DrawOutcome;
import dev.dsmnh.horizon.gacha.model.Tier;

/**
 * POSITIVE_MIX 的统一抽取规则：沿用档位权重，每档候选为该档正面药水增益与可用的 CHANNEL_GACHA 真实投稿。
 * 同一档内每个候选等概率；只接受 BuffPick.isPositivePotion() 的增益，绝不产生伤害、整蛊、清效果、位移、闪电或非药水效果。
 */
public final class PositiveMix {
    private static final List<BuffPick> POSITIVE;

    static {
        List<BuffPick> list = new ArrayList<BuffPick>();
        for (BuffPick pick : BuffPool.all()) {
            if (pick != null && pick.isPositivePotion()) {
                list.add(pick);
            }
        }
        POSITIVE = java.util.Collections.unmodifiableList(list);
    }

    private PositiveMix() {
    }

    /** 内置正面药水条目（只读，恒定非空）。 */
    public static List<BuffPick> positives() {
        return POSITIVE;
    }

    /** 从全部正面药水中等概率取一个，供并发领卡失败时补偿；结果仍只可能是正面增益。 */
    public static BuffPick anyPositive(Random random) {
        return POSITIVE.get(random.nextInt(POSITIVE.size()));
    }

    /** 从给定真实投稿与全部正面药水中抽取一个结果；不修改入参，也不产生任何非正面结果。 */
    public static DrawOutcome pick(List<PoolItem> cards, Random random) {
        int[] tierCapacity = new int[Tier.values().length];
        int totalWeight = 0;
        for (Tier tier : Tier.values()) {
            int count = 0;
            for (BuffPick pick : POSITIVE) {
                if (pick.tier == tier) {
                    count++;
                }
            }
            if (cards != null) {
                for (PoolItem card : cards) {
                    if (card != null && card.tier == tier) {
                        count++;
                    }
                }
            }
            if (count > 0) {
                tierCapacity[tier.ordinal()] = count;
                totalWeight += tier.getWeight();
            }
        }
        if (totalWeight <= 0) {
            return null;
        }
        int roll = random.nextInt(totalWeight);
        Tier chosen = null;
        int acc = 0;
        for (Tier tier : Tier.values()) {
            if (tierCapacity[tier.ordinal()] <= 0) {
                continue;
            }
            acc += tier.getWeight();
            if (roll < acc) {
                chosen = tier;
                break;
            }
        }
        if (chosen == null) {
            return null;
        }
        List<BuffPick> buffs = new ArrayList<BuffPick>();
        for (BuffPick pick : POSITIVE) {
            if (pick.tier == chosen) {
                buffs.add(pick);
            }
        }
        List<PoolItem> cardsInTier = new ArrayList<PoolItem>();
        if (cards != null) {
            for (PoolItem card : cards) {
                if (card != null && card.tier == chosen) {
                    cardsInTier.add(card);
                }
            }
        }
        int index = random.nextInt(buffs.size() + cardsInTier.size());
        if (index < buffs.size()) {
            return new DrawOutcome(buffs.get(index), null);
        }
        return new DrawOutcome(null, cardsInTier.get(index - buffs.size()));
    }
}
