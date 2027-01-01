package dev.dsmnh.horizon.gacha.api;

/** 带受限传送按钮的公告受理结果。token 为不可猜测的 UUID；expiresAt 为绝对毫秒时间。 */
public final class TeleportAnnouncementReceipt {
    public final boolean accepted, localBroadcast, remoteQueued;
    public final String announcementId, errorCode, errorMessage, teleportToken;
    public final long teleportExpiresAt;

    public TeleportAnnouncementReceipt(boolean accepted, boolean localBroadcast, boolean remoteQueued,
            String announcementId, String errorCode, String errorMessage, String teleportToken, long teleportExpiresAt) {
        this.accepted=accepted; this.localBroadcast=localBroadcast; this.remoteQueued=remoteQueued;
        this.announcementId=announcementId; this.errorCode=errorCode; this.errorMessage=errorMessage;
        this.teleportToken=teleportToken; this.teleportExpiresAt=teleportExpiresAt;
    }
    public static TeleportAnnouncementReceipt rejected(String id, String code, String message) {
        return new TeleportAnnouncementReceipt(false,false,false,id,code,message,null,0L);
    }
}
