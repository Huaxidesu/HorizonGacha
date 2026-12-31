package dev.dsmnh.horizon.gacha.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 受限红包结果。ok=true 只表示合法请求已经完成本地分配和投放尝试，投放失败见分项计数。 */
public final class RestrictedPacketResult {
    public final boolean ok;
    public final String errorCode, errorMessage;
    public final String packetId;
    public final int totalUnits, eligibleCount, shares;
    public final int allocatedUnits, inventoryUnits, droppedUnits, failedUnits;
    public final List<PacketRecipientReceipt> recipients;
    public final List<PacketIgnoredRecipient> ignored;

    public RestrictedPacketResult(boolean ok, String errorCode, String errorMessage, String packetId,
            int totalUnits, int eligibleCount, int shares, int allocatedUnits, int inventoryUnits,
            int droppedUnits, int failedUnits, List<PacketRecipientReceipt> recipients,
            List<PacketIgnoredRecipient> ignored) {
        this.ok = ok; this.errorCode = errorCode; this.errorMessage = errorMessage; this.packetId = packetId;
        this.totalUnits = totalUnits; this.eligibleCount = eligibleCount; this.shares = shares;
        this.allocatedUnits = allocatedUnits; this.inventoryUnits = inventoryUnits;
        this.droppedUnits = droppedUnits; this.failedUnits = failedUnits;
        this.recipients = Collections.unmodifiableList(new ArrayList<PacketRecipientReceipt>(recipients == null ? Collections.<PacketRecipientReceipt>emptyList() : recipients));
        this.ignored = Collections.unmodifiableList(new ArrayList<PacketIgnoredRecipient>(ignored == null ? Collections.<PacketIgnoredRecipient>emptyList() : ignored));
    }

    public static RestrictedPacketResult rejected(String code, String message) {
        return new RestrictedPacketResult(false, code, message, null, 0, 0, 0, 0, 0, 0, 0, null, null);
    }
}
