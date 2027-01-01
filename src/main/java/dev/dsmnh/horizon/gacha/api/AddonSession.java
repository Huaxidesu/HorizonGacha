package dev.dsmnh.horizon.gacha.api;

import java.util.List;
import org.bukkit.entity.Player;

/** 单次注册取得的命名空间会话。写方法只能在服务器主线程调用，结果通过错误码返回。v2 为增量扩展。 */
public interface AddonSession extends AutoCloseable {
    String getNamespace();
    boolean isActive();
    BonusDrawResult grantBonusDraws(Player target, BonusDrawRequest request);
    BonusGrantSubmitResult submitBonusGrant(BonusGrantRequest request);
    RestrictedPacketResult distributeRestrictedPacket(RestrictedPacketRequest request);
    AnnouncementReceipt announce(Announcement announcement);
    BonusGrantJobView getGrantJob(String jobId);
    BonusGrantJobView findGrantJob(String idempotencyKey);
    /** v2：发布仅本服立即生效的可点击传送邀请公告。 */
    TeleportAnnouncementReceipt announceTeleport(Announcement announcement, TeleportInviteSpec spec);
    /** v2：普通玩家从点击所在节点请求前往 token 的源服；返回 LOCAL_TARGET 或 REDIRECT_STARTED。 */
    TeleportRouteResult requestTeleport(String token, Player player);
    /** v2：到达源服后领取本人待办；返回 LOCAL_TARGET 后由 Mob 解析 targetKey 的实体并传送。 */
    TeleportRouteResult claimTeleport(Player player);
    /** v2：发布/心跳刷新本服拥有的跨服血条；所有权校验：只允许当前节点更新自己创建的 barId。 */
    BossBarReceipt publishBossBar(BossBarState state);
    BossBarReceipt removeBossBar(String barId);
    BossBarQueryResult getBossBars();
    /** v2：设置一个监听；null 清除。订阅/替换立即在主线程重放全部活跃条。 */
    void setBossBarListener(BossBarListener listener);
    /** v2：Gacha 发布并结算年兽专用大乐透，只从抽卡池 active 投稿发奖。 */
    YearBeastLotteryResult publishYearBeastLottery(YearBeastLotteryRequest request);
    @Override void close();
}
