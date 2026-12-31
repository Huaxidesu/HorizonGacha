package dev.dsmnh.horizon.gacha.api;

import java.util.List;
import org.bukkit.entity.Player;

/** 单次注册取得的命名空间会话。写方法只能在服务器主线程调用，结果通过错误码返回。 */
public interface AddonSession extends AutoCloseable {
    String getNamespace();
    boolean isActive();
    BonusDrawResult grantBonusDraws(Player target, BonusDrawRequest request);
    BonusGrantSubmitResult submitBonusGrant(BonusGrantRequest request);
    RestrictedPacketResult distributeRestrictedPacket(RestrictedPacketRequest request);
    AnnouncementReceipt announce(Announcement announcement);
    BonusGrantJobView getGrantJob(String jobId);
    BonusGrantJobView findGrantJob(String idempotencyKey);
    @Override void close();
}
