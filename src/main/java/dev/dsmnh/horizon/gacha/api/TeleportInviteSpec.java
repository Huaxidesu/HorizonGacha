package dev.dsmnh.horizon.gacha.api;

/** 受限可点击传送邀请参数。按钮命令不接受调用方输入，由 Gacha 固定生成。 */
public final class TeleportInviteSpec {
    public final String targetKey;
    public final String buttonLabel;
    public final String buttonHover;
    public final int ttlSeconds;

    public TeleportInviteSpec(String targetKey, String buttonLabel, String buttonHover, int ttlSeconds) {
        this.targetKey = targetKey;
        this.buttonLabel = buttonLabel == null || buttonLabel.isEmpty() ? "一键传送" : buttonLabel;
        this.buttonHover = buttonHover == null || buttonHover.isEmpty() ? "点击前往年兽所在位置" : buttonHover;
        this.ttlSeconds = ttlSeconds;
    }
}
