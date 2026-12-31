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
import dev.dsmnh.horizon.gacha.api.GachaAddonApi;
import dev.dsmnh.horizon.gacha.api.RestrictedPacketRequest;
import dev.dsmnh.horizon.gacha.api.RestrictedPacketResult;

/** 附属公开接口 v1 的正式服务实现；严格校验 owner、命名空间占用、主线程与关闭状态。 */
public final class GachaAddonApiImpl implements GachaAddonApi {
    public static final int API_VERSION = 1;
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
        }

        @Override
        public void close() {
            if (closed.compareAndSet(false, true) || sessions.get(namespace) == this) {
                closed.set(true);
                sessions.remove(namespace, this);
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
