package dev.dsmnh.horizon.gacha.api;

/** 跨服血条快照。发布时 ownerServer/revision/expiresAt 由 Gacha 填写；title 应为固定展示名，不含实时血量数字。 */
public final class BossBarState {
    public final String barId, title, ownerServer, revision;
    public final double current, max;
    public final BossBarColor color;
    public final int ttlSeconds;
    public final long expiresAt;

    /** 发布请求：Gacha 填写 ownerServer/revision/expiresAt。 */
    public BossBarState(String barId, String title, double current, double max, BossBarColor color, int ttlSeconds) {
        this(barId,title,current,max,color,ttlSeconds,null,null,0L);
    }
    public BossBarState(String barId, String title, double current, double max, BossBarColor color, int ttlSeconds,
            String ownerServer, String revision, long expiresAt) {
        this.barId=barId; this.title=title; this.current=current; this.max=max; this.color=color;
        this.ttlSeconds=ttlSeconds; this.ownerServer=ownerServer; this.revision=revision; this.expiresAt=expiresAt;
    }
}
