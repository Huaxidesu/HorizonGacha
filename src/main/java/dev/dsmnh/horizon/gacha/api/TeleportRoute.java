package dev.dsmnh.horizon.gacha.api;

/** Gacha 持有的不透明传送路线。targetKey 由 Mob 发布，Mob 在本地解析实体并执行传送。 */
public final class TeleportRoute {
    public final String token, namespace, sourceServer, targetKey, buttonLabel, buttonHover;
    public final long createdAt, expiresAt;

    public TeleportRoute(String token, String namespace, String sourceServer, String targetKey,
            String buttonLabel, String buttonHover, long createdAt, long expiresAt) {
        this.token=token; this.namespace=namespace; this.sourceServer=sourceServer; this.targetKey=targetKey;
        this.buttonLabel=buttonLabel; this.buttonHover=buttonHover; this.createdAt=createdAt; this.expiresAt=expiresAt;
    }
}
