package dev.dsmnh.horizon.gacha.api;

/** 单次赠抽的不可变回执。 */
public final class DrawReceipt {
    public final int index;
    public final BonusSourceType sourceType;
    public final boolean delivered;
    public final DrawOutcomeKind outcomeKind;
    public final String tier;
    public final String displayName;
    public final boolean submissionItem;
    public final boolean fallback;
    public final String errorCode;
    public final String errorMessage;
    public final long completedAt;

    public DrawReceipt(int index, BonusSourceType sourceType, boolean delivered, DrawOutcomeKind outcomeKind,
            String tier, String displayName, boolean submissionItem, boolean fallback,
            String errorCode, String errorMessage, long completedAt) {
        this.index = index;
        this.sourceType = sourceType;
        this.delivered = delivered;
        this.outcomeKind = outcomeKind;
        this.tier = tier;
        this.displayName = displayName;
        this.submissionItem = submissionItem;
        this.fallback = fallback;
        this.errorCode = errorCode;
        this.errorMessage = errorMessage;
        this.completedAt = completedAt;
    }
}
