package dev.dsmnh.horizon.gacha.api;

import java.util.UUID;

/** 候选列表中不在当前节点在线的条目，不欠发不补发。 */
public final class PacketIgnoredRecipient {
    public final UUID playerUuid;
    public final String errorCode, errorMessage;

    public PacketIgnoredRecipient(UUID playerUuid, String errorCode, String errorMessage) {
        this.playerUuid = playerUuid; this.errorCode = errorCode; this.errorMessage = errorMessage;
    }
}
