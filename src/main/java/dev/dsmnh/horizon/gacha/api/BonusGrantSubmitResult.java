package dev.dsmnh.horizon.gacha.api;

/** 群组赠抽任务提交结果。 */
public final class BonusGrantSubmitResult {
    public final boolean ok;
    public final String errorCode;
    public final String errorMessage;
    public final String jobId;
    public final boolean created;
    public final BonusGrantJobView job;
    public final int ignoredDamageCandidates;

    public BonusGrantSubmitResult(boolean ok, String errorCode, String errorMessage, String jobId,
            boolean created, BonusGrantJobView job, int ignoredDamageCandidates) {
        this.ok = ok;
        this.errorCode = errorCode;
        this.errorMessage = errorMessage;
        this.jobId = jobId;
        this.created = created;
        this.job = job;
        this.ignoredDamageCandidates = ignoredDamageCandidates;
    }

    public static BonusGrantSubmitResult rejected(String code, String message) {
        return new BonusGrantSubmitResult(false, code, message, null, false, null, 0);
    }
}
