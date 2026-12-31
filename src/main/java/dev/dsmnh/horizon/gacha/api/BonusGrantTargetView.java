package dev.dsmnh.horizon.gacha.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** 不可变的单人目标快照。 */
public final class BonusGrantTargetView {
    public final UUID playerUuid;
    public final String playerName, snapshotServerId;
    public final int globalDraws, damageDraws, requestedDraws, deliveredDraws, failedDraws;
    public final TargetState state;
    public final String reasonCode, reasonMessage;
    public final String claimedByServer;
    public final long claimedAt, leaseUntil, completedAt;
    public final int attempts;
    public final List<DrawReceipt> receipts;

    public BonusGrantTargetView(UUID playerUuid, String playerName, String snapshotServerId,
            int globalDraws, int damageDraws, int requestedDraws, int deliveredDraws, int failedDraws,
            TargetState state, String reasonCode, String reasonMessage, String claimedByServer,
            long claimedAt, long leaseUntil, long completedAt, int attempts, List<DrawReceipt> receipts) {
        this.playerUuid = playerUuid; this.playerName = playerName; this.snapshotServerId = snapshotServerId;
        this.globalDraws = globalDraws; this.damageDraws = damageDraws; this.requestedDraws = requestedDraws;
        this.deliveredDraws = deliveredDraws; this.failedDraws = failedDraws; this.state = state;
        this.reasonCode = reasonCode; this.reasonMessage = reasonMessage; this.claimedByServer = claimedByServer;
        this.claimedAt = claimedAt; this.leaseUntil = leaseUntil; this.completedAt = completedAt; this.attempts = attempts;
        this.receipts = Collections.unmodifiableList(new ArrayList<DrawReceipt>(receipts == null ? Collections.<DrawReceipt>emptyList() : receipts));
    }
}
