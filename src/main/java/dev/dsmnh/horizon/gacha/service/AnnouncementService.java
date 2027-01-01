package dev.dsmnh.horizon.gacha.service;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.bukkit.Bukkit;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.api.Announcement;
import dev.dsmnh.horizon.gacha.api.AnnouncementReceipt;
import dev.dsmnh.horizon.gacha.api.TeleportAnnouncementReceipt;
import dev.dsmnh.horizon.gacha.group.GroupService;
import dev.dsmnh.horizon.gacha.util.ChatButtons;

/** 附属纯文本公告：只接受经过校验的 title/lines；远端事件仅由 Gacha 写、来源节点跳过。 */
public final class AnnouncementService {
    private final HorizonGachaPlugin plugin;

    public AnnouncementService(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
    }

    public AnnouncementReceipt announce(String namespace, Announcement announcement) {
        TeleportAnnouncementReceipt r = deliver(namespace, announcement, null, 0L, null, null);
        return new AnnouncementReceipt(r.accepted, r.localBroadcast, r.remoteQueued, r.announcementId, r.errorCode, r.errorMessage);
    }

    /** v2：与普通公告走同一事件队列，但附带受限按钮；token 由 Gacha 生成，调用方不能传命令。 */
    public TeleportAnnouncementReceipt announceTeleport(String namespace, Announcement announcement, String token, long expiresAt, String label, String hover) {
        try {
            UUID.fromString(token);
        } catch (Throwable bad) {
            return TeleportAnnouncementReceipt.rejected(null, AddonValidation.INVALID_TELEPORT_TOKEN, "传送令牌格式非法");
        }
        if (expiresAt <= System.currentTimeMillis()) {
            return TeleportAnnouncementReceipt.rejected(null, "EXPIRED", "传送邀请已过期");
        }
        return deliver(namespace, announcement, token, expiresAt, label, hover);
    }

    private TeleportAnnouncementReceipt deliver(String namespace, Announcement announcement, String token, long expiresAt, String label, String hover) {
        AddonValidation.Problem problem = AddonValidation.validateAnnouncement(announcement);
        if (problem != null) {
            return TeleportAnnouncementReceipt.rejected(null, problem.code, problem.message);
        }
        String id = UUID.randomUUID().toString();
        String payload = encode(id, namespace, announcement, token, expiresAt, label, hover);
        GroupService group = plugin.getGroup();
        boolean groupEnabled = group != null && group.isEnabled();
        if (announcement.suppressLocalBroadcast) {
            if (!groupEnabled) {
                return TeleportAnnouncementReceipt.rejected(id, AddonValidation.GROUP_INACTIVE, "remote-only 公告要求群组模式已启用；不会回退本地广播");
            }
            if (!group.isActive()) {
                return TeleportAnnouncementReceipt.rejected(id, AddonValidation.DATABASE_UNAVAILABLE,
                        "remote-only 公告需要群组数据库连接；当前不可用，不会回退本地广播");
            }
            boolean queued = false;
            try {
                queued = group.enqueueAddonAnnouncement(payload);
            } catch (Throwable t) {
                plugin.getLogger().warning("远端附属公告事件写入异常: " + t);
            }
            if (!queued) {
                return TeleportAnnouncementReceipt.rejected(id, AddonValidation.DATABASE_UNAVAILABLE, "远端公告事件写入失败；不会回退本地广播");
            }
            return accepted(id, false, true, token, expiresAt);
        }
        try {
            broadcast(announcement, token, label, hover);
        } catch (Throwable t) {
            plugin.getLogger().warning("附属公告本地广播失败: " + t);
            return TeleportAnnouncementReceipt.rejected(id, AddonValidation.INTERNAL_ERROR, "本地广播异常: " + t);
        }
        boolean remoteQueued = false;
        if (groupEnabled && group.isActive()) {
            try {
                remoteQueued = group.enqueueAddonAnnouncement(payload);
            } catch (Throwable t) {
                plugin.getLogger().warning("附属公告远端排队异常（本地已广播）: " + t);
            }
            if (!remoteQueued) {
                plugin.getLogger().warning("附属公告远端排队失败（本地已广播，accepted 仍为 true）");
            }
        }
        return accepted(id, true, remoteQueued, token, expiresAt);
    }

    private static TeleportAnnouncementReceipt accepted(String id, boolean local, boolean remote, String token, long expiresAt) {
        return new TeleportAnnouncementReceipt(true, local, remote, id, null, null, token, expiresAt);
    }

    /** 纯文本按钮标签由 Gacha 统一套用节庆金框亮黄粗体；已有颜色的标签保持原样。 */
    static String displayButtonLabel(String label) {
        String value = label == null || label.isEmpty() ? "一键传送" : label;
        if (value.indexOf('§') < 0) { value = "§6§l【§e§l" + value + "§6§l】"; }
        return value;
    }

    private static void broadcast(Announcement announcement, String token, String label, String hover) {
        if (token == null) {
            broadcastPlain(announcement);
            return;
        }
        if (announcement.title != null) {
            Bukkit.broadcastMessage(announcement.title);
        }
        String command = "/horizonmobs tp " + token;
        for (int i = 0; i < announcement.lines.size(); i++) {
            String line = announcement.lines.get(i);
            if (i == announcement.lines.size() - 1) {
                // 附属插件提交的按钮标签是纯文本（不含 §）。裸文字追加在句尾极不显眼，
                // 统一渲染成金色括号、亮黄色粗体，确保玩家一眼认出可点击的传送按钮。
                ChatButtons.broadcastWithButton(line, displayButtonLabel(label), command, hover);
            } else {
                Bukkit.broadcastMessage(line);
            }
        }
    }

    private static void broadcastPlain(Announcement announcement) {
        if (announcement.title != null) {
            Bukkit.broadcastMessage(announcement.title);
        }
        for (String line : announcement.lines) {
            Bukkit.broadcastMessage(line);
        }
    }

    private static String encode(String id, String namespace, Announcement announcement, String token, long expiresAt, String label, String hover) {
        JsonObject o = new JsonObject();
        o.addProperty("announcementId", id);
        o.addProperty("namespace", namespace);
        if (announcement.title != null) {
            o.addProperty("title", announcement.title);
        }
        if (token != null) {
            o.addProperty("teleportToken", token);
            o.addProperty("teleportExpiresAt", expiresAt);
            o.addProperty("buttonLabel", label);
            o.addProperty("buttonHover", hover);
        }
        JsonArray lines = new JsonArray();
        for (String line : announcement.lines) {
            lines.add(new JsonPrimitive(line));
        }
        o.add("lines", lines);
        return AddonJson.toJson(o);
    }

    /** 远端节点只读解析并再次校验纯文本，随后仅调用本地聊天广播；异常负载安全忽略。 */
    public void handleRemoteAnnouncement(String payload) {
        if (!Bukkit.isPrimaryThread()) {
            plugin.getLogger().warning("忽略非主线程的远程附属公告处理请求");
            return;
        }
        try {
            JsonElement parsed = new JsonParser().parse(payload);
            if (parsed == null || !parsed.isJsonObject()) {
                plugin.getLogger().warning("忽略格式错误的远程附属公告：根节点不是对象");
                return;
            }
            JsonObject o = parsed.getAsJsonObject();
            String id = optString(o, "announcementId");
            String namespace = optString(o, "namespace");
            String title = optString(o, "title");
            if (id == null || id.isEmpty() || id.length() > 64 || !AddonValidation.validNamespace(namespace)) {
                plugin.getLogger().warning("忽略标识或命名空间非法的远程附属公告");
                return;
            }
            JsonElement linesElement = o.get("lines");
            if (linesElement == null || !linesElement.isJsonArray()) {
                plugin.getLogger().warning("忽略 lines 非法的远程附属公告 " + id);
                return;
            }
            List<String> lines = new ArrayList<String>();
            for (JsonElement line : linesElement.getAsJsonArray()) {
                if (line == null || line.isJsonNull() || !line.isJsonPrimitive()) {
                    plugin.getLogger().warning("忽略行类型非法的远程附属公告 " + id);
                    return;
                }
                lines.add(line.getAsString());
            }
            Announcement announcement = new Announcement(title, lines, false);
            AddonValidation.Problem problem = AddonValidation.validateAnnouncement(announcement);
            if (problem != null) {
                plugin.getLogger().warning("忽略未通过纯文本校验的远程附属公告 " + id + ": " + problem.message);
                return;
            }
            String token = optString(o, "teleportToken");
            if (token != null) {
                long expiresAt = optLong(o, "teleportExpiresAt", 0L);
                String label = optString(o, "buttonLabel");
                String hover = optString(o, "buttonHover");
                AddonValidation.Problem tp = AddonValidation.validateTeleportStyle(token, expiresAt, label, hover, System.currentTimeMillis());
                if (tp != null) {
                    plugin.getLogger().warning("忽略按钮参数非法的远程公告 " + id + ": " + tp.message);
                    token = null;
                }
            }
            if (token != null) {
                broadcast(announcement, token, optString(o, "buttonLabel"), optString(o, "buttonHover"));
            } else {
                broadcastPlain(announcement);
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("忽略无法解析的远程附属公告: " + t);
        }
    }

    private static long optLong(JsonObject o, String key, long fallback) {
        try {
            JsonElement e = o.get(key);
            return e != null && e.isJsonPrimitive() ? e.getAsLong() : fallback;
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static String optString(JsonObject o, String key) {
        JsonElement e = o.get(key);
        if (e == null || e.isJsonNull()) {
            return null;
        }
        if (!e.isJsonPrimitive()) {
            return null;
        }
        return e.getAsString();
    }
}
