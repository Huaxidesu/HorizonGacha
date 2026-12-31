package dev.dsmnh.horizon.gacha.api;

/** 附属公告受理结果。 */
public final class AnnouncementReceipt {
    public final boolean accepted;
    public final boolean localBroadcast;
    public final boolean remoteQueued;
    public final String announcementId;
    public final String errorCode, errorMessage;

    public AnnouncementReceipt(boolean accepted, boolean localBroadcast, boolean remoteQueued,
            String announcementId, String errorCode, String errorMessage) {
        this.accepted = accepted; this.localBroadcast = localBroadcast; this.remoteQueued = remoteQueued;
        this.announcementId = announcementId; this.errorCode = errorCode; this.errorMessage = errorMessage;
    }
}
