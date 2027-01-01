package dev.dsmnh.horizon.gacha.service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.api.BonusGrantJobView;
import dev.dsmnh.horizon.gacha.api.BonusGrantRequest;
import dev.dsmnh.horizon.gacha.api.BonusGrantSubmitResult;
import dev.dsmnh.horizon.gacha.api.BonusGrantTargetView;
import dev.dsmnh.horizon.gacha.api.BonusDrawMode;
import dev.dsmnh.horizon.gacha.api.BonusSourceType;
import dev.dsmnh.horizon.gacha.api.DrawReceipt;
import dev.dsmnh.horizon.gacha.api.JobState;
import dev.dsmnh.horizon.gacha.api.TargetState;
import dev.dsmnh.horizon.gacha.group.GroupDatabase;
import dev.dsmnh.horizon.gacha.group.GroupService;

/** 群组年兽赠抽任务：提交幂等快照、原子认领、quiet 逐次赠抽、回执落账与租约隔离。 */
public final class GrantJobService {
    private static final int MAX_TARGETS_PER_TICK = 20;
    private static final long LEASE_MILLIS = 60000L;
    private static final long ACTIVE_NODE_WINDOW_MILLIS = 30000L;

    private final HorizonGachaPlugin plugin;
    private long lastErrorLog;

    public GrantJobService(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
    }

    private static final class SubmitTx {
        String errorCode;
        String errorMessage;
        String jobId;
        boolean created;
        int ignored;
    }

    private static final class SnapshotPlayer {
        final UUID uuid;
        final String name;
        final String serverId;

        SnapshotPlayer(UUID uuid, String name, String serverId) {
            this.uuid = uuid;
            this.name = name;
            this.serverId = serverId;
        }
    }

    private static final class TargetDef {
        final SnapshotPlayer player;
        final int globalDraws;
        final int damageDraws;

        TargetDef(SnapshotPlayer player, int globalDraws, int damageDraws) {
            this.player = player;
            this.globalDraws = globalDraws;
            this.damageDraws = damageDraws;
        }
    }

    private static final class ClaimCandidate {
        String jobId;
        UUID playerUuid;
        int requestedDraws;
        int globalDraws;
        int damageDraws;
        int attempts;
        String namespace;
        String description;
        BonusDrawMode mode;
    }

    // ------------------------------------------------------------------ 提交与幂等
    public BonusGrantSubmitResult submit(final String namespace, final BonusGrantRequest request) {
        AddonValidation.Problem problem = AddonValidation.validateGrant(request);
        if (problem != null) {
            return BonusGrantSubmitResult.rejected(problem.code, problem.message);
        }
        final GroupService group = plugin.getGroup();
        if (group == null || !group.isEnabled()) {
            return BonusGrantSubmitResult.rejected(AddonValidation.GROUP_INACTIVE, "群组模式未启用，不降级成本地发奖");
        }
        if (!group.isActive()) {
            return BonusGrantSubmitResult.rejected(AddonValidation.DATABASE_UNAVAILABLE, "群组数据库未连接，不降级成本地发奖");
        }
        final AddonValidation.NormalizedGrant normalized = AddonValidation.normalizeGrant(request);
        final long now = System.currentTimeMillis();
        if (!group.refreshPresenceNow(now)) {
            return BonusGrantSubmitResult.rejected(AddonValidation.DATABASE_UNAVAILABLE, "刷新在线快照失败，请稍后同键重试");
        }
        final GroupDatabase db = group.getDatabase();
        final SubmitTx tx = new SubmitTx();
        try {
            db.transaction(new GroupDatabase.SqlFunction<Void>() {
                @Override
                public Void apply(Connection c) throws Exception {
                    try (PreparedStatement find = c.prepareStatement("SELECT job_id,request_hash,ignored_damage_candidates FROM " + db.table("grant_jobs") + " WHERE group_id=? AND namespace=? AND idempotency_key=? FOR UPDATE")) {
                        find.setString(1, group.getGroupId());
                        find.setString(2, namespace);
                        find.setString(3, normalized.idempotencyKey);
                        try (ResultSet rs = find.executeQuery()) {
                            if (rs.next()) {
                                if (!normalized.requestHash.equals(rs.getString(2))) {
                                    tx.errorCode = AddonValidation.IDEMPOTENCY_CONFLICT;
                                    tx.errorMessage = "同一 idempotencyKey 已用于不同载荷；原任务未修改";
                                    return null;
                                }
                                tx.jobId = rs.getString(1);
                                tx.created = false;
                                tx.ignored = rs.getInt(3);
                                return null;
                            }
                        }
                    }
                    TreeMap<UUID, SnapshotPlayer> snapshot = new TreeMap<UUID, SnapshotPlayer>();
                    try (PreparedStatement snap = c.prepareStatement("SELECT p.player_uuid,p.player_name,p.server_id FROM " + db.table("presence")
                            + " p INNER JOIN " + db.table("nodes") + " n ON n.group_id=p.group_id AND n.server_id=p.server_id"
                            + " WHERE p.group_id=? AND n.last_heartbeat>=? ORDER BY n.last_heartbeat DESC,p.server_id ASC,p.player_uuid ASC")) {
                        snap.setString(1, group.getGroupId());
                        snap.setLong(2, now - ACTIVE_NODE_WINDOW_MILLIS);
                        try (ResultSet rs = snap.executeQuery()) {
                            while (rs.next()) {
                                UUID uuid = UUID.fromString(rs.getString(1));
                                if (!snapshot.containsKey(uuid)) {
                                    snapshot.put(uuid, new SnapshotPlayer(uuid, rs.getString(2), rs.getString(3)));
                                }
                            }
                        }
                    }
                    int ignored = normalized.ignoredNonPositive;
                    List<TargetDef> targets = new ArrayList<TargetDef>();
                    if (normalized.globalDraws > 0) {
                        for (SnapshotPlayer sp : snapshot.values()) {
                            Integer damage = normalized.damagePositive.get(sp.uuid);
                            targets.add(new TargetDef(sp, normalized.globalDraws, damage == null ? 0 : damage.intValue()));
                        }
                        for (UUID candidate : normalized.damagePositive.keySet()) {
                            if (!snapshot.containsKey(candidate)) {
                                ignored++;
                            }
                        }
                    } else {
                        for (Map.Entry<UUID, Integer> entry : normalized.damagePositive.entrySet()) {
                            SnapshotPlayer sp = snapshot.get(entry.getKey());
                            if (sp == null) {
                                ignored++;
                            } else {
                                targets.add(new TargetDef(sp, 0, entry.getValue().intValue()));
                            }
                        }
                    }
                    String jobId = UUID.randomUUID().toString();
                    long expiresAt = now + normalized.ttlSeconds * 1000L;
                    String jobSql = "INSERT INTO " + db.table("grant_jobs") + " (job_id,group_id,namespace,idempotency_key,request_hash,description,global_draws,ttl_seconds,ignored_damage_candidates,created_at,expires_at,updated_at,draw_mode) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)";
                    try (PreparedStatement job = c.prepareStatement(jobSql)) {
                        job.setString(1, jobId);
                        job.setString(2, group.getGroupId());
                        job.setString(3, namespace);
                        job.setString(4, normalized.idempotencyKey);
                        job.setString(5, normalized.requestHash);
                        job.setString(6, normalized.description);
                        job.setInt(7, normalized.globalDraws);
                        job.setInt(8, normalized.ttlSeconds);
                        job.setInt(9, ignored);
                        job.setLong(10, now);
                        job.setLong(11, expiresAt);
                        job.setLong(12, now);
                        job.setString(13, normalized.mode.name());
                        job.executeUpdate();
                    }
                    if (!targets.isEmpty()) {
                        String targetSql = "INSERT INTO " + db.table("grant_targets") + " (job_id,group_id,ordinal,player_uuid,player_name,snapshot_server_id,global_draws,damage_draws,requested_draws,state,attempts,claimed_at,lease_until,completed_at) VALUES (?,?,?,?,?,?,?,?,?,'pending',0,0,0,0)";
                        try (PreparedStatement ins = c.prepareStatement(targetSql)) {
                            int ordinal = 0;
                            for (TargetDef target : targets) {
                                ins.setString(1, jobId);
                                ins.setString(2, group.getGroupId());
                                ins.setInt(3, ordinal++);
                                ins.setString(4, target.player.uuid.toString());
                                ins.setString(5, target.player.name);
                                ins.setString(6, target.player.serverId);
                                ins.setInt(7, target.globalDraws);
                                ins.setInt(8, target.damageDraws);
                                ins.setInt(9, target.globalDraws + target.damageDraws);
                                ins.addBatch();
                            }
                            ins.executeBatch();
                        }
                    }
                    tx.jobId = jobId;
                    tx.created = true;
                    tx.ignored = ignored;
                    return null;
                }
            });
        } catch (Throwable t) {
            logError("提交群组赠抽任务失败", t);
            return BonusGrantSubmitResult.rejected(AddonValidation.DATABASE_UNAVAILABLE, "群组数据库提交失败，请稍后同键重试: " + t);
        }
        if (tx.errorCode != null) {
            return BonusGrantSubmitResult.rejected(tx.errorCode, tx.errorMessage);
        }
        BonusGrantJobView view;
        try {
            view = queryView(namespace, tx.jobId, null);
        } catch (Throwable t) {
            logError("读取刚提交的群组赠抽任务失败", t);
            return BonusGrantSubmitResult.rejected(AddonValidation.DATABASE_UNAVAILABLE, "任务已落库但读取视图失败，请同键重试获取原任务");
        }
        if (view == null) {
            return BonusGrantSubmitResult.rejected(AddonValidation.DATABASE_UNAVAILABLE, "任务已落库但视图暂不可读，请同键重试");
        }
        return new BonusGrantSubmitResult(true, null, null, tx.jobId, tx.created, view, tx.ignored);
    }

    public BonusGrantJobView getGrantJob(String namespace, String jobId) {
        if (namespace == null || jobId == null) {
            return null;
        }
        GroupService group = plugin.getGroup();
        if (group == null || !group.isActive()) {
            return null;
        }
        try {
            return queryView(namespace, jobId, null);
        } catch (Throwable t) {
            logError("查询群组赠抽任务失败", t);
            return null;
        }
    }

    public BonusGrantJobView findGrantJob(String namespace, String idempotencyKey) {
        if (namespace == null || idempotencyKey == null) {
            return null;
        }
        GroupService group = plugin.getGroup();
        if (group == null || !group.isActive()) {
            return null;
        }
        try {
            return queryView(namespace, null, idempotencyKey);
        } catch (Throwable t) {
            logError("按幂等键查询群组赠抽任务失败", t);
            return null;
        }
    }

    private BonusGrantJobView queryView(final String namespace, final String jobId, final String idempotencyKey) throws Exception {
        final GroupDatabase db = plugin.getGroup().getDatabase();
        return db.query(new GroupDatabase.SqlFunction<BonusGrantJobView>() {
            @Override
            public BonusGrantJobView apply(Connection c) throws Exception {
                String jobWhere = jobId != null ? "job_id=?" : "idempotency_key=?";
                String sql = "SELECT job_id,namespace,idempotency_key,description,created_at,expires_at,updated_at,global_draws,ttl_seconds,draw_mode FROM " + db.table("grant_jobs") + " WHERE group_id=? AND namespace=? AND " + jobWhere;
                String actualJobId;
                String gotNamespace;
                String gotKey;
                String description;
                long createdAt;
                long expiresAt;
                long updatedAt;
                int globalDraws;
                int ttlSeconds;
                BonusDrawMode jobMode;
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    ps.setString(1, plugin.getGroup().getGroupId());
                    ps.setString(2, namespace);
                    ps.setString(3, jobId != null ? jobId : idempotencyKey);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            return null;
                        }
                        actualJobId = rs.getString(1);
                        gotNamespace = rs.getString(2);
                        gotKey = rs.getString(3);
                        description = rs.getString(4);
                        createdAt = rs.getLong(5);
                        expiresAt = rs.getLong(6);
                        updatedAt = rs.getLong(7);
                        globalDraws = rs.getInt(8);
                        ttlSeconds = rs.getInt(9);
                        String rawMode = rs.getString(10);
                        jobMode = BonusDrawMode.valueOf(rawMode == null ? "STANDARD" : rawMode.toUpperCase(Locale.ROOT));
                    }
                }
                List<BonusGrantTargetView> targets = new ArrayList<BonusGrantTargetView>();
                List<TargetState> states = new ArrayList<TargetState>();
                int pending = 0, processing = 0, deliveredTargets = 0, partial = 0, failedTargets = 0, expired = 0, needsReview = 0;
                int requestedDraws = 0, deliveredDraws = 0, failedDraws = 0;
                String targetSql = "SELECT player_uuid,player_name,snapshot_server_id,global_draws,damage_draws,requested_draws,delivered_draws,failed_draws,state,reason_code,reason_message,claimed_by_server,claimed_at,lease_until,completed_at,attempts,receipts_json FROM " + db.table("grant_targets") + " WHERE job_id=? ORDER BY ordinal ASC,player_uuid ASC";
                try (PreparedStatement ps = c.prepareStatement(targetSql)) {
                    ps.setString(1, actualJobId);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            UUID uuid = UUID.fromString(rs.getString(1));
                            TargetState state = TargetState.valueOf(rs.getString(9).toUpperCase(Locale.ROOT));
                            states.add(state);
                            int requested = rs.getInt(6);
                            int delivered = rs.getInt(7);
                            int failed = rs.getInt(8);
                            requestedDraws += requested;
                            deliveredDraws += delivered;
                            failedDraws += failed;
                            if (state == TargetState.PENDING) pending++;
                            else if (state == TargetState.PROCESSING) processing++;
                            else if (state == TargetState.DELIVERED) deliveredTargets++;
                            else if (state == TargetState.PARTIAL) partial++;
                            else if (state == TargetState.FAILED) failedTargets++;
                            else if (state == TargetState.EXPIRED) expired++;
                            else if (state == TargetState.NEEDS_REVIEW) needsReview++;
                            targets.add(new BonusGrantTargetView(uuid, rs.getString(2), rs.getString(3), rs.getInt(4),
                                    rs.getInt(5), requested, delivered, failed, state, rs.getString(10), rs.getString(11),
                                    rs.getString(12), rs.getLong(13), rs.getLong(14), rs.getLong(15), rs.getInt(16),
                                    AddonJson.receiptsFromJson(rs.getString(17))));
                        }
                    }
                }
                int targetCount = states.size();
                JobState jobState = AddonValidation.deriveJobState(targetCount, states, deliveredDraws);
                return new BonusGrantJobView(actualJobId, gotNamespace, gotKey, description, createdAt, expiresAt,
                        updatedAt, globalDraws, ttlSeconds, targetCount, pending, processing, deliveredTargets, partial,
                        failedTargets, expired, needsReview, requestedDraws, deliveredDraws, failedDraws, jobState, targets, jobMode);
            }
        });
    }

    // ------------------------------------------------------------------ 巡检：到期、租约隔离、认领与主线程执行
    public void tick(long now) {
        GroupService group = plugin.getGroup();
        if (group == null || !group.isEnabled() || !group.isActive()) {
            return;
        }
        if (!Bukkit.isPrimaryThread()) {
            return;
        }
        final GroupDatabase db = group.getDatabase();
        try {
            sweepExpired(db, group.getGroupId(), now);
            List<ClaimCandidate> candidates = loadPendingCandidates(db, group.getGroupId(), now);
            int processed = 0;
            for (ClaimCandidate candidate : candidates) {
                if (processed >= MAX_TARGETS_PER_TICK) {
                    break;
                }
                Player player = Bukkit.getPlayer(candidate.playerUuid);
                if (player == null || !player.isOnline()) {
                    continue;
                }
                long claimNow = System.currentTimeMillis();
                String token = UUID.randomUUID().toString();
                if (!claim(db, group, candidate, token, claimNow)) {
                    continue;
                }
                processed++;
                executeClaimed(group, db, candidate, token, player);
            }
        } catch (Throwable t) {
            logError("群组赠抽巡检异常（不自动重试中间态）", t);
        }
    }

    private void sweepExpired(final GroupDatabase db, final String groupId, final long now) throws Exception {
        db.transaction(new GroupDatabase.SqlFunction<Void>() {
            @Override
            public Void apply(Connection c) throws Exception {
                String expireSql = "UPDATE " + db.table("grant_targets") + " t INNER JOIN " + db.table("grant_jobs") + " j ON j.job_id=t.job_id SET t.state='expired',t.reason_code=?,t.reason_message=?,t.completed_at=?,j.updated_at=? WHERE t.state='pending' AND j.group_id=? AND j.expires_at<=?";
                try (PreparedStatement ps = c.prepareStatement(expireSql)) {
                    ps.setString(1, "NOT_CLAIMED_BEFORE_EXPIRY");
                    ps.setString(2, "到 expiresAt 仍未被任何节点认领，以后上线不补");
                    ps.setLong(3, now);
                    ps.setLong(4, now);
                    ps.setString(5, groupId);
                    ps.setLong(6, now);
                    ps.executeUpdate();
                }
                String leaseSql = "UPDATE " + db.table("grant_targets") + " t INNER JOIN " + db.table("grant_jobs") + " j ON j.job_id=t.job_id SET t.state='needs_review',t.reason_code=?,t.reason_message=?,t.completed_at=?,j.updated_at=? WHERE t.state='processing' AND t.lease_until<? AND j.group_id=?";
                try (PreparedStatement ps = c.prepareStatement(leaseSql)) {
                    ps.setString(1, "LEASE_EXPIRED_DURING_DRAW");
                    ps.setString(2, "认领租约已过期仍未见回执落账，隔离待人工核对，不自动重新抽奖");
                    ps.setLong(3, now);
                    ps.setLong(4, now);
                    ps.setLong(5, now);
                    ps.setString(6, groupId);
                    ps.executeUpdate();
                }
                return null;
            }
        });
    }

    private List<ClaimCandidate> loadPendingCandidates(final GroupDatabase db, String groupId, long now) throws Exception {
        final String gid = groupId;
        final long at = now;
        return db.query(new GroupDatabase.SqlFunction<List<ClaimCandidate>>() {
            @Override
            public List<ClaimCandidate> apply(Connection c) throws Exception {
                List<ClaimCandidate> out = new ArrayList<ClaimCandidate>();
                String sql = "SELECT t.job_id,t.player_uuid,t.requested_draws,t.global_draws,t.damage_draws,t.attempts,j.namespace,j.description,j.draw_mode FROM " + db.table("grant_targets") + " t INNER JOIN " + db.table("grant_jobs") + " j ON j.job_id=t.job_id WHERE j.group_id=? AND t.state='pending' AND j.expires_at>? ORDER BY j.created_at ASC,t.ordinal ASC LIMIT 200";
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    ps.setString(1, gid);
                    ps.setLong(2, at);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            ClaimCandidate cc = new ClaimCandidate();
                            cc.jobId = rs.getString(1);
                            cc.playerUuid = UUID.fromString(rs.getString(2));
                            cc.requestedDraws = rs.getInt(3);
                            cc.globalDraws = rs.getInt(4);
                            cc.damageDraws = rs.getInt(5);
                            cc.attempts = rs.getInt(6);
                            cc.namespace = rs.getString(7);
                            cc.description = rs.getString(8);
                            String rawMode = rs.getString(9);
                            cc.mode = BonusDrawMode.valueOf(rawMode == null ? "STANDARD" : rawMode.toUpperCase(Locale.ROOT));
                            out.add(cc);
                        }
                    }
                }
                return out;
            }
        });
    }

    private boolean claim(final GroupDatabase db, final GroupService group, final ClaimCandidate cc,
            final String token, final long now) throws Exception {
        return db.transaction(new GroupDatabase.SqlFunction<Boolean>() {
            @Override
            public Boolean apply(Connection c) throws Exception {
                String sql = "UPDATE " + db.table("grant_targets") + " t INNER JOIN " + db.table("grant_jobs") + " j ON j.job_id=t.job_id SET t.state='processing',t.claimed_by_server=?,t.claim_token=?,t.claimed_at=?,t.lease_until=?,t.attempts=t.attempts+1,j.updated_at=? WHERE t.job_id=? AND t.player_uuid=? AND t.state='pending' AND j.group_id=? AND j.expires_at>?";
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    ps.setString(1, group.getServerId());
                    ps.setString(2, token);
                    ps.setLong(3, now);
                    ps.setLong(4, now + LEASE_MILLIS);
                    ps.setLong(5, now);
                    ps.setString(6, cc.jobId);
                    ps.setString(7, cc.playerUuid.toString());
                    ps.setString(8, group.getGroupId());
                    ps.setLong(9, now);
                    // 本语句同时更新 grant_targets 与 grant_jobs，MySQL 返回的是两表受影响行数之和（通常为 2），不能要求恰好等于 1。
                    return ps.executeUpdate() > 0;
                }
            }
        });
    }

    private void executeClaimed(GroupService group, GroupDatabase db, ClaimCandidate cc, final String token,
            Player player) {
        List<DrawReceipt> receipts = new ArrayList<DrawReceipt>();
        String grantId = UUID.randomUUID().toString();
        try {
            for (int i = 1; i <= cc.requestedDraws; i++) {
                BonusSourceType sourceType = i <= cc.globalDraws ? BonusSourceType.YEAR_BEAST_GLOBAL : BonusSourceType.YEAR_BEAST_DAMAGE;
                DrawReceipt receipt = plugin.getAddonDraws().grantOne(cc.namespace, i, cc.requestedDraws, sourceType,
                        cc.description == null ? "" : cc.description, cc.jobId, grantId, player, cc.mode);
                receipts.add(receipt);
            }
        } catch (Throwable t) {
            logError("已认领群组赠抽执行中断，保持 PROCESSING 等待租约隔离（绝不自动重试）", t);
            return;
        }
        int delivered = 0;
        int failed = 0;
        String firstErrorCode = null;
        String firstErrorMessage = null;
        for (DrawReceipt receipt : receipts) {
            if (receipt.delivered) {
                delivered++;
            } else {
                failed++;
                if (firstErrorCode == null) {
                    firstErrorCode = receipt.errorCode;
                    firstErrorMessage = receipt.errorMessage;
                }
            }
        }
        String state;
        String reasonCode;
        String reasonMessage;
        if (delivered == cc.requestedDraws && failed == 0) {
            state = TargetState.DELIVERED.name().toLowerCase(Locale.ROOT);
            reasonCode = null;
            reasonMessage = null;
        } else if (delivered > 0 && failed > 0) {
            state = TargetState.PARTIAL.name().toLowerCase(Locale.ROOT);
            reasonCode = "PARTIAL_DELIVERY";
            reasonMessage = "部分赠抽发放失败：成功 " + delivered + " 次，失败 " + failed + " 次" + (firstErrorCode == null ? "" : "，首个失败 " + firstErrorCode);
        } else {
            state = TargetState.FAILED.name().toLowerCase(Locale.ROOT);
            reasonCode = firstErrorCode == null ? "DRAW_FAILED" : firstErrorCode;
            reasonMessage = firstErrorMessage == null ? "全部赠抽均失败" : "全部赠抽均失败: " + firstErrorMessage;
        }
        final String fState = state;
        final String fReasonCode = reasonCode;
        final String fReasonMessage = reasonMessage;
        final int fDelivered = delivered;
        final int fFailed = failed;
        final String receiptsJson;
        try {
            receiptsJson = AddonJson.receiptsToJson(receipts);
        } catch (Throwable t) {
            logError("群组赠抽回执序列化失败，保持 PROCESSING 待租约隔离", t);
            return;
        }
        final long completed = System.currentTimeMillis();
        try {
            Boolean updated = db.transaction(new GroupDatabase.SqlFunction<Boolean>() {
                @Override
                public Boolean apply(Connection c) throws Exception {
                    String sql = "UPDATE " + db.table("grant_targets") + " t INNER JOIN " + db.table("grant_jobs") + " j ON j.job_id=t.job_id SET t.delivered_draws=?,t.failed_draws=?,t.state=?,t.reason_code=?,t.reason_message=?,t.completed_at=?,t.receipts_json=?,j.updated_at=? WHERE t.job_id=? AND t.player_uuid=? AND t.state='processing' AND t.claim_token=? AND t.claimed_by_server=? AND j.group_id=?";
                    try (PreparedStatement ps = c.prepareStatement(sql)) {
                        ps.setInt(1, fDelivered);
                        ps.setInt(2, fFailed);
                        ps.setString(3, fState);
                        ps.setString(4, fReasonCode);
                        ps.setString(5, fReasonMessage);
                        ps.setLong(6, completed);
                        ps.setString(7, receiptsJson);
                        ps.setLong(8, completed);
                        ps.setString(9, cc.jobId);
                        ps.setString(10, cc.playerUuid.toString());
                        ps.setString(11, token);
                        ps.setString(12, group.getServerId());
                        ps.setString(13, group.getGroupId());
                        // 同上：多表 UPDATE 的受影响行数可能为 2，只要条件命中即已原子落账。
                        return ps.executeUpdate() > 0;
                    }
                }
            });
            if (updated == null || !updated.booleanValue()) {
                plugin.getLogger().severe("群组赠抽回执条件更新失败（认领令牌不匹配或已被隔离），绝不自动重放：job=" + cc.jobId + " player=" + cc.playerUuid);
            }
        } catch (Throwable t) {
            logError("群组赠抽回执落库异常，目标保持 PROCESSING 待租约隔离，不自动重放", t);
        }
    }

    private void logError(String message, Throwable t) {
        long now = System.currentTimeMillis();
        if (now - lastErrorLog >= 10000L) {
            lastErrorLog = now;
            plugin.getLogger().warning(message + ": " + t);
        }
    }
}
