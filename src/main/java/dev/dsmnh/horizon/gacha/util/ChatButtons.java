package dev.dsmnh.horizon.gacha.util;

import java.util.ArrayList;
import java.util.List;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

/** 生成 1.7.10 客户端可点击的聊天 JSON（tellraw），按钮执行指定命令；把 § 颜色码转成 JSON 样式。 */
public final class ChatButtons {

    private static final String[] COLORS = {
            "black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple", "gold", "gray",
            "dark_gray", "blue", "green", "aqua", "red", "light_purple", "yellow", "white"
    };

    private ChatButtons() {
    }

    private static final class Style {
        String color;
        boolean bold;
        boolean italic;
        boolean underlined;
        boolean strikethrough;
        boolean obfuscated;
    }

    private static List<String> components(String legacy) {
        List<String> out = new ArrayList<String>();
        Style st = new Style();
        StringBuilder sb = new StringBuilder();
        String raw = legacy == null ? "" : legacy;
        int i = 0;
        while (i < raw.length()) {
            char c = raw.charAt(i);
            if (c == '§' && i + 1 < raw.length()) {
                char code = Character.toLowerCase(raw.charAt(i + 1));
                if (sb.length() > 0) {
                    out.add(component(sb.toString(), st, null, null));
                    sb.setLength(0);
                }
                if (code >= '0' && code <= '9') {
                    reset(st);
                    st.color = COLORS[code - '0'];
                } else if (code >= 'a' && code <= 'f') {
                    reset(st);
                    st.color = COLORS[code - 'a' + 10];
                } else if (code == 'k') {
                    st.obfuscated = true;
                } else if (code == 'l') {
                    st.bold = true;
                } else if (code == 'm') {
                    st.strikethrough = true;
                } else if (code == 'n') {
                    st.underlined = true;
                } else if (code == 'o') {
                    st.italic = true;
                } else if (code == 'r') {
                    reset(st);
                } else {
                    sb.append(c).append(raw.charAt(i + 1));
                }
                i += 2;
            } else {
                sb.append(c);
                i++;
            }
        }
        if (sb.length() > 0) {
            out.add(component(sb.toString(), st, null, null));
        }
        if (out.isEmpty()) {
            out.add(component("", new Style(), null, null));
        }
        return out;
    }

    private static void reset(Style st) {
        st.color = null;
        st.bold = false;
        st.italic = false;
        st.underlined = false;
        st.strikethrough = false;
        st.obfuscated = false;
    }

    private static String component(String text, Style st, String command, String hover) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"text\":\"").append(escape(text)).append("\"");
        if (st.color != null) {
            sb.append(",\"color\":\"").append(st.color).append("\"");
        }
        if (st.bold) {
            sb.append(",\"bold\":true");
        }
        if (st.italic) {
            sb.append(",\"italic\":true");
        }
        if (st.underlined) {
            sb.append(",\"underlined\":true");
        }
        if (st.strikethrough) {
            sb.append(",\"strikethrough\":true");
        }
        if (st.obfuscated) {
            sb.append(",\"obfuscated\":true");
        }
        if (command != null) {
            sb.append(",\"clickEvent\":{\"action\":\"run_command\",\"value\":\"").append(escape(command)).append("\"}");
            sb.append(",\"hoverEvent\":{\"action\":\"show_text\",\"value\":{\"text\":\"").append(escape(hover)).append("\"}}");
        }
        sb.append("}");
        return sb.toString();
    }

    public static String json(String text, String buttonLabel, String command) {
        return json(text, buttonLabel, command, "点击执行 " + command);
    }

    /** 使用调用方提供的纯文本悬停说明。 */
    public static String json(String text, String buttonLabel, String command, String hover) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"text\":\"\",\"extra\":[");
        boolean first = true;
        for (String part : components(text)) {
            if (!first) {
                sb.append(",");
            }
            sb.append(part);
            first = false;
        }
        sb.append(",");
        // 按钮前补一个空格，并把点击/悬停事件挂到按钮的每一段文字上。
        List<String> buttonParts = components(" " + buttonLabel);
        for (int i = 0; i < buttonParts.size(); i++) {
            String part = buttonParts.get(i);
            String withEvents = part.substring(0, part.length() - 1)
                    + ",\"clickEvent\":{\"action\":\"run_command\",\"value\":\"" + escape(command) + "\"}"
                    + ",\"hoverEvent\":{\"action\":\"show_text\",\"value\":{\"text\":\"" + escape(hover) + "\"}}}";
            if (i > 0) {
                sb.append(",");
            }
            sb.append(withEvents);
        }
        sb.append("]}");
        return sb.toString();
    }

    public static void broadcastJson(String json) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            sendJson(player, json);
        }
    }

    public static void sendJson(Player player, String json) {
        if (player == null || !player.isOnline()) {
            return;
        }
        try {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "tellraw " + player.getName() + " " + json);
        } catch (Throwable ignored) {
        }
    }

    public static void broadcastWithButton(String text, String buttonLabel, String command) {
        broadcastJson(json(text, buttonLabel, command));
    }

    public static void broadcastWithButton(String text, String buttonLabel, String command, String hover) {
        broadcastJson(json(text, buttonLabel, command, hover));
    }

    public static String escape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "");
    }
}
