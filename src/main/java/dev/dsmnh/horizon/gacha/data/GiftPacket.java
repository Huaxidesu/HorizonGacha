package dev.dsmnh.horizon.gacha.data;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.inventory.ItemStack;

/** 指定红包（定向发送物品）记录。未送达时保存完整物品；送达后清空物品，只保留摘要。 */
public final class GiftPacket {

    public static final String STATUS_PENDING = "pending";
    public static final String STATUS_DELIVERED = "delivered";

    public long id;
    public String senderId = "";
    public String senderName = "";
    public String senderServer = "";
    public String targetId = "";
    public String targetName = "";
    public long createdAt;
    public int totalStacks;
    public int totalUnits;
    public String summary = "";
    public String status = STATUS_PENDING;
    public long deliveredAt;
    public String deliveredBy = "";
    public List<ItemStack> items = new ArrayList<ItemStack>();

    public boolean isPending() {
        return STATUS_PENDING.equals(status);
    }
}
