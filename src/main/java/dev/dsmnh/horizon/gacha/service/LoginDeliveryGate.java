package dev.dsmnh.horizon.gacha.service;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/** 按玩家记录登录后的奖励到账等待窗口，使用单调时钟避免系统校时影响等待时长。 */
public final class LoginDeliveryGate {
    /** 玩家登录后等待客户端与服务端完成背包同步的时长。 */
    public static final long DEFAULT_DELAY_MILLIS = 10_000L;

    private final long delayNanos;
    private final Map<UUID, Long> readyAtNanos = new HashMap<UUID, Long>();

    public LoginDeliveryGate() {
        this(DEFAULT_DELAY_MILLIS);
    }

    public LoginDeliveryGate(long delayMillis) {
        if (delayMillis < 0L) {
            throw new IllegalArgumentException("delayMillis must not be negative");
        }
        this.delayNanos = TimeUnit.MILLISECONDS.toNanos(delayMillis);
    }

    /** 玩家登录时登记等待窗口；重新登录会从新的登录时刻重新计算完整时长。 */
    public synchronized void beginLogin(UUID playerId, long nowNanos) {
        if (playerId != null) {
            readyAtNanos.put(playerId, nowNanos + delayNanos);
        }
    }

    /** 尚未登记（例如插件启用时已在线的玩家）或等待期满时允许到账。 */
    public synchronized boolean isReady(UUID playerId, long nowNanos) {
        Long readyAt = readyAtNanos.get(playerId);
        return readyAt == null || nowNanos - readyAt.longValue() >= 0L;
    }

    /** 玩家退出时清除窗口；旧会话遗留的延迟任务不能影响其后的登录。 */
    public synchronized void endSession(UUID playerId) {
        readyAtNanos.remove(playerId);
    }
}