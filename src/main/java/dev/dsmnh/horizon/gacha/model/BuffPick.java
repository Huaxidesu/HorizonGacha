package dev.dsmnh.horizon.gacha.model;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** 抽卡池中的一个条目。 */
public final class BuffPick {

    public enum Action {
        POTION, ITEM, LIGHTNING, CLEAR, WARP_PERM, WARP_STICKY, WARP_TEMP, WARP_DOWN10
    }

    /** “正面 buff”的药水 ID 集合：抽中时播报会补一句绿色彩蛋。 */
    private static final Set<Integer> GOOD_POTION_IDS = new HashSet<Integer>(Arrays.asList(
            45, 74, 36, 102, 40, 57, 98, 60, 56, 73, 59, 83, 82, 1));

    public final int potionId;
    public final int amplifier;
    public final String name;
    public final Tier tier;
    public final Action action;

    public BuffPick(int potionId, int amplifier, String name, Tier tier, Action action) {
        this.potionId = potionId;
        this.amplifier = amplifier;
        this.name = name;
        this.tier = tier;
        this.action = action;
    }

    public boolean isPositivePotion() {
        return action == Action.POTION && GOOD_POTION_IDS.contains(potionId);
    }
}
