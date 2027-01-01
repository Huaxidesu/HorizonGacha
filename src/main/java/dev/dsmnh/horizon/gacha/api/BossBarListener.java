package dev.dsmnh.horizon.gacha.api;

import java.util.List;

/** 本地主线程收到活跃血条全量快照；每次变化回调一次，订阅或替换监听时立即重放。 */
public interface BossBarListener {
    void onBossBarsChanged(List<BossBarState> activeStates);
}
