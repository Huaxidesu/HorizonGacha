package dev.dsmnh.horizon.gacha.api;

/** 年兽大乐透发布请求。namespace 取自会话；idempotencyKey 必填，description 可选，announce 默认 true。 */
public final class YearBeastLotteryRequest {
    public final String idempotencyKey;
    public final String description;
    public final boolean announce;

    public YearBeastLotteryRequest(String idempotencyKey, String description, boolean announce) {
        this.idempotencyKey=idempotencyKey; this.description=description; this.announce=announce;
    }
}
