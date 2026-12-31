package dev.dsmnh.horizon.gacha.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/** 单个实际本地在线候选的份额投放明细。 */
public final class PacketRecipientReceipt {
    public final UUID playerUuid;
    public final String playerName;
    public final ShareStatus status;
    public final int allocatedUnits, allocatedStacks, inventoryUnits, droppedUnits, failedUnits;
    public final List<String> itemSummaries;
    public final String errorCode, errorMessage;

    public PacketRecipientReceipt(UUID playerUuid, String playerName, ShareStatus status, int allocatedUnits,
            int allocatedStacks, int inventoryUnits, int droppedUnits, int failedUnits,
            List<String> itemSummaries, String errorCode, String errorMessage) {
        this.playerUuid = playerUuid; this.playerName = playerName; this.status = status;
        this.allocatedUnits = allocatedUnits; this.allocatedStacks = allocatedStacks;
        this.inventoryUnits = inventoryUnits; this.droppedUnits = droppedUnits; this.failedUnits = failedUnits;
        this.itemSummaries = Collections.unmodifiableList(new ArrayList<String>(itemSummaries == null ? Collections.<String>emptyList() : itemSummaries));
        this.errorCode = errorCode; this.errorMessage = errorMessage;
    }
}
