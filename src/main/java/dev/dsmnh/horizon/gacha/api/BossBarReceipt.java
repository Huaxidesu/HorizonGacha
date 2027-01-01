package dev.dsmnh.horizon.gacha.api;

/** 血条发布/移除回执。 */
public final class BossBarReceipt {
    public final boolean ok;
    public final String errorCode, errorMessage, barId, revision;
    public final long expiresAt;
    public BossBarReceipt(boolean ok, String errorCode, String errorMessage, String barId, String revision, long expiresAt) {
        this.ok=ok; this.errorCode=errorCode; this.errorMessage=errorMessage; this.barId=barId; this.revision=revision; this.expiresAt=expiresAt;
    }
    public static BossBarReceipt rejected(String code, String message, String barId) {
        return new BossBarReceipt(false,code,message,barId,null,0L);
    }
}
