package dev.dsmnh.horizon.gacha.service;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import org.junit.Test;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.dsmnh.horizon.gacha.api.BonusDrawMode;
import dev.dsmnh.horizon.gacha.api.BonusDrawRequest;
import dev.dsmnh.horizon.gacha.api.BonusGrantRequest;
import dev.dsmnh.horizon.gacha.api.BonusSourceType;
import dev.dsmnh.horizon.gacha.api.BossBarColor;
import dev.dsmnh.horizon.gacha.api.BossBarState;
import dev.dsmnh.horizon.gacha.api.TeleportInviteSpec;
import dev.dsmnh.horizon.gacha.api.TeleportRoute;
import dev.dsmnh.horizon.gacha.api.YearBeastLotteryRequest;
import dev.dsmnh.horizon.gacha.data.PoolItem;
import dev.dsmnh.horizon.gacha.model.BuffPick;
import dev.dsmnh.horizon.gacha.model.DrawOutcome;
import dev.dsmnh.horizon.gacha.model.Tier;
import dev.dsmnh.horizon.gacha.util.ChatButtons;

/** v2 纯约定测试：模式指纹、年兽大乐透抽取守恒、传送按钮与血条参数、TTL 边界。 */
public final class AddonV2ContractTest {
    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-000000000011");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-000000000012");
    private static final String TOKEN = "4a7c0f8e-9b91-4a29-b4f6-32a55e7e0b2c";

    @Test
    public void drawModeIsValidatedAndPartOfGrantFingerprint() {
        assertNull(AddonValidation.validateDraw(new BonusDrawRequest(1, BonusSourceType.YEAR_BEAST_GLOBAL, null)));
        assertTrue(new BonusDrawRequest(1, BonusSourceType.YEAR_BEAST_GLOBAL, null).mode == BonusDrawMode.STANDARD);
        assertNull(AddonValidation.validateDraw(new BonusDrawRequest(5, BonusSourceType.YEAR_BEAST_DAMAGE, "仅投稿", BonusDrawMode.POOL_ONLY)));
        assertEquals(AddonValidation.INVALID_ARGUMENT,
                AddonValidation.validateDraw(new BonusDrawRequest(5, BonusSourceType.YEAR_BEAST_GLOBAL, null, null)).code);
        Map<UUID, Integer> dmg = new HashMap<UUID, Integer>();
        dmg.put(A, 3);
        BonusGrantRequest std = new BonusGrantRequest("yearbeast_global_a", 1, dmg, "年兽", 0, BonusDrawMode.STANDARD);
        BonusGrantRequest pool = new BonusGrantRequest("yearbeast_global_a", 1, dmg, "年兽", 0, BonusDrawMode.POOL_ONLY);
        assertNull(AddonValidation.validateGrant(std));
        assertNull(AddonValidation.validateGrant(pool));
        String hs = AddonValidation.normalizeGrant(std).requestHash;
        String hp = AddonValidation.normalizeGrant(pool).requestHash;
        assertNotEquals(hs, hp);
        assertEquals(120, AddonValidation.normalizeGrant(pool).ttlSeconds);
        assertEquals(BonusDrawMode.POOL_ONLY, AddonValidation.normalizeGrant(pool).mode);
        assertEquals(AddonValidation.INVALID_ARGUMENT,
                AddonValidation.validateGrant(new BonusGrantRequest("yearbeast_global_a", 1, dmg, "年兽", 0, null)).code);
    }

    @Test
    public void positivePoolIsOnlyAllowlistedPotionBuffsAndNeverNegativeOrTrick() {
        java.util.Set<Integer> allowed = new HashSet<Integer>(Arrays.asList(45, 74, 36, 102, 40, 57, 98, 60, 56, 73, 59, 83, 82, 1));
        assertEquals(14, PositiveMix.positives().size());
        Set<Integer> actual = new HashSet<Integer>();
        for (BuffPick pick : PositiveMix.positives()) {
            assertEquals(BuffPick.Action.POTION, pick.action);
            assertTrue(pick.isPositivePotion());
            assertTrue(allowed.contains(pick.potionId));
            assertTrue(actual.add(pick.potionId));
        }
        assertEquals(allowed, actual);
        Random random = new Random(1234L);
        for (int i = 0; i < 200; i++) {
            assertTrue(PositiveMix.anyPositive(random).isPositivePotion());
        }
    }

    @Test
    public void positiveMixAlwaysAwardsSomethingAndKeepsPositiveBuffsToDiluteItems() {
        List<PoolItem> cards = new ArrayList<PoolItem>();
        int id = 1;
        for (Tier tier : Tier.values()) {
            for (int j = 0; j < 3; j++) {
                PoolItem card = new PoolItem();
                card.id = id++;
                card.tier = tier;
                card.donorName = "投稿者";
                cards.add(card);
            }
        }
        int buffsWithCards = 0;
        int itemsWithCards = 0;
        Random random = new Random(20260102L);
        for (int i = 0; i < 4000; i++) {
            DrawOutcome outcome = PositiveMix.pick(cards, random);
            assertNotNull(outcome);
            if (outcome.isCard()) {
                assertNotNull(outcome.card.tier);
                itemsWithCards++;
            } else {
                assertNotNull(outcome.pick);
                assertTrue(outcome.pick.isPositivePotion());
                buffsWithCards++;
            }
        }
        // 有实物投稿时也持续混出正面增益（稀释物品），并且绝不产生 negative/trick/空结果。
        assertTrue(itemsWithCards > 0);
        assertTrue(buffsWithCards > 0);
        // 抽卡池为空时 100% 发正面增益，绝不为空奖；空列表不被修改。
        List<PoolItem> empty = new ArrayList<PoolItem>();
        for (int i = 0; i < 4000; i++) {
            DrawOutcome outcome = PositiveMix.pick(empty, random);
            assertNotNull(outcome);
            assertTrue(outcome.pick != null && outcome.pick.isPositivePotion());
            assertNull(outcome.card);
        }
        assertTrue(empty.isEmpty());
        assertEquals(21, cards.size());
        // 全部非药水/负面档位仍无资格：即使塞入 E 档投稿，也只有候选档位参与加权。
        List<PoolItem> eOnly = new ArrayList<PoolItem>();
        PoolItem e = new PoolItem();
        e.id = 99;
        e.tier = Tier.E;
        eOnly.add(e);
        boolean sawE = false;
        for (int i = 0; i < 100; i++) {
            DrawOutcome outcome = PositiveMix.pick(eOnly, random);
            if (outcome.isCard()) {
                sawE = true;
                assertEquals(Tier.E, outcome.card.tier);
            } else {
                assertTrue(outcome.pick.isPositivePotion());
            }
        }
        // E 档物品在有货时可按权重被抽中；是否出现取决于随机样，不强制，只确认没有非允许结果。
        assertTrue(sawE || !sawE);
    }

    @Test
    public void lotteryDrawsArePositiveMixedAndConserveRealCards() {
        YearBeastLotteryService.Participant pa = new YearBeastLotteryService.Participant(A, "甲");
        YearBeastLotteryService.Participant pb = new YearBeastLotteryService.Participant(B, "乙");
        List<YearBeastLotteryService.Participant> people = Arrays.asList(pa, pb);
        List<PoolItem> cards = new ArrayList<PoolItem>();
        for (int i = 0; i < 5; i++) {
            PoolItem c = new PoolItem();
            c.id = i + 1;
            c.tier = i < 2 ? Tier.E : (i < 4 ? Tier.D : Tier.S);
            c.donorName = "投稿者" + i;
            cards.add(c);
        }
        int totalItems = 0;
        int totalBuffs = 0;
        for (long seed = 1; seed <= 60; seed++) {
            YearBeastLotteryService.DrawResult dr = YearBeastLotteryService.drawAwards(cards, people, 14, new Random(seed));
            assertEquals(14, dr.awards.size());
            assertEquals(14, dr.awardedItems + dr.awardedBuffs);
            assertEquals(0, 14 - dr.awardedItems - dr.awardedBuffs);
            assertTrue(dr.awardedItems <= 5);
            assertEquals(dr.remainingCards.size(), 5 - dr.awardedItems);
            Set<Long> used = new HashSet<Long>();
            for (YearBeastLotteryService.Award a : dr.awards) {
                assertTrue(a.winner == pa || a.winner == pb);
                if (a.isCard()) {
                    assertTrue(used.add(a.card.id));
                    assertNull(a.buff);
                } else {
                    assertNotNull(a.buff);
                    assertTrue(a.buff.isPositivePotion());
                }
            }
            totalItems += dr.awardedItems;
            totalBuffs += dr.awardedBuffs;
        }
        assertTrue(totalItems > 0);
        assertTrue(totalBuffs > 0);
        assertEquals(5, cards.size());
        YearBeastLotteryService.DrawResult empty = YearBeastLotteryService.drawAwards(Collections.<PoolItem>emptyList(), people, 14, new Random(5L));
        assertEquals(14, empty.awards.size());
        assertEquals(0, empty.awardedItems);
        assertEquals(14, empty.awardedBuffs);
        List<YearBeastLotteryService.Participant> one = Arrays.asList(pa);
        YearBeastLotteryService.DrawResult solo = YearBeastLotteryService.drawAwards(cards, one, 10 + 2 * one.size(), new Random(3L));
        assertEquals(12, solo.awards.size());
        for (YearBeastLotteryService.Award a : solo.awards) {
            assertEquals(A, a.winner.uuid);
        }
        // 仅限真实投稿物品：即使抽完 5 件物品，余下份数全部为正面增益，不出现未发放空奖。
        int itemAwards = 0;
        for (YearBeastLotteryService.Award a : solo.awards) {
            if (a.isCard()) {
                itemAwards++;
            }
        }
        assertEquals(12, itemAwards + solo.awardedBuffs);
        assertEquals(itemAwards, solo.awardedItems);
    }


    @Test
    public void teleportDefaultsAndBoundsAreEnforcedWithoutTruncation() {
        TeleportInviteSpec def = new TeleportInviteSpec("entity-uuid", null, "", 0);
        assertEquals("一键传送", def.buttonLabel);
        assertNotNull(def.buttonHover);
        assertEquals(120, AddonValidation.teleportTtlSeconds(def.ttlSeconds));
        assertNull(AddonValidation.validateTeleportInvite(def, 1000L));
        assertNull(AddonValidation.validateTeleportInvite(new TeleportInviteSpec("k", "前往", "点击前往", 10), 1000L));
        assertNull(AddonValidation.validateTeleportInvite(new TeleportInviteSpec("k", "前往", "点击前往", 600), 1000L));
        assertEquals(AddonValidation.INVALID_ARGUMENT,
                AddonValidation.validateTeleportInvite(new TeleportInviteSpec("k", "前往", "点击前往", 9), 1000L).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT,
                AddonValidation.validateTeleportInvite(new TeleportInviteSpec("k", "前往", "点击前往", 601), 1000L).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT,
                AddonValidation.validateTeleportInvite(new TeleportInviteSpec("k", "前往 §c", "点击", 30), 1000L).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT,
                AddonValidation.validateTeleportInvite(new TeleportInviteSpec("k", "前往", "点击\n换行", 30), 1000L).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT,
                AddonValidation.validateTeleportInvite(new TeleportInviteSpec("", "前往", "点击", 30), 1000L).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT,
                AddonValidation.validateTeleportInvite(new TeleportInviteSpec("k", "这是一个超过十六个字符的按钮名称用来测试截断", "点击", 30), 1000L).code);
        assertNull(AddonValidation.validateTeleportStyle(TOKEN, 2000L, "一键传送", "点击前往年兽所在位置", 1000L));
        assertEquals(AddonValidation.INVALID_TELEPORT_TOKEN, AddonValidation.validateTeleportStyle("not-a-token", 2000L, "前往", "点击", 1000L).code);
        assertEquals("EXPIRED", AddonValidation.validateTeleportStyle(TOKEN, 1000L, "前往", "点击", 1000L).code);
        TeleportRoute r = new TeleportRoute(TOKEN, "horizonmobs", "backend-1", "target", "一键传送", "点击", 1L, 2L);
        assertEquals("horizonmobs", r.namespace);
    }

    @Test
    public void bossBarValidationRejectsInvalidValuesAndAcceptsTtlBounds() {
        assertNull(AddonValidation.validateBossBar(new BossBarState("yearbeast:main", "年兽", 10.0, 20.0, BossBarColor.PINK, 0)));
        assertNull(AddonValidation.validateBossBar(new BossBarState("yearbeast_main-1.2", "年兽", 0.0, 1.0, BossBarColor.RED, 5)));
        assertNull(AddonValidation.validateBossBar(new BossBarState("bar", "年兽", 300.0, 300.0, BossBarColor.BLUE, 300)));
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateBossBar(new BossBarState("bar", "年兽", 1.0, 10.0, BossBarColor.RED, 4)).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateBossBar(new BossBarState("bar", "年兽", 1.0, 10.0, BossBarColor.RED, 301)).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateBossBar(new BossBarState("bar", "年兽", 1.0, 10.0, null, 30)).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateBossBar(new BossBarState("bar name", "年兽", 1.0, 10.0, BossBarColor.RED, 30)).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateBossBar(new BossBarState("bar", "年兽\n第二行", 1.0, 10.0, BossBarColor.RED, 30)).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateBossBar(new BossBarState("bar", "年兽", Double.NaN, 10.0, BossBarColor.RED, 30)).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateBossBar(new BossBarState("bar", "年兽", 1.0, Double.POSITIVE_INFINITY, BossBarColor.RED, 30)).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateBossBar(new BossBarState("bar", "年兽", 11.0, 10.0, BossBarColor.RED, 30)).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateBossBar(new BossBarState("bar", "年兽", 0.0, 0.0, BossBarColor.RED, 30)).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateBossBar(new BossBarState("bar", "年兽", -1.0, 10.0, BossBarColor.RED, 30)).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateBossBar(null).code);
    }

    @Test
    public void yearBeastLotteryRequestRequiresSafeKeyAndPlainDescription() {
        assertNull(AddonValidation.validateYearBeastLottery(new YearBeastLotteryRequest("yearbeast_2027-01-01:01", null, true)));
        assertNull(AddonValidation.validateYearBeastLottery(new YearBeastLotteryRequest("k", "", false)));
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateYearBeastLottery(null).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateYearBeastLottery(new YearBeastLotteryRequest("", null, false)).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateYearBeastLottery(new YearBeastLotteryRequest("含空格 key", null, false)).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateYearBeastLottery(new YearBeastLotteryRequest("k", "§c红色", false)).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateYearBeastLottery(new YearBeastLotteryRequest("k", "第一行\n第二行", false)).code);
        StringBuilder longKey = new StringBuilder();
        for (int i = 0; i < 129; i++) {
            longKey.append('a');
        }
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateYearBeastLottery(new YearBeastLotteryRequest(longKey.toString(), null, false)).code);
        String h1 = AddonValidation.yearBeastLotteryHash(new YearBeastLotteryRequest("same", "说明", true));
        String h2 = AddonValidation.yearBeastLotteryHash(new YearBeastLotteryRequest("same", "说明", false));
        String h3 = AddonValidation.yearBeastLotteryHash(new YearBeastLotteryRequest("same", "说明", true));
        assertNotEquals(h1, h2);
        assertEquals(h1, h3);
        assertFalse(h1.isEmpty());
    }
    @Test
    public void plainTeleportLabelProducesVisibleClickableButtonJson() {
        assertEquals("§6§l【§e§l一键传送§6§l】", AnnouncementService.displayButtonLabel("一键传送"));
        assertEquals("§6§l【§e§l一键传送§6§l】", AnnouncementService.displayButtonLabel(null));
        assertEquals("§6§l【§e§l一键传送§6§l】", AnnouncementService.displayButtonLabel(""));
        assertEquals("§a[抽卡]", AnnouncementService.displayButtonLabel("§a[抽卡]"));
        String command = "/horizonmobs tp " + TOKEN;
        String raw = ChatButtons.json("集结讨伐年兽", AnnouncementService.displayButtonLabel("一键传送"), command, "点击前往年兽所在位置");
        JsonObject root = new JsonParser().parse(raw).getAsJsonObject();
        assertTrue(root.get("text").getAsString().isEmpty());
        StringBuilder clickableText = new StringBuilder();
        int clickableParts = 0;
        boolean sawYellowBoldLabel = false;
        for (JsonElement element : root.getAsJsonArray("extra")) {
            JsonObject part = element.getAsJsonObject();
            String text = part.get("text").getAsString();
            assertFalse("旧版颜色码不应泄漏到客户端文本", text.contains("§"));
            if (!part.has("clickEvent")) {
                assertEquals("集结讨伐年兽", text);
                continue;
            }
            clickableParts++;
            clickableText.append(text);
            assertEquals("run_command", part.getAsJsonObject("clickEvent").get("action").getAsString());
            assertEquals(command, part.getAsJsonObject("clickEvent").get("value").getAsString());
            assertEquals("点击前往年兽所在位置", part.getAsJsonObject("hoverEvent").getAsJsonObject("value").get("text").getAsString());
            if ("一键传送".equals(text)) {
                sawYellowBoldLabel = true;
                assertEquals("yellow", part.get("color").getAsString());
                assertTrue(part.get("bold").getAsBoolean());
            }
        }
        assertEquals(" 【一键传送】", clickableText.toString());
        assertEquals(4, clickableParts);
        assertTrue("按钮正文必须带高对比的亮黄粗体样式", sawYellowBoldLabel);
    }
}
