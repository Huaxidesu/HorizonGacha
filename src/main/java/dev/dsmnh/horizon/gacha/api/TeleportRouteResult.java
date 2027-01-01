package dev.dsmnh.horizon.gacha.api;

/** requestTeleport / claimTeleport 的结构化结果。status 为稳定字符串枚举。 */
public final class TeleportRouteResult {
    public static final String LOCAL_TARGET = "LOCAL_TARGET";
    public static final String REDIRECT_STARTED = "REDIRECT_STARTED";
    public static final String NO_PENDING = "NO_PENDING";
    public static final String INVALID_TELEPORT_TOKEN = "INVALID_TELEPORT_TOKEN";
    public static final String EXPIRED = "EXPIRED";
    public static final String GROUP_INACTIVE = "GROUP_INACTIVE";
    public static final String DATABASE_UNAVAILABLE = "DATABASE_UNAVAILABLE";
    public static final String INVALID_ARGUMENT = "INVALID_ARGUMENT";
    public static final String NOT_PRIMARY_THREAD = "NOT_PRIMARY_THREAD";
    public static final String SESSION_CLOSED = "SESSION_CLOSED";
    public static final String INTERNAL_ERROR = "INTERNAL_ERROR";
    public final String status, errorCode, errorMessage;
    public final TeleportRoute route;

    public TeleportRouteResult(String status, String errorCode, String errorMessage, TeleportRoute route) {
        this.status=status; this.errorCode=errorCode; this.errorMessage=errorMessage; this.route=route;
    }
}
