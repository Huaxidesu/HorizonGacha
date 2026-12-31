package dev.dsmnh.horizon.gacha.service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.api.PacketIgnoredRecipient;
import dev.dsmnh.horizon.gacha.api.PacketRecipientReceipt;
import dev.dsmnh.horizon.gacha.api.RestrictedPacketRequest;
import dev.dsmnh.horizon.gacha.api.RestrictedPacketResult;
import dev.dsmnh.horizon.gacha.api.ShareStatus;
import dev.dsmnh.horizon.gacha.data.GameData;
import dev.dsmnh.horizon.gacha.group.GroupDatabase;
import dev.dsmnh.horizon.gacha.group.GroupService;
import dev.dsmnh.horizon.gacha.util.ItemCodec;
import dev.dsmnh.horizon.gacha.util.ItemText;

/** P0 本节点原生受限受领人红包：先落计划与 NBT 审计，再逐人投放并统计入包/落地/失败；不跨服、不欠发离线。 */
public final class RestrictedPacketService {
    private final HorizonGachaPlugin plugin;
    private final Random random = new Random();

    public RestrictedPacketService(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
    }

    private static final class PlannedRecipient {
        final UUID uuid;
        final String name;
        final int order;
        final int allocatedUnits;
        final List<ItemStack> items;
        final List<String> summaries = new ArrayList<String>();
        final List<String> blobs = new ArrayList<String>();
        int inventoryUnits;
        int droppedUnits;
        int failedUnits;
        ShareStatus status;
        String errorCode;
        String errorMessage;
        long deliveredAt;

        PlannedRecipient(Player player, int order, List<ItemStack> items) {
            this.uuid = player.getUniqueId();
            this.name = player.getName();
            this.order = order;
            this.items = items == null ? Collections.<ItemStack>emptyList() : items;
            int units = 0;
            for (ItemStack stack : this.items) {
                if (stack != null) {
                    units += stack.getAmount();
                }
                this.summaries.add(plain(ItemText.describe(stack)));
            }
            this.allocatedUnits = units;
            this.status = units > 0 ? ShareStatus.DELIVERED : ShareStatus.NO_SHARE;
        }
    }

    public RestrictedPacketResult distribute(String namespace, RestrictedPacketRequest request) {
        AddonValidation.PacketTemplateCheck check = AddonValidation.checkPacketTemplates(request);
        if (check.problem != null) {
            return RestrictedPacketResult.rejected(check.problem.code, check.problem.message);
        }
        Set<UUID> seen = new LinkedHashSet<UUID>();
        List<Player> eligible = new ArrayList<Player>();
        List<PacketIgnoredRecipient> ignored = new ArrayList<PacketIgnoredRecipient>();
        for (UUID uuid : request.eligiblePlayerUuids) {
            if (uuid == null) {
                return RestrictedPacketResult.rejected(AddonValidation.INVALID_ARGUMENT, "eligiblePlayerUuids 不允许 null UUID");
            }
            if (!seen.add(uuid)) {
                continue;
            }
            Player player = Bukkit.getPlayer(uuid);
            if (player == null || !player.isOnline()) {
                ignored.add(new PacketIgnoredRecipient(uuid, "NOT_LOCAL_ONLINE", "该玩家不在当前后端在线，不参与分配、不欠发不补发"));
            } else {
                eligible.add(player);
            }
        }
        if (eligible.isEmpty()) {
            return new RestrictedPacketResult(false, AddonValidation.NO_RECIPIENTS, "候选玩家中没有当前后端在线者", null,
                    check.totalUnits, 0, 0, 0, 0, 0, 0, null, ignored);
        }
        Collections.shuffle(eligible, random);
        int eligibleCount = eligible.size();
        int shares = Math.min(check.totalUnits, eligibleCount);
        List<List<ItemStack>> bundles;
        try {
            bundles = ItemPartition.split(check.templates, shares, request.lucky, random);
        } catch (Throwable t) {
            plugin.getLogger().warning("受限红包分份异常，未分配任何物品: " + t);
            return RestrictedPacketResult.rejected(AddonValidation.INTERNAL_ERROR, "分份异常，未分配任何物品: " + t);
        }
        List<PlannedRecipient> plans = new ArrayList<PlannedRecipient>();
        int allocated = 0;
        for (int i = 0; i < eligibleCount; i++) {
            PlannedRecipient plan = new PlannedRecipient(eligible.get(i), i, i < shares ? bundles.get(i) : null);
            for (ItemStack stack : plan.items) {
                try {
                    plan.blobs.add(ItemCodec.encode(stack));
                } catch (Throwable t) {
                    plugin.getLogger().warning("受限红包份额 NBT 编码失败，未落库也未发放: " + t);
                    return RestrictedPacketResult.rejected(AddonValidation.INTERNAL_ERROR, "份额物品 NBT 编码失败，未分配也未发放: " + t);
                }
            }
            allocated += plan.allocatedUnits;
            plans.add(plan);
        }
        if (allocated != check.totalUnits) {
            return RestrictedPacketResult.rejected(AddonValidation.INTERNAL_ERROR, "分份数量不守恒：输入 " + check.totalUnits + "，分配 " + allocated);
        }
        String packetId = UUID.randomUUID().toString();
        String description = AddonValidation.normalizeDescription(request.description);
        GroupService group = plugin.getGroup();
        boolean mysql = group != null && group.isEnabled() && group.isActive();
        long started = System.currentTimeMillis();
        try {
            if (mysql) {
                persistMysql(packetId, namespace, description, request.lucky, check.totalUnits, eligibleCount,
                        shares, allocated, plans, started);
            } else {
                persistLocal(packetId, namespace, description, request.lucky, check.totalUnits, eligibleCount,
                        shares, allocated, plans, started);
            }
        } catch (Throwable t) {
            plugin.getLogger().severe("受限红包分配计划落库失败，未发放任何物品: " + t);
            return RestrictedPacketResult.rejected(mysql ? AddonValidation.DATABASE_UNAVAILABLE : AddonValidation.INTERNAL_ERROR,
                    "分配计划落库失败，未发放任何物品: " + t);
        }
        int inventory = 0;
        int dropped = 0;
        int failed = 0;
        List<PacketRecipientReceipt> receipts = new ArrayList<PacketRecipientReceipt>();
        for (PlannedRecipient plan : plans) {
            if (plan.allocatedUnits <= 0) {
                plan.status = ShareStatus.NO_SHARE;
                plan.deliveredAt = System.currentTimeMillis();
                receipts.add(toReceipt(plan));
                continue;
            }
            Player live = Bukkit.getPlayer(plan.uuid);
            if (live == null || !live.isOnline()) {
                plan.inventoryUnits = 0;
                plan.droppedUnits = 0;
                plan.failedUnits = plan.allocatedUnits;
                plan.errorCode = AddonValidation.TARGET_OFFLINE;
                plan.errorMessage = "投放前玩家已离线或不再在线";
            } else {
                try {
                    PoolItemService.DeliveryResult delivery = plugin.getPoolItems().giveItemsDetailed(live, plan.items);
                    plan.inventoryUnits = delivery.inventoryUnits;
                    plan.droppedUnits = delivery.droppedUnits;
                    plan.failedUnits = delivery.failedUnits;
                    plan.errorCode = delivery.errorCode;
                    plan.errorMessage = delivery.errorMessage;
                } catch (Throwable t) {
                    plugin.getLogger().warning("受限红包投放异常（玩家 " + plan.name + "）: " + t);
                    plan.inventoryUnits = 0;
                    plan.droppedUnits = 0;
                    plan.failedUnits = plan.allocatedUnits;
                    plan.errorCode = AddonValidation.INTERNAL_ERROR;
                    plan.errorMessage = "投放异常: " + t;
                }
            }
            plan.status = AddonValidation.classifyShare(plan.allocatedUnits, plan.inventoryUnits,
                    plan.droppedUnits, plan.failedUnits);
            plan.deliveredAt = System.currentTimeMillis();
            inventory += plan.inventoryUnits;
            dropped += plan.droppedUnits;
            failed += plan.failedUnits;
            receipts.add(toReceipt(plan));
            try {
                if (mysql) {
                    updateShareMysql(packetId, plan);
                } else {
                    updateShareLocal(packetId, plan);
                }
            } catch (Throwable t) {
                plugin.getLogger().warning("受限红包份额结果审计写回失败（不回滚已投放物品，不重试）packet=" + packetId + ": " + t);
            }
        }
        long completed = System.currentTimeMillis();
        String grantStatus = failed > 0 ? ((inventory + dropped) > 0 ? "PARTIAL" : "FAILED") : "COMPLETED";
        try {
            if (mysql) {
                updateGrantMysql(packetId, allocated, inventory, dropped, failed, grantStatus, completed);
            } else {
                updateGrantLocal(packetId, allocated, inventory, dropped, failed, grantStatus, completed);
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("受限红包汇总审计写回失败（投放结果以本次回执为准，不重试）packet=" + packetId + ": " + t);
        }
        return new RestrictedPacketResult(true, null, null, packetId, check.totalUnits, eligibleCount, shares,
                allocated, inventory, dropped, failed, receipts, ignored);
    }

    private PacketRecipientReceipt toReceipt(PlannedRecipient plan) {
        return new PacketRecipientReceipt(plan.uuid, plan.name, plan.status, plan.allocatedUnits, plan.items.size(),
                plan.inventoryUnits, plan.droppedUnits, plan.failedUnits, plan.summaries, plan.errorCode, plan.errorMessage);
    }

    private static String plain(String value) {
        if (value == null) {
            return "";
        }
        String clean = ChatColor.stripColor(value);
        return clean == null ? "" : clean;
    }

    // ------------------------------------------------------------------ MySQL 审计
    private void persistMysql(final String packetId, final String namespace, final String description,
            final boolean lucky, final int totalUnits, final int eligibleCount, final int shares,
            final int allocated, final List<PlannedRecipient> plans, final long now) throws Exception {
        final GroupDatabase db = plugin.getGroup().getDatabase();
        db.transaction(new GroupDatabase.SqlFunction<Void>() {
            @Override
            public Void apply(Connection c) throws Exception {
                String sql = "INSERT INTO " + db.table("packet_grants") + " (packet_id,group_id,namespace,description,lucky,total_units,"
                        + "eligible_count,shares,allocated_units,inventory_units,dropped_units,failed_units,status,created_at,updated_at,completed_at)"
                        + " VALUES (?,?,?,?,?,?,?,?,?,0,0,0,'allocating',?,?,0)";
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    ps.setString(1, packetId);
                    ps.setString(2, plugin.getGroup().getGroupId());
                    ps.setString(3, namespace);
                    ps.setString(4, description);
                    ps.setInt(5, lucky ? 1 : 0);
                    ps.setInt(6, totalUnits);
                    ps.setInt(7, eligibleCount);
                    ps.setInt(8, shares);
                    ps.setInt(9, allocated);
                    ps.setLong(10, now);
                    ps.setLong(11, now);
                    ps.executeUpdate();
                }
                String shareSql = "INSERT INTO " + db.table("packet_shares") + " (packet_id,player_uuid,player_name,share_order,allocated_units,allocated_stacks,"
                        + "inventory_units,dropped_units,failed_units,status,items,item_summaries,delivered_at) VALUES (?,?,?,?,?,?,0,0,0,?,?,?,0)";
                try (PreparedStatement ps = c.prepareStatement(shareSql)) {
                    for (PlannedRecipient plan : plans) {
                        ps.setString(1, packetId);
                        ps.setString(2, plan.uuid.toString());
                        ps.setString(3, plan.name);
                        ps.setInt(4, plan.order);
                        ps.setInt(5, plan.allocatedUnits);
                        ps.setInt(6, plan.items.size());
                        ps.setString(7, plan.allocatedUnits > 0 ? "allocating" : "no_share");
                        ps.setString(8, AddonJson.toJson(plan.blobs));
                        ps.setString(9, AddonJson.toJson(plan.summaries));
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
                return null;
            }
        });
    }

    private void updateShareMysql(final String packetId, final PlannedRecipient plan) throws Exception {
        final GroupDatabase db = plugin.getGroup().getDatabase();
        db.transaction(new GroupDatabase.SqlFunction<Void>() {
            @Override
            public Void apply(Connection c) throws Exception {
                String sql = "UPDATE " + db.table("packet_shares") + " SET inventory_units=?,dropped_units=?,failed_units=?,status=?,"
                        + "error_code=?,error_message=?,delivered_at=? WHERE packet_id=? AND player_uuid=?";
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    ps.setInt(1, plan.inventoryUnits);
                    ps.setInt(2, plan.droppedUnits);
                    ps.setInt(3, plan.failedUnits);
                    ps.setString(4, plan.status.name().toLowerCase(java.util.Locale.ROOT));
                    ps.setString(5, plan.errorCode);
                    ps.setString(6, plan.errorMessage);
                    ps.setLong(7, plan.deliveredAt);
                    ps.setString(8, packetId);
                    ps.setString(9, plan.uuid.toString());
                    ps.executeUpdate();
                }
                return null;
            }
        });
    }

    private void updateGrantMysql(final String packetId, final int allocated, final int inventory,
            final int dropped, final int failed, final String status, final long completed) throws Exception {
        final GroupDatabase db = plugin.getGroup().getDatabase();
        final long now = System.currentTimeMillis();
        db.transaction(new GroupDatabase.SqlFunction<Void>() {
            @Override
            public Void apply(Connection c) throws Exception {
                String sql = "UPDATE " + db.table("packet_grants") + " SET allocated_units=?,inventory_units=?,dropped_units=?,"
                        + "failed_units=?,status=?,updated_at=?,completed_at=? WHERE packet_id=?";
                try (PreparedStatement ps = c.prepareStatement(sql)) {
                    ps.setInt(1, allocated);
                    ps.setInt(2, inventory);
                    ps.setInt(3, dropped);
                    ps.setInt(4, failed);
                    ps.setString(5, status.toLowerCase(java.util.Locale.ROOT));
                    ps.setLong(6, now);
                    ps.setLong(7, completed);
                    ps.setString(8, packetId);
                    ps.executeUpdate();
                }
                return null;
            }
        });
    }

    // ------------------------------------------------------------------ 本地 YAML 审计
    private void persistLocal(String packetId, String namespace, String description, boolean lucky,
            int totalUnits, int eligibleCount, int shares, int allocated, List<PlannedRecipient> plans, long now) {
        GameData.PacketGrant grant = new GameData.PacketGrant();
        grant.packetId = packetId;
        grant.namespace = namespace;
        grant.description = description == null ? "" : description;
        grant.lucky = lucky;
        grant.totalUnits = totalUnits;
        grant.eligibleCount = eligibleCount;
        grant.shares = shares;
        grant.allocatedUnits = allocated;
        grant.status = "ALLOCATING";
        grant.createdAt = now;
        grant.updatedAt = now;
        for (PlannedRecipient plan : plans) {
            GameData.PacketShare share = new GameData.PacketShare();
            share.playerUuid = plan.uuid.toString();
            share.playerName = plan.name;
            share.shareOrder = plan.order;
            share.allocatedUnits = plan.allocatedUnits;
            share.allocatedStacks = plan.items.size();
            share.status = plan.allocatedUnits > 0 ? "ALLOCATING" : ShareStatus.NO_SHARE.name();
            share.itemBlobs.addAll(plan.blobs);
            share.itemSummaries.addAll(plan.summaries);
            grant.sharesList.add(share);
        }
        plugin.getData().packetGrants.add(grant);
        plugin.getStore().save();
    }

    private GameData.PacketGrant findLocal(String packetId) {
        for (GameData.PacketGrant grant : plugin.getData().packetGrants) {
            if (packetId.equals(grant.packetId)) {
                return grant;
            }
        }
        return null;
    }

    private void updateShareLocal(String packetId, PlannedRecipient plan) {
        GameData.PacketGrant grant = findLocal(packetId);
        if (grant == null) {
            return;
        }
        for (GameData.PacketShare share : grant.sharesList) {
            if (plan.uuid.toString().equals(share.playerUuid)) {
                share.inventoryUnits = plan.inventoryUnits;
                share.droppedUnits = plan.droppedUnits;
                share.failedUnits = plan.failedUnits;
                share.status = plan.status.name();
                share.errorCode = plan.errorCode == null ? "" : plan.errorCode;
                share.errorMessage = plan.errorMessage == null ? "" : plan.errorMessage;
                share.deliveredAt = plan.deliveredAt;
                break;
            }
        }
        grant.updatedAt = System.currentTimeMillis();
        plugin.getStore().save();
    }

    private void updateGrantLocal(String packetId, int allocated, int inventory, int dropped, int failed,
            String status, long completed) {
        GameData.PacketGrant grant = findLocal(packetId);
        if (grant == null) {
            return;
        }
        grant.allocatedUnits = allocated;
        grant.inventoryUnits = inventory;
        grant.droppedUnits = dropped;
        grant.failedUnits = failed;
        grant.status = status;
        grant.updatedAt = System.currentTimeMillis();
        grant.completedAt = completed;
        plugin.getStore().save();
    }
}
