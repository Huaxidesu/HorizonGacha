package dev.dsmnh.horizon.gacha.api;

/** 直接赠抽请求。字段不做宽限截断，由服务校验并要求 1..100。 */
public final class BonusDrawRequest {
    public final int count;
    public final BonusSourceType sourceType;
    public final String description;
    public final BonusDrawMode mode;

    public BonusDrawRequest(int count, BonusSourceType sourceType, String description) {
        this(count, sourceType, description, BonusDrawMode.STANDARD);
    }

    public BonusDrawRequest(int count, BonusSourceType sourceType, String description, BonusDrawMode mode) {
        this.count = count;
        this.sourceType = sourceType;
        this.description = description;
        this.mode = mode;
    }
}
