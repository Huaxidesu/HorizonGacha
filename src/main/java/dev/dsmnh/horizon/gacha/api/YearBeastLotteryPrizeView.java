package dev.dsmnh.horizon.gacha.api;

/** 年兽大乐透单项奖品；ITEM 来自真实抽卡池投稿（donorName 非空），BUFF 为内置正面药水增益（donorName 为 null）。 */
public final class YearBeastLotteryPrizeView {
    public final DrawOutcomeKind kind;
    public final String tier, displayName, donorName;

    public YearBeastLotteryPrizeView(String tier, String displayName, String donorName) {
        this(DrawOutcomeKind.ITEM, tier, displayName, donorName);
    }

    public YearBeastLotteryPrizeView(DrawOutcomeKind kind, String tier, String displayName, String donorName) {
        this.kind = kind == null ? DrawOutcomeKind.ITEM : kind;
        this.tier = tier; this.displayName = displayName; this.donorName = donorName;
    }
}
