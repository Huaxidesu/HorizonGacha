package dev.dsmnh.horizon.gacha.model;

import java.util.Random;

/**
 * 抽卡分级：SSR / S / A / B / C / D / E，档位权重合计 100。
 */
public enum Tier {
    SSR("SSR", 2, 500, "§d"),
    S("S", 5, 200, "§6"),
    A("A", 10, 100, "§c"),
    B("B", 16, 50, "§5"),
    C("C", 24, 20, "§9"),
    D("D", 26, 10, "§7"),
    E("E", 17, 5, "§8");

    private final String label;
    private final int weight;
    private final int rankScore;
    private final String color;

    Tier(String label, int weight, int rankScore, String color) {
        this.label = label;
        this.weight = weight;
        this.rankScore = rankScore;
        this.color = color;
    }

    /** 对外显示分级（SSR/S/A/B/C/D/E）。 */
    public String getLabel() {
        return label;
    }

    public int getWeight() {
        return weight;
    }

    public int getRankScore() {
        return rankScore;
    }

    /** 带颜色、以颜色重置结尾的分级名，例如 §dSSR§r。 */
    public String getDisplay() {
        return color + label + "§r";
    }

    /** 按阶级权重抽取一个分级（权重合计 100）。 */
    public static Tier draw(Random random) {
        int roll = random.nextInt(100);
        int acc = 0;
        for (Tier tier : values()) {
            acc += tier.weight;
            if (roll < acc) {
                return tier;
            }
        }
        return E;
    }
}
