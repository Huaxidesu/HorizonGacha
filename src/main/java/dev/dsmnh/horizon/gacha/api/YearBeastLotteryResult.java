package dev.dsmnh.horizon.gacha.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 年兽大乐透发布/重放结果。ok=true 表示已完成并持久化；失败不生成轮次。 */
public final class YearBeastLotteryResult {
    public final boolean ok;
    public final String errorCode, errorMessage, lotteryId, namespace, idempotencyKey, description;
    public final boolean created, announced;
    public final int participantCount, shares, awardedItems, awardedBuffs, unfilledShares;
    public final long createdAt, completedAt;
    public final List<YearBeastLotteryWins> winners;

    /** 保留旧构造器；未指明增益数量时按 0 计。 */
    public YearBeastLotteryResult(boolean ok, String errorCode, String errorMessage, String lotteryId,
            String namespace, String idempotencyKey, String description, boolean created, boolean announced,
            int participantCount, int shares, int awardedItems, int unfilledShares,
            long createdAt, long completedAt, List<YearBeastLotteryWins> winners) {
        this(ok, errorCode, errorMessage, lotteryId, namespace, idempotencyKey, description, created, announced,
                participantCount, shares, awardedItems, 0, unfilledShares, createdAt, completedAt, winners);
    }

    public YearBeastLotteryResult(boolean ok, String errorCode, String errorMessage, String lotteryId,
            String namespace, String idempotencyKey, String description, boolean created, boolean announced,
            int participantCount, int shares, int awardedItems, int awardedBuffs, int unfilledShares,
            long createdAt, long completedAt, List<YearBeastLotteryWins> winners) {
        this.ok=ok; this.errorCode=errorCode; this.errorMessage=errorMessage; this.lotteryId=lotteryId;
        this.namespace=namespace; this.idempotencyKey=idempotencyKey; this.description=description;
        this.created=created; this.announced=announced; this.participantCount=participantCount;
        this.shares=shares; this.awardedItems=awardedItems; this.awardedBuffs=awardedBuffs; this.unfilledShares=unfilledShares;
        this.createdAt=createdAt; this.completedAt=completedAt;
        this.winners=Collections.unmodifiableList(new ArrayList<YearBeastLotteryWins>(winners==null?Collections.<YearBeastLotteryWins>emptyList():winners));
    }
    public static YearBeastLotteryResult rejected(String code, String message) {
        return new YearBeastLotteryResult(false,code,message,null,null,null,null,false,false,0,0,0,0,0,0L,0L,null);
    }
}
