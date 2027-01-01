package dev.dsmnh.horizon.gacha.service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicBoolean;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.api.AddonSession;
import dev.dsmnh.horizon.gacha.api.Announcement;
import dev.dsmnh.horizon.gacha.api.AnnouncementReceipt;
import dev.dsmnh.horizon.gacha.api.BonusDrawRequest;
import dev.dsmnh.horizon.gacha.api.BonusDrawResult;
import dev.dsmnh.horizon.gacha.api.BonusGrantJobView;
import dev.dsmnh.horizon.gacha.api.BonusGrantRequest;
import dev.dsmnh.horizon.gacha.api.BonusGrantSubmitResult;
import dev.dsmnh.horizon.gacha.api.BossBarListener;
import dev.dsmnh.horizon.gacha.api.BossBarQueryResult;
import dev.dsmnh.horizon.gacha.api.BossBarReceipt;
import dev.dsmnh.horizon.gacha.api.BossBarState;
import dev.dsmnh.horizon.gacha.api.GachaAddonApi;
import dev.dsmnh.horizon.gacha.api.RestrictedPacketRequest;
import dev.dsmnh.horizon.gacha.api.RestrictedPacketResult;
import dev.dsmnh.horizon.gacha.api.TeleportAnnouncementReceipt;
import dev.dsmnh.horizon.gacha.api.TeleportInviteSpec;
import dev.dsmnh.horizon.gacha.api.TeleportRouteResult;
import dev.dsmnh.horizon.gacha.api.YearBeastLotteryRequest;
import dev.dsmnh.horizon.gacha.api.YearBeastLotteryResult;

/** 附属公开接口 v1/v2 的正式服务实现；严格校验 owner、命名空间占用、主线程与关闭状态。 */
public final class GachaAddonApiImpl implements GachaAddonApi {
    public static final int API_VERSION = 2;
    private final HorizonGachaPlugin plugin;
    private final ConcurrentMap<String, Session> sessions = new ConcurrentHashMap<String, Session>();

    public GachaAddonApiImpl(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public int getApiVersion() {
        return API_VERSION;
    }

    @Override
    public boolean isGroupActive() {
        return plugin.getGroup() != null && plugin.getGroup().isActive();
    }

    @Override
    public AddonSession openSession(Plugin owner, String namespace, String displayName) {
        cleanupInactive();
        if (!Bukkit.isPrimaryThread()) {
            throw new IllegalStateException("openSession 必须在服务器主线程调用");
        }
        if (owner == null || !owner.isEnabled()) {
            throw new IllegalStateException("openSession 需要已启用的插件 owner");
        }
        if (!AddonValidation.validNamespace(namespace)) {
            throw new IllegalArgumentException("namespace 只允许小写 [a-z][a-z0-9_]{1,31}");
        }
        AddonValidation.Problem displayProblem = AddonValidation.displayNameProblem(displayName);
        if (displayProblem != null) {
            throw new IllegalArgumentException(displayProblem.message);
        }
        Session created = new Session(owner, namespace, displayName);
        Session existing = sessions.putIfAbsent(namespace, created);
        if (existing != null && existing.isActive()) {
            throw new IllegalArgumentException("namespace 已被其它插件会话占用: " + namespace);
        }
        if (existing != null) {
            sessions.replace(namespace, existing, created);
        }
        plugin.getLogger().info("附属接口会话已打开：namespace=" + namespace + " owner=" + owner.getName()
                + (displayName == null || displayName.isEmpty() ? "" : " display=" + displayName));
        return created;
    }

    private void cleanupInactive() {
        for (Session session : new ArrayList<Session>(sessions.values())) {
            if (!session.isActive()) {
                session.close();
            }
        }
    }

    /** Gacha 停用时使全部会话失效，不留下半关闭的可调用引用。 */
    public void closeAllSessions() {
        for (Session session : new ArrayList<Session>(sessions.values())) {
            session.close();
        }
        sessions.clear();
    }

    /** 供 GroupService 白名单事件轮询在主线程调用；只做纯文本校验后广播。 */
    public void handleRemoteAnnouncement(String payload) {
        if (plugin.getAnnouncements() != null) {
            plugin.getAnnouncements().handleRemoteAnnouncement(payload);
        }
    }

    private final class Session implements AddonSession {
        private final Plugin owner;
        private final String namespace;
        private volatile BossBarListener bossBarListener;
        private final String displayName;
        private final AtomicBoolean closed = new AtomicBoolean(false);

        Session(Plugin owner, String namespace, String displayName) {
            this.owner = owner;
            this.namespace = namespace;
            this.displayName = displayName;
        }

        @Override
        public String getNamespace() {
            return namespace;
        }

        @Override
        public boolean isActive() {
            if (closed.get()) {
                return false;
            }
            if (!plugin.isEnabled() || !owner.isEnabled()) {
                close();
                return false;
            }
            Session current = sessions.get(namespace);
            if (current != this) {
                closed.set(true);
                return false;
            }
            return true;
        }

        private void retire() {
            closed.set(true);
            sessions.remove(namespace, this);
            BossBarListener l = bossBarListener;
            bossBarListener = null;
            if (plugin.getBossBars() != null && l != null) {
                plugin.getBossBars().clearListener(namespace, l);
            }
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true) || sessions.get(namespace) == this) {
                closed.set(true);
                sessions.remove(namespace, this);
                retire();
            }
        }

        private boolean ready() {
            return isActive();
        }

        @Override
        public BonusDrawResult grantBonusDraws(Player target, BonusDrawRequest request) {
            if (!Bukkit.isPrimaryThread()) {
                return BonusDrawResult.rejected(AddonValidation.NOT_PRIMARY_THREAD, "grantBonusDraws 只允许主线程调用");
            }
            if (!ready()) {
                return BonusDrawResult.rejected(AddonValidation.SESSION_CLOSED, "附属会话已关闭或 owner 已停用");
            }
            try {
                return plugin.getAddonDraws().grantDirect(namespace, target, request);
            } catch (Throwable t) {
                plugin.getLogger().severe("附属直接赠抽异常: " + t);
                return BonusDrawResult.rejected(AddonValidation.INTERNAL_ERROR, "直接赠抽异常: " + t);
            }
        }

        @Override
        public BonusGrantSubmitResult submitBonusGrant(BonusGrantRequest request) {
            if (!Bukkit.isPrimaryThread()) {
                return BonusGrantSubmitResult.rejected(AddonValidation.NOT_PRIMARY_THREAD, "submitBonusGrant 只允许主线程调用");
            }
            if (!ready()) {
                return BonusGrantSubmitResult.rejected(AddonValidation.SESSION_CLOSED, "附属会话已关闭或 owner 已停用");
            }
            try {
                return plugin.getGrantJobs().submit(namespace, request);
            } catch (Throwable t) {
                plugin.getLogger().severe("附属群组赠抽提交异常: " + t);
                return BonusGrantSubmitResult.rejected(AddonValidation.INTERNAL_ERROR, "群组赠抽提交异常: " + t);
            }
        }

        @Override
        public RestrictedPacketResult distributeRestrictedPacket(RestrictedPacketRequest request) {
            if (!Bukkit.isPrimaryThread()) {
                return RestrictedPacketResult.rejected(AddonValidation.NOT_PRIMARY_THREAD, "distributeRestrictedPacket 只允许主线程调用");
            }
            if (!ready()) {
                return RestrictedPacketResult.rejected(AddonValidation.SESSION_CLOSED, "附属会话已关闭或 owner 已停用");
            }
            try {
                return plugin.getRestrictedPackets().distribute(namespace, request);
            } catch (Throwable t) {
                plugin.getLogger().severe("附属受限红包异常: " + t);
                return RestrictedPacketResult.rejected(AddonValidation.INTERNAL_ERROR, "受限红包异常: " + t);
            }
        }

        @Override
        public AnnouncementReceipt announce(Announcement announcement) {
            if (!Bukkit.isPrimaryThread()) {
                return new AnnouncementReceipt(false, false, false, null, AddonValidation.NOT_PRIMARY_THREAD,
                        "announce 只允许主线程调用");
            }
            if (!ready()) {
                return new AnnouncementReceipt(false, false, false, null, AddonValidation.SESSION_CLOSED,
                        "附属会话已关闭或 owner 已停用");
            }
            try {
                return plugin.getAnnouncements().announce(namespace, announcement);
            } catch (Throwable t) {
                plugin.getLogger().severe("附属公告异常: " + t);
                return new AnnouncementReceipt(false, false, false, null, AddonValidation.INTERNAL_ERROR,
                        "附属公告异常: " + t);
            }
        }


        @Override
        public TeleportAnnouncementReceipt announceTeleport(Announcement announcement, TeleportInviteSpec spec) {
            if (!Bukkit.isPrimaryThread()) {
                return TeleportAnnouncementReceipt.rejected(null, AddonValidation.NOT_PRIMARY_THREAD, "announceTeleport 只允许主线程调用");
            }
            if (!ready()) {
                return TeleportAnnouncementReceipt.rejected(null, AddonValidation.SESSION_CLOSED, "附属会话已关闭或 owner 已停用");
            }
            try {
                return plugin.getTeleports().announceTeleport(namespace, announcement, spec);
            } catch (Throwable t) {
                plugin.getLogger().severe("附属传送邀请公告异常: " + t);
                return TeleportAnnouncementReceipt.rejected(null, AddonValidation.INTERNAL_ERROR, "传送邀请公告异常: " + t);
            }
        }

        @Override
        public TeleportRouteResult requestTeleport(String token, Player player) {
            if (!Bukkit.isPrimaryThread()) {
                return new TeleportRouteResult(TeleportRouteResult.NOT_PRIMARY_THREAD, TeleportRouteResult.NOT_PRIMARY_THREAD,
                        "requestTeleport 只允许主线程调用", null);
            }
            if (!ready()) {
                return new TeleportRouteResult(TeleportRouteResult.SESSION_CLOSED, TeleportRouteResult.SESSION_CLOSED,
                        "附属会话已关闭或 owner 已停用", null);
            }
            try {
                return plugin.getTeleports().requestTeleport(namespace, token, player);
            } catch (Throwable t) {
                plugin.getLogger().severe("附属传送请求异常: " + t);
                return new TeleportRouteResult(TeleportRouteResult.INTERNAL_ERROR, TeleportRouteResult.INTERNAL_ERROR,
                        "传送请求异常: " + t, null);
            }
        }

        @Override
        public TeleportRouteResult claimTeleport(Player player) {
            if (!Bukkit.isPrimaryThread()) {
                return new TeleportRouteResult(TeleportRouteResult.NOT_PRIMARY_THREAD, TeleportRouteResult.NOT_PRIMARY_THREAD,
                        "claimTeleport 只允许主线程调用", null);
            }
            if (!ready()) {
                return new TeleportRouteResult(TeleportRouteResult.SESSION_CLOSED, TeleportRouteResult.SESSION_CLOSED,
                        "附属会话已关闭或 owner 已停用", null);
            }
            try {
                return plugin.getTeleports().claimTeleport(namespace, player);
            } catch (Throwable t) {
                plugin.getLogger().severe("附属领取传送待办异常: " + t);
                return new TeleportRouteResult(TeleportRouteResult.INTERNAL_ERROR, TeleportRouteResult.INTERNAL_ERROR,
                        "领取传送待办异常: " + t, null);
            }
        }

        @Override
        public BossBarReceipt publishBossBar(BossBarState state) {
            if (!Bukkit.isPrimaryThread()) {
                return BossBarReceipt.rejected(AddonValidation.NOT_PRIMARY_THREAD, "publishBossBar 只允许主线程调用", state == null ? null : state.barId);
            }
            if (!ready()) {
                return BossBarReceipt.rejected(AddonValidation.SESSION_CLOSED, "附属会话已关闭或 owner 已停用", state == null ? null : state.barId);
            }
            try {
                return plugin.getBossBars().publish(namespace, state);
            } catch (Throwable t) {
                plugin.getLogger().severe("附属发布血条异常: " + t);
                return BossBarReceipt.rejected(AddonValidation.INTERNAL_ERROR, "发布血条异常: " + t, state == null ? null : state.barId);
            }
        }

        @Override
        public BossBarReceipt removeBossBar(String barId) {
            if (!Bukkit.isPrimaryThread()) {
                return BossBarReceipt.rejected(AddonValidation.NOT_PRIMARY_THREAD, "removeBossBar 只允许主线程调用", barId);
            }
            if (!ready()) {
                return BossBarReceipt.rejected(AddonValidation.SESSION_CLOSED, "附属会话已关闭或 owner 已停用", barId);
            }
            try {
                return plugin.getBossBars().remove(namespace, barId);
            } catch (Throwable t) {
                plugin.getLogger().severe("附属移除血条异常: " + t);
                return BossBarReceipt.rejected(AddonValidation.INTERNAL_ERROR, "移除血条异常: " + t, barId);
            }
        }

        @Override
        public BossBarQueryResult getBossBars() {
            if (!Bukkit.isPrimaryThread()) {
                return new BossBarQueryResult(false, AddonValidation.NOT_PRIMARY_THREAD, "getBossBars 只允许主线程调用", null);
            }
            if (!ready()) {
                return new BossBarQueryResult(false, AddonValidation.SESSION_CLOSED, "附属会话已关闭或 owner 已停用", null);
            }
            try {
                return plugin.getBossBars().get(namespace);
            } catch (Throwable t) {
                plugin.getLogger().severe("附属查询血条异常: " + t);
                return new BossBarQueryResult(false, AddonValidation.INTERNAL_ERROR, "查询血条异常: " + t, null);
            }
        }

        @Override
        public void setBossBarListener(BossBarListener listener) {
            if (!Bukkit.isPrimaryThread()) {
                plugin.getLogger().warning("忽略非主线程的 setBossBarListener 调用");
                return;
            }
            if (!ready()) {
                return;
            }
            try {
                bossBarListener = listener;
                plugin.getBossBars().setListener(namespace, listener);
            } catch (Throwable t) {
                plugin.getLogger().warning("设置血条监听失败: " + t);
            }
        }

        @Override
        public YearBeastLotteryResult publishYearBeastLottery(YearBeastLotteryRequest request) {
            if (!Bukkit.isPrimaryThread()) {
                return YearBeastLotteryResult.rejected(AddonValidation.NOT_PRIMARY_THREAD, "publishYearBeastLottery 只允许主线程调用");
            }
            if (!ready()) {
                return YearBeastLotteryResult.rejected(AddonValidation.SESSION_CLOSED, "附属会话已关闭或 owner 已停用");
            }
            try {
                return plugin.getYearBeastLottery().publish(namespace, request);
            } catch (Throwable t) {
                plugin.getLogger().severe("附属年兽大乐透异常: " + t);
                return YearBeastLotteryResult.rejected(AddonValidation.INTERNAL_ERROR, "年兽大乐透异常: " + t);
            }
        }

        @Override
        public BonusGrantJobView getGrantJob(String jobId) {
            if (closed.get() || !plugin.isEnabled() || !owner.isEnabled()) {
                retire();
                return null;
            }
            return plugin.getGrantJobs().getGrantJob(namespace, jobId);
        }

        @Override
        public BonusGrantJobView findGrantJob(String idempotencyKey) {
            if (closed.get() || !plugin.isEnabled() || !owner.isEnabled()) {
                retire();
                return null;
            }
            return plugin.getGrantJobs().findGrantJob(namespace, idempotencyKey);
        }
    }
}
