package dev.dsmnh.horizon.gacha.service;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.dsmnh.horizon.gacha.api.BonusSourceType;
import dev.dsmnh.horizon.gacha.api.DrawOutcomeKind;
import dev.dsmnh.horizon.gacha.api.DrawReceipt;

/** 附属接口数据库字段的兼容 JSON 编解码；不依赖 CraftBukkit 内部 Gson 包名。 */
public final class AddonJson {
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private AddonJson() {
    }

    public static String toJson(Object value) {
        return GSON.toJson(value);
    }

    public static String receiptsToJson(List<DrawReceipt> receipts) {
        JsonArray arr = new JsonArray();
        for (DrawReceipt r : receipts) {
            JsonObject o = new JsonObject();
            o.addProperty("index", Integer.valueOf(r.index));
            o.addProperty("sourceType", r.sourceType == null ? null : r.sourceType.name());
            o.addProperty("delivered", Boolean.valueOf(r.delivered));
            o.addProperty("outcomeKind", r.outcomeKind == null ? null : r.outcomeKind.name());
            o.addProperty("tier", r.tier);
            o.addProperty("displayName", r.displayName);
            o.addProperty("submissionItem", Boolean.valueOf(r.submissionItem));
            o.addProperty("fallback", Boolean.valueOf(r.fallback));
            o.addProperty("errorCode", r.errorCode);
            o.addProperty("errorMessage", r.errorMessage);
            o.addProperty("completedAt", Long.valueOf(r.completedAt));
            arr.add(o);
        }
        return GSON.toJson(arr);
    }

    public static List<DrawReceipt> receiptsFromJson(String json) {
        List<DrawReceipt> out = new ArrayList<DrawReceipt>();
        if (json == null || json.trim().isEmpty()) {
            return out;
        }
        try {
            JsonElement root = new JsonParser().parse(json);
            if (root == null || !root.isJsonArray()) {
                return out;
            }
            for (JsonElement element : root.getAsJsonArray()) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject o = element.getAsJsonObject();
                BonusSourceType source = enumOrNull(BonusSourceType.class, string(o, "sourceType"));
                DrawOutcomeKind kind = enumOrNull(DrawOutcomeKind.class, string(o, "outcomeKind"));
                out.add(new DrawReceipt(integer(o, "index"), source, bool(o, "delivered"), kind,
                        string(o, "tier"), string(o, "displayName"), bool(o, "submissionItem"), bool(o, "fallback"),
                        string(o, "errorCode"), string(o, "errorMessage"), longValue(o, "completedAt")));
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static <T extends Enum<T>> T enumOrNull(Class<T> type, String value) {
        if (value == null) {
            return null;
        }
        try {
            return Enum.valueOf(type, value);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static String string(JsonObject o, String key) {
        JsonElement e = o.get(key);
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }

    private static boolean bool(JsonObject o, String key) {
        try {
            JsonElement e = o.get(key);
            return e != null && !e.isJsonNull() && e.getAsBoolean();
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static int integer(JsonObject o, String key) {
        try {
            JsonElement e = o.get(key);
            return e == null || e.isJsonNull() ? 0 : e.getAsInt();
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private static long longValue(JsonObject o, String key) {
        try {
            JsonElement e = o.get(key);
            return e == null || e.isJsonNull() ? 0L : e.getAsLong();
        } catch (Throwable ignored) {
            return 0L;
        }
    }
}
