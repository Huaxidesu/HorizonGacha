package dev.dsmnh.horizon.gacha.api;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 群组在线赠抽任务请求。damageBonusByUuid 只是候选，是否命中由提交时在线快照决定。 */
public final class BonusGrantRequest {
    public final String idempotencyKey;
    public final int globalDraws;
    public final Map<UUID, Integer> damageBonusByUuid;
    public final String description;
    public final int ttlSeconds;
    public final BonusDrawMode mode;

    public BonusGrantRequest(String idempotencyKey, int globalDraws, Map<UUID, Integer> damageBonusByUuid,
            String description, int ttlSeconds) {
        this(idempotencyKey, globalDraws, damageBonusByUuid, description, ttlSeconds, BonusDrawMode.STANDARD);
    }

    public BonusGrantRequest(String idempotencyKey, int globalDraws, Map<UUID, Integer> damageBonusByUuid,
            String description, int ttlSeconds, BonusDrawMode mode) {
        this.idempotencyKey = idempotencyKey;
        this.globalDraws = globalDraws;
        this.damageBonusByUuid = Collections.unmodifiableMap(new HashMap<UUID, Integer>(
                damageBonusByUuid == null ? Collections.<UUID, Integer>emptyMap() : damageBonusByUuid));
        this.description = description;
        this.ttlSeconds = ttlSeconds;
        this.mode = mode;
    }
}
