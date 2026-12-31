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
import dev.dsmnh.horizon.gacha.group.GroupService;

/** 附属纯文本公告：只接受经过校验的 title/lines；远端事件仅由 Gacha 写、来源节点跳过。 */
public final class AnnouncementService {
    private final HorizonGachaPlugin plugin;

    public AnnouncementService(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
    }

    public AnnouncementReceipt announce(String namespace, Announcement announcement) {
        AddonValidation.Problem problem = AddonValidation.validateAnnouncement(announcement);
        if (problem != null) {
            return new AnnouncementReceipt(false, false, false, null, problem.code, problem.message);
        }
        String id = UUID.randomUUID().toString();
        String payload = encode(id, namespace, announcement);
        GroupService group = plugin.getGroup();
        boolean groupEnabled = group != null && group.isEnabled();
        if (announcement.suppressLocalBroadcast) {
            if (!groupEnabled) {
                return new AnnouncementReceipt(false, false, false, id, AddonValidation.GROUP_INACTIVE,
                        announcement.suppressLocalBroadcast ? "remote-only 公告要求群组模式已启用且已连接；不会回退本地广播" : "群组模式未启用");
            }
            if (!group.isActive()) {
                return new AnnouncementReceipt(false, false, false, id, AddonValidation.DATABASE_UNAVAILABLE,
                        "remote-only 公告需要群组数据库连接；当前不可用，不会回退本地广播");
            }
            boolean queued = group.enqueueAddonAnnouncement(payload);
            if (!queued) {
                return new AnnouncementReceipt(false, false, false, id, AddonValidation.DATABASE_UNAVAILABLE,
                        "远端公告事件写入失败；不会回退本地广播");
            }
            return new AnnouncementReceipt(true, false, true, id, null, null);
        }
        try {
            broadcastPlain(announcement);
        } catch (Throwable t) {
            plugin.getLogger().warning("附属纯文本公告本地广播失败: " + t);
            return new AnnouncementReceipt(false, false, false, id, AddonValidation.INTERNAL_ERROR,
                    "本地广播异常: " + t);
        }
        boolean remoteQueued = false;
        if (groupEnabled && group.isActive()) {
            try {
                remoteQueued = group.enqueueAddonAnnouncement(payload);
            } catch (Throwable t) {
                plugin.getLogger().warning("附属纯文本公告远端排队异常（本地已广播）: " + t);
            }
            if (!remoteQueued) {
                plugin.getLogger().warning("附属纯文本公告远端排队失败（本地已广播，accepted 仍为 true）");
            }
        }
        return new AnnouncementReceipt(true, true, remoteQueued, id, null, null);
    }

    private static void broadcastPlain(Announcement announcement) {
        if (announcement.title != null) {
            Bukkit.broadcastMessage(announcement.title);
        }
        for (String line : announcement.lines) {
            Bukkit.broadcastMessage(line);
        }
    }

    private static String encode(String id, String namespace, Announcement announcement) {
        JsonObject o = new JsonObject();
        o.addProperty("announcementId", id);
        o.addProperty("namespace", namespace);
        if (announcement.title != null) {
            o.addProperty("title", announcement.title);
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
            broadcastPlain(announcement);
        } catch (Throwable t) {
            plugin.getLogger().warning("忽略无法解析的远程附属公告: " + t);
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
