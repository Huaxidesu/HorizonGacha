package dev.dsmnh.horizon.gacha.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

import dev.dsmnh.horizon.gacha.api.Announcement;
import dev.dsmnh.horizon.gacha.api.BossBarState;
import dev.dsmnh.horizon.gacha.api.TeleportInviteSpec;
import dev.dsmnh.horizon.gacha.api.YearBeastLotteryRequest;
import dev.dsmnh.horizon.gacha.api.BonusDrawMode;
import dev.dsmnh.horizon.gacha.api.BonusDrawRequest;
import dev.dsmnh.horizon.gacha.api.BonusGrantRequest;
import dev.dsmnh.horizon.gacha.api.RestrictedPacketRequest;
import dev.dsmnh.horizon.gacha.api.ShareStatus;
import dev.dsmnh.horizon.gacha.api.TargetState;

/** 附属 API 的无 Bukkit 依赖参数校验、请求规范化指纹与派生规则（供主线程校验和纯单元测试复用）。 */
public final class AddonValidation {

    public static final String NOT_PRIMARY_THREAD = "NOT_PRIMARY_THREAD";
    public static final String SESSION_CLOSED = "SESSION_CLOSED";
    public static final String INVALID_ARGUMENT = "INVALID_ARGUMENT";
    public static final String GROUP_INACTIVE = "GROUP_INACTIVE";
    public static final String DATABASE_UNAVAILABLE = "DATABASE_UNAVAILABLE";
    public static final String IDEMPOTENCY_CONFLICT = "IDEMPOTENCY_CONFLICT";
    public static final String TARGET_OFFLINE = "TARGET_OFFLINE";
    public static final String NO_RECIPIENTS = "NO_RECIPIENTS";
    public static final String EMPTY_REQUEST = "EMPTY_REQUEST";
    public static final String INTERNAL_ERROR = "INTERNAL_ERROR";
    public static final String POOL_EMPTY = "POOL_EMPTY";
    public static final String POOL_CARD_UNAVAILABLE = "POOL_CARD_UNAVAILABLE";
    public static final String NO_PARTICIPANTS = "NO_PARTICIPANTS";
    public static final String INVALID_TELEPORT_TOKEN = "INVALID_TELEPORT_TOKEN";
    public static final String BAR_NOT_OWNED = "BAR_NOT_OWNED";

    private static final Pattern NAMESPACE = Pattern.compile("[a-z][a-z0-9_]{1,31}");
    private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("[A-Za-z0-9_.:-]{1,128}");
    private static final Pattern BAR_ID = Pattern.compile("[A-Za-z0-9_.:-]{1,128}");

    private AddonValidation() {
    }

    /** 业务拒绝码和中文可读诊断。 */
    public static final class Problem {
        public final String code;
        public final String message;

        public Problem(String code, String message) {
            this.code = code;
            this.message = message;
        }
    }

    public static Problem problem(String code, String message) {
        return new Problem(code, message);
    }

    public static boolean validNamespace(String value) {
        return value != null && NAMESPACE.matcher(value).matches();
    }

    public static Problem displayNameProblem(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        if (value.length() > 32) {
            return problem(INVALID_ARGUMENT, "displayName 最长 32 字");
        }
        return plainTextProblem(value, 1, 32, "displayName");
    }

    /** 可选说明：null 或空串视为未提供；非空必须为不含控制字符、§、CR/LF 的纯文本且最长 max 字。 */
    public static String normalizeDescription(String value) {
        return value == null || value.isEmpty() ? null : value;
    }

    public static Problem plainTextProblem(String value, int min, int max, String field) {
        if (value == null) {
            return problem(INVALID_ARGUMENT, field + " 不能为空");
        }
        int len = value.length();
        if (len < min || len > max) {
            return problem(INVALID_ARGUMENT, field + " 长度必须在 " + min + ".." + max + " 字之间，实际为 " + len);
        }
        for (int i = 0; i < len; i++) {
            char ch = value.charAt(i);
            if (ch == '\u00a7') {
                return problem(INVALID_ARGUMENT, field + " 不允许包含 § 颜色码字符");
            }
            if (ch < 0x20 || ch == 0x7f) {
                return problem(INVALID_ARGUMENT, field + " 不允许包含换行或其他控制字符");
            }
        }
        return null;
    }

    public static Problem descriptionProblem(String value, int max) {
        String normalized = normalizeDescription(value);
        return normalized == null ? null : plainTextProblem(normalized, 1, max, "description");
    }

    public static Problem validateDraw(BonusDrawRequest request) {
        if (request == null) {
            return problem(INVALID_ARGUMENT, "赠抽请求不能为空");
        }
        if (request.sourceType == null) {
            return problem(INVALID_ARGUMENT, "sourceType 必填");
        }
        if (request.count < 1 || request.count > 100) {
            return problem(INVALID_ARGUMENT, "赠抽次数必须在 1..100 之间（不截断）：" + request.count);
        }
        if (request.mode == null) {
            return problem(INVALID_ARGUMENT, "mode 必填：STANDARD、POOL_ONLY 或 POSITIVE_MIX");
        }
        return descriptionProblem(request.description, 80);
    }

    /** 经过规范化的群组任务请求。 */
    public static final class NormalizedGrant {
        public final String idempotencyKey;
        public final int globalDraws;
        public final TreeMap<UUID, Integer> damagePositive;
        public final String description;
        public final int ttlSeconds;
        public final String requestHash;
        public final int ignoredNonPositive;
        public final BonusDrawMode mode;

        NormalizedGrant(String key, int globalDraws, TreeMap<UUID, Integer> damagePositive, String description,
                int ttlSeconds, String hash, int ignoredNonPositive, BonusDrawMode mode) {
            this.idempotencyKey = key; this.globalDraws = globalDraws; this.damagePositive = damagePositive;
            this.description = description; this.ttlSeconds = ttlSeconds; this.requestHash = hash;
            this.ignoredNonPositive = ignoredNonPositive;
            this.mode = mode;
        }
    }

    public static Problem validateGrant(BonusGrantRequest request) {
        if (request == null) {
            return problem(INVALID_ARGUMENT, "群组赠抽请求不能为空");
        }
        if (request.idempotencyKey == null || !IDEMPOTENCY_KEY.matcher(request.idempotencyKey).matches()) {
            return problem(INVALID_ARGUMENT, "idempotencyKey 必填且只允许 1..128 个 [A-Za-z0-9_.:-] 字符");
        }
        if (request.globalDraws < 0 || request.globalDraws > 100) {
            return problem(INVALID_ARGUMENT, "globalDraws 必须在 0..100 之间");
        }
        if (request.mode == null) {
            return problem(INVALID_ARGUMENT, "mode 必填：STANDARD、POOL_ONLY 或 POSITIVE_MIX");
        }
        if (request.ttlSeconds != 0 && (request.ttlSeconds < 10 || request.ttlSeconds > 600)) {
            return problem(INVALID_ARGUMENT, "ttlSeconds 只能为 0（默认 120）或 10..600 的显式值");
        }
        Problem desc = descriptionProblem(request.description, 80);
        if (desc != null) {
            return desc;
        }
        boolean positive = false;
        for (Map.Entry<UUID, Integer> entry : request.damageBonusByUuid.entrySet()) {
            if (entry.getKey() == null) {
                return problem(INVALID_ARGUMENT, "damageBonusByUuid 不允许 null UUID");
            }
            Integer value = entry.getValue();
            if (value != null && value.intValue() > 100) {
                return problem(INVALID_ARGUMENT, "damageBonusByUuid 单个玩家次数不能超过 100");
            }
            if (value != null && value.intValue() > 0) {
                positive = true;
            }
        }
        if (request.globalDraws == 0 && !positive) {
            return problem(EMPTY_REQUEST, "globalDraws 为 0 且没有正数的伤害赠抽候选");
        }
        return null;
    }

    public static NormalizedGrant normalizeGrant(BonusGrantRequest request) {
        TreeMap<UUID, Integer> positive = new TreeMap<UUID, Integer>();
        int ignoredNonPositive = 0;
        for (Map.Entry<UUID, Integer> entry : request.damageBonusByUuid.entrySet()) {
            Integer value = entry.getValue();
            if (value == null || value.intValue() <= 0) {
                ignoredNonPositive++;
            } else {
                positive.put(entry.getKey(), value);
            }
        }
        String desc = normalizeDescription(request.description);
        int ttl = request.ttlSeconds == 0 ? 120 : request.ttlSeconds;
        StringBuilder canonical = new StringBuilder();
        canonical.append("mode=").append(request.mode.name()).append("|global=").append(request.globalDraws).append("|ttl=").append(ttl).append("|desc=");
        if (desc == null) {
            canonical.append("-");
        } else {
            canonical.append(desc.length()).append(':').append(desc);
        }
        canonical.append("|damage=");
        for (Map.Entry<UUID, Integer> entry : positive.entrySet()) {
            canonical.append(entry.getKey().toString()).append('=').append(entry.getValue().intValue()).append(',');
        }
        return new NormalizedGrant(request.idempotencyKey, request.globalDraws, positive, desc, ttl,
                sha256(canonical.toString()), ignoredNonPositive, request.mode);
    }

    public static String sha256(String value) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(String.format("%02x", b & 0xff));
            }
            return sb.toString();
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 不可用", ex);
        }
    }

    public static Problem validateAnnouncement(Announcement announcement) {
        if (announcement == null) {
            return problem(INVALID_ARGUMENT, "公告不能为空");
        }
        if (announcement.title != null) {
            Problem title = plainTextProblem(announcement.title, 1, 64, "title");
            if (title != null) {
                return title;
            }
        }
        List<String> lines = announcement.lines;
        if (lines == null || lines.isEmpty() || lines.size() > 8) {
            return problem(INVALID_ARGUMENT, "lines 必须包含 1..8 行");
        }
        int total = 0;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            if (line == null || line.isEmpty()) {
                return problem(INVALID_ARGUMENT, "lines 不允许空行（第 " + (i + 1) + " 行）");
            }
            Problem p = plainTextProblem(line, 1, 256, "lines[" + i + "]");
            if (p != null) {
                return p;
            }
            total += line.length();
        }
        if (total > 1024) {
            return problem(INVALID_ARGUMENT, "lines 总长度不能超过 1024 字，实际为 " + total);
        }
        return null;
    }

    /** 校验受限红包模板并返回复制后的非空模板；失败时 problem 非空。 */
    public static final class PacketTemplateCheck {
        public final Problem problem;
        public final List<ItemStack> templates;
        public final int totalUnits;

        PacketTemplateCheck(Problem problem, List<ItemStack> templates, int totalUnits) {
            this.problem = problem; this.templates = templates; this.totalUnits = totalUnits;
        }
    }

    public static PacketTemplateCheck checkPacketTemplates(RestrictedPacketRequest request) {
        if (request == null) {
            return new PacketTemplateCheck(problem(INVALID_ARGUMENT, "受限红包请求不能为空"), null, 0);
        }
        Problem desc = descriptionProblem(request.description, 80);
        if (desc != null) {
            return new PacketTemplateCheck(desc, null, 0);
        }
        if (request.itemTemplates == null) {
            return new PacketTemplateCheck(problem(INVALID_ARGUMENT, "itemTemplates 不能为空"), null, 0);
        }
        List<ItemStack> templates = new ArrayList<ItemStack>();
        long total = 0;
        for (ItemStack source : request.itemTemplates) {
            if (source == null || source.getType() == Material.AIR) {
                continue;
            }
            if (source.getAmount() <= 0) {
                return new PacketTemplateCheck(problem(INVALID_ARGUMENT, "非空物品模板的数量必须大于 0"), null, 0);
            }
            ItemStack clone = source.clone();
            templates.add(clone);
            total += clone.getAmount();
        }
        if (templates.isEmpty()) {
            return new PacketTemplateCheck(problem(INVALID_ARGUMENT, "至少需要一个非空的物品模板"), null, 0);
        }
        if (templates.size() > 27) {
            return new PacketTemplateCheck(problem(INVALID_ARGUMENT, "非空物品模板最多 27 个，不截断：" + templates.size()), null, 0);
        }
        if (total <= 0 || total > Integer.MAX_VALUE) {
            return new PacketTemplateCheck(problem(INVALID_ARGUMENT, "物品总单位数必须在 1.." + Integer.MAX_VALUE + " 之间"), null, 0);
        }
        return new PacketTemplateCheck(null, Collections.unmodifiableList(templates), (int) total);
    }

    public static ShareStatus classifyShare(int allocated, int inventory, int dropped, int failed) {
        if (allocated <= 0) {
            return ShareStatus.NO_SHARE;
        }
        int sent = inventory + dropped;
        if (failed == 0) {
            return dropped > 0 ? ShareStatus.DROPPED : ShareStatus.DELIVERED;
        }
        if (sent > 0) {
            return ShareStatus.PARTIAL;
        }
        return ShareStatus.FAILED;
    }

    /** 仅用于作业汇总；targetCount==0 优先于空列表的全称推断。 */
    public static dev.dsmnh.horizon.gacha.api.JobState deriveJobState(int targetCount, List<TargetState> states, int deliveredDraws) {
        if (targetCount == 0) {
            return dev.dsmnh.horizon.gacha.api.JobState.EMPTY;
        }
        boolean pending = false;
        boolean needsReview = false;
        boolean allDelivered = true;
        boolean allExpired = true;
        for (TargetState state : states) {
            if (state == TargetState.NEEDS_REVIEW) {
                needsReview = true;
            }
            if (state == TargetState.PENDING || state == TargetState.PROCESSING) {
                pending = true;
            }
            if (state != TargetState.DELIVERED) {
                allDelivered = false;
            }
            if (state != TargetState.EXPIRED) {
                allExpired = false;
            }
        }
        if (needsReview) {
            return dev.dsmnh.horizon.gacha.api.JobState.NEEDS_REVIEW;
        }
        if (pending) {
            return dev.dsmnh.horizon.gacha.api.JobState.OPEN;
        }
        if (allDelivered) {
            return dev.dsmnh.horizon.gacha.api.JobState.COMPLETED;
        }
        if (deliveredDraws > 0) {
            return dev.dsmnh.horizon.gacha.api.JobState.PARTIAL;
        }
        if (allExpired) {
            return dev.dsmnh.horizon.gacha.api.JobState.EXPIRED;
        }
        return dev.dsmnh.horizon.gacha.api.JobState.FAILED;
    }

    /** 年兽大乐透请求：同一会话命名空间内按 idempotencyKey 幂等；空说明规范化为 null。 */
    public static Problem validateYearBeastLottery(YearBeastLotteryRequest request) {
        if (request == null) {
            return problem(INVALID_ARGUMENT, "年兽大乐透请求不能为空");
        }
        if (request.idempotencyKey == null || !IDEMPOTENCY_KEY.matcher(request.idempotencyKey).matches()) {
            return problem(INVALID_ARGUMENT, "idempotencyKey 必须为 1..128 位字母数字或 _ . : -");
        }
        return descriptionProblem(request.description, 80);
    }

    public static String yearBeastLotteryHash(YearBeastLotteryRequest request) {
        String desc = normalizeDescription(request.description);
        return sha256("yearbeast-lottery-v1|namespace=" + "|desc=" + (desc == null ? "" : desc) + "|announce=" + request.announce);
    }

    /** 校验发布请求中调用方可控的字段；返回 null 表示合法。 */
    public static Problem validateTeleportInvite(TeleportInviteSpec spec, long now) {
        if (spec == null) {
            return problem(INVALID_ARGUMENT, "TeleportInviteSpec 不能为空");
        }
        Problem target = plainTextProblem(spec.targetKey, 1, 128, "targetKey");
        if (target != null) {
            return target;
        }
        Problem style = validateTeleportStyle(null, now + 1L, spec.buttonLabel, spec.buttonHover, now);
        if (style != null) {
            return style;
        }
        if (spec.ttlSeconds != 0 && (spec.ttlSeconds < 10 || spec.ttlSeconds > 600)) {
            return problem(INVALID_ARGUMENT, "ttlSeconds 只能为 0（默认 120 秒）或 10..600，实际为 " + spec.ttlSeconds);
        }
        return null;
    }

    public static int teleportTtlSeconds(int ttlSeconds) {
        return ttlSeconds == 0 ? 120 : ttlSeconds;
    }

    /** 校验令牌形态/有效期及按钮参数；token 可为 null（仅校验按钮）。 */
    public static Problem validateTeleportStyle(String token, long expiresAt, String label, String hover, long now) {
        if (token != null) {
            try {
                UUID.fromString(token);
            } catch (Throwable bad) {
                return problem(INVALID_TELEPORT_TOKEN, "传送令牌不是合法 UUID");
            }
            if (expiresAt <= now) {
                return problem("EXPIRED", "传送邀请已过期");
            }
        }
        Problem p = plainTextProblem(label, 1, 16, "buttonLabel");
        if (p != null) {
            return p;
        }
        return plainTextProblem(hover, 1, 64, "buttonHover");
    }

    /** 血条发布请求校验；颜色枚举必填，TTL 0 表示默认 30 秒，显式范围 5..300。 */
    public static Problem validateBossBar(BossBarState state) {
        if (state == null) {
            return problem(INVALID_ARGUMENT, "BossBarState 不能为空");
        }
        if (state.barId == null || !BAR_ID.matcher(state.barId).matches()) {
            return problem(INVALID_ARGUMENT, "barId 必须为 1..128 位字母数字或 _ . : -");
        }
        if (state.title == null || state.title.isEmpty() || state.title.length() > 128) {
            return problem(INVALID_ARGUMENT, "title 长度必须在 1..128 字之间");
        }
        for (int i = 0; i < state.title.length(); i++) {
            char ch = state.title.charAt(i);
            if (ch < 0x20 || ch == 0x7f) {
                return problem(INVALID_ARGUMENT, "title 不允许包含换行或其他控制字符");
            }
        }
        if (state.color == null) {
            return problem(INVALID_ARGUMENT, "color 必填");
        }
        if (Double.isNaN(state.max) || Double.isInfinite(state.max) || state.max <= 0.0
                || Double.isNaN(state.current) || Double.isInfinite(state.current)
                || state.current < 0.0 || state.current > state.max) {
            return problem(INVALID_ARGUMENT, "current/max 必须为有限数且满足 0 <= current <= max、max > 0");
        }
        if (state.ttlSeconds != 0 && (state.ttlSeconds < 5 || state.ttlSeconds > 300)) {
            return problem(INVALID_ARGUMENT, "ttlSeconds 只能为 0（默认 30 秒）或 5..300，实际为 " + state.ttlSeconds);
        }
        return null;
    }
}
