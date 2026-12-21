package dev.dsmnh.horizon.gacha.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import dev.dsmnh.horizon.gacha.model.BuffPick.Action;

/** 内置的 64 项 buff 池。 */
public final class BuffPool {

    private static final List<BuffPick> ALL = new ArrayList<BuffPick>();

    static {
        add(new BuffPick(0, 99, "永久扭曲 (TC)", Tier.SSR, Action.WARP_PERM));
        add(new BuffPick(111, 0, "灵魂撕裂", Tier.SSR, Action.POTION));
        add(new BuffPick(123, 0, "灵魂燃烧", Tier.SSR, Action.POTION));
        add(new BuffPick(20, 1, "凋零 II", Tier.SSR, Action.POTION));
        add(new BuffPick(0, 10, "扭曲 -10（减负）", Tier.SSR, Action.WARP_DOWN10));
        add(new BuffPick(45, 0, "吸收魔法", Tier.SSR, Action.POTION));
        add(new BuffPick(74, 0, "反射箭矢", Tier.SSR, Action.POTION));
        add(new BuffPick(0, 0, "火石粉 ×1", Tier.S, Action.ITEM));
        add(new BuffPick(36, 0, "扭曲守护 (TC)", Tier.S, Action.POTION));
        add(new BuffPick(102, 0, "弹射物保护", Tier.S, Action.POTION));
        add(new BuffPick(2, 127, "缓慢 128 级", Tier.S, Action.POTION));
        add(new BuffPick(92, 0, "清醒梦魇", Tier.S, Action.POTION));
        add(new BuffPick(29, 0, "腐化污染 (TC)", Tier.A, Action.POTION));
        add(new BuffPick(39, 0, "惧日 (TC)", Tier.A, Action.POTION));
        add(new BuffPick(100, 0, "溺水 (血魔法)", Tier.A, Action.POTION));
        add(new BuffPick(64, 0, "疯狂", Tier.A, Action.POTION));
        add(new BuffPick(0, 0, "清除全部效果", Tier.A, Action.CLEAR));
        add(new BuffPick(40, 0, "奥妙 (TC)", Tier.A, Action.POTION));
        add(new BuffPick(57, 0, "无痛", Tier.A, Action.POTION));
        add(new BuffPick(24, 2, "辐射 III", Tier.B, Action.POTION));
        add(new BuffPick(52, 0, "疾病 (Witchery)", Tier.B, Action.POTION));
        add(new BuffPick(121, 0, "流血 (血矛)", Tier.B, Action.POTION));
        add(new BuffPick(30, 0, "灵气枯竭 (TC)", Tier.B, Action.POTION));
        add(new BuffPick(31, 0, "传染性灵气枯竭 (TC)", Tier.B, Action.POTION));
        add(new BuffPick(110, 0, "位面束缚", Tier.B, Action.POTION));
        add(new BuffPick(0, 99, "粘性扭曲 (TC)", Tier.B, Action.WARP_STICKY));
        add(new BuffPick(54, 0, "末影抑制", Tier.B, Action.POTION));
        add(new BuffPick(95, 0, "藤蔓缠身", Tier.B, Action.POTION));
        add(new BuffPick(78, 0, "下沉", Tier.B, Action.POTION));
        add(new BuffPick(93, 0, "乌头", Tier.B, Action.POTION));
        add(new BuffPick(35, 0, "异常饥饿 (TC)", Tier.B, Action.POTION));
        add(new BuffPick(4, 2, "挖掘疲劳 III", Tier.B, Action.POTION));
        add(new BuffPick(15, 0, "失明", Tier.B, Action.POTION));
        add(new BuffPick(98, 0, "羽落 II", Tier.B, Action.POTION));
        add(new BuffPick(60, 0, "防毒面具", Tier.B, Action.POTION));
        add(new BuffPick(0, 0, "天降雷劈", Tier.C, Action.LIGHTNING));
        add(new BuffPick(17, 2, "饥饿 III", Tier.C, Action.POTION));
        add(new BuffPick(18, 2, "虚弱 III", Tier.C, Action.POTION));
        add(new BuffPick(19, 1, "中毒 II", Tier.C, Action.POTION));
        add(new BuffPick(25, 0, "麻痹 (BOP)", Tier.C, Action.POTION));
        add(new BuffPick(70, 0, "麻痹 (Witchery)", Tier.C, Action.POTION));
        add(new BuffPick(58, 0, "漂浮", Tier.C, Action.POTION));
        add(new BuffPick(50, 0, "冰冷", Tier.C, Action.POTION));
        add(new BuffPick(103, 0, "抑制 (血魔法)", Tier.C, Action.POTION));
        add(new BuffPick(108, 0, "沉重之心 (血魔法)", Tier.C, Action.POTION));
        add(new BuffPick(113, 0, "失聪 (血魔法)", Tier.C, Action.POTION));
        add(new BuffPick(46, 0, "黑暗过敏 (Witchery)", Tier.C, Action.POTION));
        add(new BuffPick(47, 0, "阳光过敏 (Witchery)", Tier.C, Action.POTION));
        add(new BuffPick(48, 0, "吸引箭矢", Tier.C, Action.POTION));
        add(new BuffPick(91, 0, "易碎爆炸", Tier.C, Action.POTION));
        add(new BuffPick(0, 99, "临时扭曲 (TC)", Tier.C, Action.WARP_TEMP));
        add(new BuffPick(56, 0, "羽落", Tier.C, Action.POTION));
        add(new BuffPick(73, 0, "反射伤害", Tier.C, Action.POTION));
        add(new BuffPick(9, 0, "反胃", Tier.D, Action.POTION));
        add(new BuffPick(72, 0, "恶心", Tier.D, Action.POTION));
        add(new BuffPick(38, 0, "模糊视觉 (TC)", Tier.D, Action.POTION));
        add(new BuffPick(63, 0, "不合身", Tier.D, Action.POTION));
        add(new BuffPick(59, 0, "幸运挖矿", Tier.D, Action.POTION));
        add(new BuffPick(83, 0, "游泳", Tier.D, Action.POTION));
        add(new BuffPick(82, 0, "健壮肠胃", Tier.D, Action.POTION));
        add(new BuffPick(1, 0, "速度 I", Tier.D, Action.POTION));
        add(new BuffPick(69, 0, "过热", Tier.E, Action.POTION));
        add(new BuffPick(26, 0, "占据", Tier.E, Action.POTION));
        add(new BuffPick(55, 0, "奴役", Tier.E, Action.POTION));
    }

    private BuffPool() {
    }

    private static void add(BuffPick pick) {
        ALL.add(pick);
    }

    public static List<BuffPick> all() {
        return Collections.unmodifiableList(ALL);
    }

    public static List<BuffPick> forTier(Tier tier) {
        List<BuffPick> out = new ArrayList<BuffPick>();
        for (BuffPick pick : ALL) {
            if (pick.tier == tier) {
                out.add(pick);
            }
        }
        return out;
    }

    /** 大乐透奖池：SSR / S / A / B 四个高档。 */
    public static List<BuffPick> highTierPool() {
        List<BuffPick> out = new ArrayList<BuffPick>();
        for (BuffPick pick : ALL) {
            if (pick.tier == Tier.SSR || pick.tier == Tier.S || pick.tier == Tier.A || pick.tier == Tier.B) {
                out.add(pick);
            }
        }
        return out;
    }
}
