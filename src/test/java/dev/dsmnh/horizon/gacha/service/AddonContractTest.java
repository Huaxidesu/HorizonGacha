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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.Test;

import dev.dsmnh.horizon.gacha.api.Announcement;
import dev.dsmnh.horizon.gacha.api.BonusDrawRequest;
import dev.dsmnh.horizon.gacha.api.BonusGrantRequest;
import dev.dsmnh.horizon.gacha.api.BonusSourceType;
import dev.dsmnh.horizon.gacha.api.DrawOutcomeKind;
import dev.dsmnh.horizon.gacha.api.DrawReceipt;
import dev.dsmnh.horizon.gacha.api.JobState;
import dev.dsmnh.horizon.gacha.api.ShareStatus;
import dev.dsmnh.horizon.gacha.api.TargetState;

/** 附属接口的纯约定测试：参数不截断、规范化指纹、公告纯文本、份额与任务状态派生、回执 JSON。 */
public final class AddonContractTest {
    private static final UUID A = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID B = UUID.fromString("00000000-0000-0000-0000-000000000002");
    private static final UUID C = UUID.fromString("00000000-0000-0000-0000-000000000003");

    private static Map<UUID, Integer> damage(Object... pairs) {
        Map<UUID, Integer> m = new HashMap<UUID, Integer>();
        for (int i = 0; i < pairs.length; i += 2) {
            m.put((UUID) pairs[i], (Integer) pairs[i + 1]);
        }
        return m;
    }

    @Test
    public void drawBoundsAreRejectedNotTruncated() {
        assertNull(AddonValidation.validateDraw(new BonusDrawRequest(1, BonusSourceType.YEAR_BEAST_GLOBAL, null)));
        assertNull(AddonValidation.validateDraw(new BonusDrawRequest(100, BonusSourceType.YEAR_BEAST_DAMAGE, "年兽奖励")));
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateDraw(new BonusDrawRequest(0, BonusSourceType.YEAR_BEAST_GLOBAL, null)).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateDraw(new BonusDrawRequest(101, BonusSourceType.YEAR_BEAST_GLOBAL, null)).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateDraw(new BonusDrawRequest(3, null, null)).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateDraw(null).code);
    }

    @Test
    public void descriptionsAndAnnouncementsRejectFormattingOrControlCharacters() {
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateDraw(new BonusDrawRequest(1, BonusSourceType.YEAR_BEAST_GLOBAL, "a\ncombo")).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateDraw(new BonusDrawRequest(1, BonusSourceType.YEAR_BEAST_GLOBAL, "\u00a7c红包")).code);
        assertNull(AddonValidation.validateAnnouncement(new Announcement("年兽来袭", Arrays.asList("第一行", "第二行"), true)));
        assertNotNull(AddonValidation.validateAnnouncement(new Announcement(null, Collections.<String>emptyList(), false)));
        assertNotNull(AddonValidation.validateAnnouncement(new Announcement(null, Arrays.asList("ok", ""), false)));
        assertNotNull(AddonValidation.validateAnnouncement(new Announcement(null, Arrays.asList("含\u00a7红色"), false)));
        assertNotNull(AddonValidation.validateAnnouncement(new Announcement(null, Arrays.asList("含\t制表"), false)));
        StringBuilder longTitle = new StringBuilder();
        for (int i = 0; i < 65; i++) longTitle.append('x');
        assertNotNull(AddonValidation.validateAnnouncement(new Announcement(longTitle.toString(), Arrays.asList("body"), false)));
        StringBuilder many = new StringBuilder();
        for (int i = 0; i < 257; i++) many.append('x');
        assertNotNull(AddonValidation.validateAnnouncement(new Announcement(null, Arrays.asList(many.toString()), false)));
    }

    @Test
    public void namespaceAndDisplayNameAreStrict() {
        assertTrue(AddonValidation.validNamespace("horizonmobs"));
        assertTrue(AddonValidation.validNamespace("a1_b"));
        assertFalse(AddonValidation.validNamespace("HorizonMobs"));
        assertFalse(AddonValidation.validNamespace("a"));
        assertFalse(AddonValidation.validNamespace("1abc"));
        assertFalse(AddonValidation.validNamespace("ab-c"));
        assertNull(AddonValidation.displayNameProblem(null));
        assertNull(AddonValidation.displayNameProblem(""));
        assertNull(AddonValidation.displayNameProblem("年兽联动"));
        assertNotNull(AddonValidation.displayNameProblem("\u00a7c坏名字"));
        StringBuilder s = new StringBuilder();
        for (int i = 0; i < 33; i++) s.append('x');
        assertNotNull(AddonValidation.displayNameProblem(s.toString()));
    }

    @Test
    public void grantValidationAndCanonicalFingerprint() {
        assertNull(AddonValidation.validateGrant(new BonusGrantRequest("k1", 1, null, null, 0)));
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateGrant(new BonusGrantRequest("bad key", 1, null, null, 0)).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateGrant(new BonusGrantRequest("k", 101, null, null, 0)).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateGrant(new BonusGrantRequest("k", 1, null, null, 5)).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateGrant(new BonusGrantRequest("k", 1, null, null, 601)).code);
        assertEquals(AddonValidation.EMPTY_REQUEST, AddonValidation.validateGrant(new BonusGrantRequest("k", 0, damage(A, 0, B, -2), null, 60)).code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.validateGrant(new BonusGrantRequest("k", 0, damage(A, 101), null, 60)).code);
        AddonValidation.NormalizedGrant n1 = AddonValidation.normalizeGrant(new BonusGrantRequest("k", 2, damage(B, 3, A, 4, C, 0), "说明", 0));
        AddonValidation.NormalizedGrant n2 = AddonValidation.normalizeGrant(new BonusGrantRequest("k", 2, damage(A, 4, B, 3), "说明", 120));
        assertEquals(120, n1.ttlSeconds);
        assertEquals(1, n1.ignoredNonPositive);
        assertEquals(n1.requestHash, n2.requestHash);
        assertEquals(n1.damagePositive.size(), 2);
        assertEquals(Integer.valueOf(4), n1.damagePositive.get(A));
        assertNull(AddonValidation.normalizeGrant(new BonusGrantRequest("k", 2, null, "", 120)).description);
        AddonValidation.NormalizedGrant n3 = AddonValidation.normalizeGrant(new BonusGrantRequest("k", 3, damage(A, 4, B, 3), "说明", 120));
        assertNotEquals(n1.requestHash, n3.requestHash);
        AddonValidation.NormalizedGrant n4 = AddonValidation.normalizeGrant(new BonusGrantRequest("k", 2, damage(A, 4, B, 5), "说明", 120));
        assertNotEquals(n1.requestHash, n4.requestHash);
        AddonValidation.NormalizedGrant n5 = AddonValidation.normalizeGrant(new BonusGrantRequest("k", 2, damage(A, 4, B, 3), "改动", 120));
        assertNotEquals(n1.requestHash, n5.requestHash);
        AddonValidation.NormalizedGrant n6 = AddonValidation.normalizeGrant(new BonusGrantRequest("k", 2, damage(A, 4, B, 3), "说明", 60));
        assertNotEquals(n1.requestHash, n6.requestHash);
    }

    @Test
    public void requestDefensivelyCopiesDamageMap() {
        Map<UUID, Integer> input = damage(A, 2);
        BonusGrantRequest request = new BonusGrantRequest("k", 1, input, null, 120);
        input.put(B, 9);
        assertFalse(request.damageBonusByUuid.containsKey(B));
    }

    @Test
    public void packetTemplatesRejectNullEmptyAndNullItemsWithNullTemplates() {
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.checkPacketTemplates(null).problem.code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.checkPacketTemplates(new dev.dsmnh.horizon.gacha.api.RestrictedPacketRequest(Collections.<UUID>emptyList(), Collections.<org.bukkit.inventory.ItemStack>emptyList(), true, "")).problem.code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.checkPacketTemplates(new dev.dsmnh.horizon.gacha.api.RestrictedPacketRequest(Collections.<UUID>emptyList(), null, true, "")).problem.code);
        assertEquals(AddonValidation.INVALID_ARGUMENT, AddonValidation.checkPacketTemplates(new dev.dsmnh.horizon.gacha.api.RestrictedPacketRequest(Collections.<UUID>emptyList(), Collections.<org.bukkit.inventory.ItemStack>emptyList(), true, "\u00a7c红")).problem.code);
    }

    @Test
    public void shareClassificationKeepsUnitsAndFailureAccounting() {
        assertEquals(ShareStatus.NO_SHARE, AddonValidation.classifyShare(0, 0, 0, 0));
        assertEquals(ShareStatus.DELIVERED, AddonValidation.classifyShare(5, 5, 0, 0));
        assertEquals(ShareStatus.DROPPED, AddonValidation.classifyShare(5, 4, 1, 0));
        assertEquals(ShareStatus.PARTIAL, AddonValidation.classifyShare(5, 2, 2, 1));
        assertEquals(ShareStatus.FAILED, AddonValidation.classifyShare(5, 0, 0, 5));
    }

    @Test
    public void jobStateDerivationFollowsProtocolPriority() {
        assertEquals(JobState.EMPTY, AddonValidation.deriveJobState(0, Collections.<TargetState>emptyList(), 0));
        assertEquals(JobState.NEEDS_REVIEW, AddonValidation.deriveJobState(2, Arrays.asList(TargetState.PENDING, TargetState.NEEDS_REVIEW), 0));
        assertEquals(JobState.OPEN, AddonValidation.deriveJobState(2, Arrays.asList(TargetState.PENDING, TargetState.DELIVERED), 1));
        assertEquals(JobState.NEEDS_REVIEW, AddonValidation.deriveJobState(2, Arrays.asList(TargetState.DELIVERED, TargetState.NEEDS_REVIEW), 5));
        assertEquals(JobState.OPEN, AddonValidation.deriveJobState(2, Arrays.asList(TargetState.DELIVERED, TargetState.PROCESSING), 3));
        assertEquals(JobState.COMPLETED, AddonValidation.deriveJobState(2, Arrays.asList(TargetState.DELIVERED, TargetState.DELIVERED), 4));
        assertEquals(JobState.PARTIAL, AddonValidation.deriveJobState(3, Arrays.asList(TargetState.DELIVERED, TargetState.FAILED, TargetState.EXPIRED), 2));
        assertEquals(JobState.EXPIRED, AddonValidation.deriveJobState(2, Arrays.asList(TargetState.EXPIRED, TargetState.EXPIRED), 0));
        assertEquals(JobState.FAILED, AddonValidation.deriveJobState(2, Arrays.asList(TargetState.FAILED, TargetState.EXPIRED), 0));
    }

    @Test
    public void receiptsSurviveDatabaseJsonRoundTrip() {
        List<DrawReceipt> receipts = new ArrayList<DrawReceipt>();
        receipts.add(new DrawReceipt(1, BonusSourceType.YEAR_BEAST_GLOBAL, true, DrawOutcomeKind.ITEM, "SSR", "压缩箱子", true, false, null, null, 1234L));
        receipts.add(new DrawReceipt(2, BonusSourceType.YEAR_BEAST_DAMAGE, true, DrawOutcomeKind.BUFF, "A", "治愈", false, true, null, null, 1235L));
        receipts.add(new DrawReceipt(3, BonusSourceType.YEAR_BEAST_DAMAGE, false, null, null, null, false, false, "TARGET_OFFLINE", "已离线", 1236L));
        String json = AddonJson.receiptsToJson(receipts);
        List<DrawReceipt> back = AddonJson.receiptsFromJson(json);
        assertEquals(3, back.size());
        assertEquals(DrawOutcomeKind.ITEM, back.get(0).outcomeKind);
        assertEquals("SSR", back.get(0).tier);
        assertTrue(back.get(0).submissionItem);
        assertEquals(BonusSourceType.YEAR_BEAST_DAMAGE, back.get(1).sourceType);
        assertTrue(back.get(1).fallback);
        assertFalse(back.get(2).delivered);
        assertEquals("TARGET_OFFLINE", back.get(2).errorCode);
        assertEquals(0, AddonJson.receiptsFromJson(null).size());
        assertEquals(0, AddonJson.receiptsFromJson("not-json").size());
    }
}
