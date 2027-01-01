package dev.dsmnh.horizon.gacha.service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.bukkit.ChatColor;
import org.bukkit.entity.Player;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.api.BonusDrawRequest;
import dev.dsmnh.horizon.gacha.api.BonusDrawMode;
import dev.dsmnh.horizon.gacha.api.BonusDrawResult;
import dev.dsmnh.horizon.gacha.api.BonusSourceType;
import dev.dsmnh.horizon.gacha.api.DrawOutcomeKind;
import dev.dsmnh.horizon.gacha.api.DrawReceipt;
import dev.dsmnh.horizon.gacha.data.PoolItem;
import dev.dsmnh.horizon.gacha.model.BuffPick;
import dev.dsmnh.horizon.gacha.model.DrawOutcome;

/** 附属直接赠抽与群组逐次赠抽的共用执行器；每次抽取独立回执，异常不抛出 API。 */
public final class AddonDrawService {
    private final HorizonGachaPlugin plugin;

    public AddonDrawService(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
    }

    public BonusDrawResult grantDirect(String namespace, Player target, BonusDrawRequest request) {
        AddonValidation.Problem problem = AddonValidation.validateDraw(request);
        if (problem != null) {
            return BonusDrawResult.rejected(problem.code, problem.message);
        }
        if (target == null || !target.isOnline()) {
            return BonusDrawResult.rejected(AddonValidation.TARGET_OFFLINE, "目标玩家不存在或已离线");
        }
        String grantId = UUID.randomUUID().toString();
        String description = AddonValidation.normalizeDescription(request.description);
        List<DrawReceipt> receipts = new ArrayList<DrawReceipt>();
        int delivered = 0;
        int failed = 0;
        for (int i = 1; i <= request.count; i++) {
            DrawReceipt receipt = grantOne(namespace, i, request.count, request.sourceType, description, null, grantId, target, request.mode);
            receipts.add(receipt);
            if (receipt.delivered) {
                delivered++;
            } else {
                failed++;
            }
        }
        return new BonusDrawResult(true, null, null, request.count, delivered, failed, receipts);
    }

    /** 群组任务执行器在主线程逐次调用。 */
    public DrawReceipt grantOne(String namespace, int index, int requested, BonusSourceType sourceType, String description,
            String jobId, String grantId, Player target) {
        return grantOne(namespace, index, requested, sourceType, description, jobId, grantId, target, BonusDrawMode.STANDARD);
    }

    /** mode=POOL_ONLY 时仅选择抽卡池投稿物品；空池明确失败，绝不生成 buff。 */
    public DrawReceipt grantOne(String namespace, int index, int requested, BonusSourceType sourceType, String description,
            String jobId, String grantId, Player target, BonusDrawMode mode) {
        long now = System.currentTimeMillis();
        if (target == null || !target.isOnline()) {
            return new DrawReceipt(index, sourceType, false, null, null, null, false, false,
                    AddonValidation.TARGET_OFFLINE, "目标玩家不存在或已离线", now);
        }
        BonusDrawMode effectiveMode = mode == null ? BonusDrawMode.STANDARD : mode;
        DrawOutcome planned;
        try {
            planned = effectiveMode == BonusDrawMode.POOL_ONLY ? plugin.getGacha().randomPoolOnlyOutcome()
                    : (effectiveMode == BonusDrawMode.POSITIVE_MIX ? plugin.getGacha().randomPositiveMixOutcome()
                            : plugin.getGacha().randomOutcome());
            if (effectiveMode == BonusDrawMode.POOL_ONLY && planned == null) {
                return new DrawReceipt(index, sourceType, false, null, null, null, false, false,
                        AddonValidation.POOL_EMPTY, "抽卡池暂无投稿物品，未发放奖励", System.currentTimeMillis());
            }
        } catch (Throwable t) {
            plugin.getLogger().severe("附属赠抽第 " + index + " 次随机抽取异常: " + t);
            return new DrawReceipt(index, sourceType, false, null, null, null, false, false,
                    AddonValidation.INTERNAL_ERROR, "随机抽取异常: " + t, System.currentTimeMillis());
        }
        String receiptId = UUID.randomUUID().toString();
        try {
            GachaService.AddonGrantContext ctx = new GachaService.AddonGrantContext(namespace == null ? "" : namespace, grantId, receiptId,
                    sourceType, jobId, index, requested, description, effectiveMode);
            GachaService.AddonGrantExecution execution = plugin.getGacha().grantAddonDraw(target, planned, ctx);
            return toReceipt(index, sourceType, planned, execution);
        } catch (Throwable t) {
            plugin.getLogger().severe("附属赠抽第 " + index + " 次发放异常: " + t);
            return receiptFromPlanned(index, sourceType, planned, false, false, AddonValidation.INTERNAL_ERROR,
                    "发放异常: " + t, System.currentTimeMillis());
        }
    }

    private DrawReceipt toReceipt(int index, BonusSourceType sourceType, DrawOutcome planned, GachaService.AddonGrantExecution execution) {
        boolean poolFailure = AddonValidation.POOL_EMPTY.equals(execution.errorCode)
                || AddonValidation.POOL_CARD_UNAVAILABLE.equals(execution.errorCode);
        DrawOutcome actual = execution.actualOutcome != null ? execution.actualOutcome : (poolFailure ? null : planned);
        return receiptFromPlanned(index, sourceType, actual, execution.delivered, execution.fallback,
                execution.errorCode, execution.errorMessage, execution.completedAt);
    }

    private DrawReceipt receiptFromPlanned(int index, BonusSourceType sourceType, DrawOutcome outcome,
            boolean delivered, boolean fallback, String errorCode, String errorMessage, long completedAt) {
        DrawOutcomeKind kind = null;
        String tier = null;
        String displayName = null;
        boolean submissionItem = false;
        if (outcome != null) {
            if (outcome.isCard()) {
                PoolItem card = outcome.card;
                kind = DrawOutcomeKind.ITEM;
                tier = card.tier == null ? null : card.tier.name();
                displayName = plain(card.describe());
                // 只有真正完成领用与投放才算领走投稿；领用/投放失败的回执不得标记已领走。
                submissionItem = delivered;
            } else if (outcome.pick != null) {
                BuffPick pick = outcome.pick;
                kind = DrawOutcomeKind.BUFF;
                tier = pick.tier == null ? null : pick.tier.name();
                displayName = plain(pick.name);
            }
        }
        return new DrawReceipt(index, sourceType, delivered, kind, tier, displayName, submissionItem, fallback,
                errorCode, errorMessage, completedAt);
    }

    private static String plain(String text) {
        if (text == null) {
            return "";
        }
        String clean = ChatColor.stripColor(text);
        return clean == null ? "" : clean;
    }
}
