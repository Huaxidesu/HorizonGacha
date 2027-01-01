package dev.dsmnh.horizon.gacha.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 不可变群组赠抽任务快照。 */
public final class BonusGrantJobView {
    public final String jobId, namespace, idempotencyKey, description;
    public final long createdAt, expiresAt, updatedAt;
    public final int globalDraws, ttlSeconds;
    public final int targetCount;
    public final int pendingTargets, processingTargets, deliveredTargets, partialTargets,
            failedTargets, expiredTargets, needsReviewTargets;
    public final int requestedDraws, deliveredDraws, failedDraws;
    public final JobState state;
    public final BonusDrawMode mode;
    public final List<BonusGrantTargetView> targets;

    public BonusGrantJobView(String jobId, String namespace, String idempotencyKey, String description,
            long createdAt, long expiresAt, long updatedAt, int globalDraws, int ttlSeconds, int targetCount,
            int pendingTargets, int processingTargets, int deliveredTargets, int partialTargets,
            int failedTargets, int expiredTargets, int needsReviewTargets, int requestedDraws,
            int deliveredDraws, int failedDraws, JobState state, List<BonusGrantTargetView> targets) {
        this(jobId, namespace, idempotencyKey, description, createdAt, expiresAt, updatedAt, globalDraws, ttlSeconds,
                targetCount, pendingTargets, processingTargets, deliveredTargets, partialTargets, failedTargets,
                expiredTargets, needsReviewTargets, requestedDraws, deliveredDraws, failedDraws, state, targets, BonusDrawMode.STANDARD);
    }

    public BonusGrantJobView(String jobId, String namespace, String idempotencyKey, String description,
            long createdAt, long expiresAt, long updatedAt, int globalDraws, int ttlSeconds, int targetCount,
            int pendingTargets, int processingTargets, int deliveredTargets, int partialTargets,
            int failedTargets, int expiredTargets, int needsReviewTargets, int requestedDraws,
            int deliveredDraws, int failedDraws, JobState state, List<BonusGrantTargetView> targets, BonusDrawMode mode) {
        this.jobId = jobId; this.namespace = namespace; this.idempotencyKey = idempotencyKey; this.description = description;
        this.createdAt = createdAt; this.expiresAt = expiresAt; this.updatedAt = updatedAt;
        this.globalDraws = globalDraws; this.ttlSeconds = ttlSeconds; this.targetCount = targetCount;
        this.pendingTargets = pendingTargets; this.processingTargets = processingTargets; this.deliveredTargets = deliveredTargets;
        this.partialTargets = partialTargets; this.failedTargets = failedTargets; this.expiredTargets = expiredTargets;
        this.needsReviewTargets = needsReviewTargets; this.requestedDraws = requestedDraws;
        this.deliveredDraws = deliveredDraws; this.failedDraws = failedDraws; this.state = state;
        this.mode = mode == null ? BonusDrawMode.STANDARD : mode;
        this.targets = Collections.unmodifiableList(new ArrayList<BonusGrantTargetView>(targets == null ? Collections.<BonusGrantTargetView>emptyList() : targets));
    }
}
