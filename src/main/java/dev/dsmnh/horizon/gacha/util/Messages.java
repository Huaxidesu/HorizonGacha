package dev.dsmnh.horizon.gacha.util;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;

/** 从插件数据目录 messages/&lt;style&gt;.yml 读取可配置文案，默认鲸鱼娘，也提供中性文案。 */
public final class Messages {

    private final HorizonGachaPlugin plugin;
    private Map<String, Object> active = new HashMap<String, Object>();
    private Map<String, Object> defaults = new HashMap<String, Object>();
    private String style = "whale";

    public Messages(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
    }

    public String getStyle() {
        return style;
    }

    public void load() {
        style = plugin.getSettings().messageStyle;
        if (style == null || style.trim().isEmpty()) {
            style = "whale";
        }
        style = style.trim();
        File dir = new File(plugin.getDataFolder(), "messages");
        if (!dir.exists() && !dir.mkdirs()) {
            plugin.getLogger().warning("无法创建文案目录: " + dir);
        }
        ensureBundled(dir, "whale");
        ensureBundled(dir, "neutral");
        File selected = new File(dir, style + ".yml");
        if (!selected.isFile()) {
            ensureBundled(dir, style);
        }
        defaults = loadBundled(style);
        if (defaults == null) {
            defaults = loadBundled("whale");
        }
        if (selected.isFile()) {
            try {
                active = flatten(YamlConfiguration.loadConfiguration(selected));
            } catch (Throwable t) {
                plugin.getLogger().warning("读取文案文件 messages/" + style + ".yml 失败，已使用内置默认文案: " + t.getMessage());
                active = new HashMap<String, Object>();
            }
        } else {
            active = new HashMap<String, Object>();
            plugin.getLogger().warning("未找到文案文件 messages/" + style + ".yml，已回退到内置默认文案");
        }
        if (defaults == null) {
            defaults = new HashMap<String, Object>();
        }
        plugin.getLogger().info("已加载文案风格: " + style + "（messages/" + style + ".yml）");
    }

    private void ensureBundled(File dir, String name) {
        File target = new File(dir, name + ".yml");
        if (target.isFile()) {
            return;
        }
        try {
            copyFromJar("messages/" + name + ".yml", target);
        } catch (Throwable t) {
            plugin.getLogger().warning("写出默认文案 messages/" + name + ".yml 失败: " + t);
        }
    }

    private Map<String, Object> loadBundled(String name) {
        JarFile jar = null;
        InputStream in = null;
        Reader reader = null;
        try {
            jar = new JarFile(plugin.getPluginFile());
            JarEntry entry = jar.getJarEntry("messages/" + name + ".yml");
            if (entry == null) {
                return null;
            }
            in = jar.getInputStream(entry);
            reader = new InputStreamReader(in, StandardCharsets.UTF_8);
            YamlConfiguration config = new YamlConfiguration();
            config.load(reader);
            return flatten(config);
        } catch (Throwable t) {
            plugin.getLogger().warning("读取内置文案 messages/" + name + ".yml 失败: " + t);
            return null;
        } finally {
            if (reader != null) {
                try { reader.close(); } catch (Throwable ignored) { }
            }
            if (jar != null) {
                try { jar.close(); } catch (Throwable ignored) { }
            }
        }
    }

    private void copyFromJar(String resource, File target) throws Exception {
        JarFile jar = null;
        InputStream in = null;
        try {
            jar = new JarFile(plugin.getPluginFile());
            JarEntry entry = jar.getJarEntry(resource);
            if (entry == null) {
                throw new IllegalStateException("jar 内缺少 " + resource);
            }
            in = jar.getInputStream(entry);
            Files.copy(in, target.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } finally {
            if (in != null) {
                try { in.close(); } catch (Throwable ignored) { }
            }
            if (jar != null) {
                try { jar.close(); } catch (Throwable ignored) { }
            }
        }
    }

    private static Map<String, Object> flatten(YamlConfiguration config) {
        Map<String, Object> out = new HashMap<String, Object>();
        for (String key : config.getKeys(true)) {
            if (config.isConfigurationSection(key)) {
                continue;
            }
            out.put(key, config.get(key));
        }
        return out;
    }

    public boolean has(String key) {
        return active.containsKey(key) || defaults.containsKey(key);
    }

    public String get(String key, Object... pairs) {
        Object value = active.get(key);
        if (value == null) {
            value = defaults.get(key);
        }
        if (value == null) {
            plugin.getLogger().warning("缺少文案键: " + key);
            return "&c[missing message: " + key + "]";
        }
        return Text.c(format(String.valueOf(value), pairs));
    }

    public List<String> list(String key, Object... pairs) {
        Object value = active.get(key);
        if (value == null || (value instanceof List && ((List<?>) value).isEmpty())) {
            value = defaults.get(key);
        }
        List<String> out = new ArrayList<String>();
        if (value instanceof List) {
            for (Object line : (List<?>) value) {
                out.add(Text.c(format(String.valueOf(line), pairs)));
            }
        } else if (value instanceof String) {
            for (String line : String.valueOf(value).split("\\n")) {
                out.add(Text.c(format(line, pairs)));
            }
        }
        if (out.isEmpty()) {
            plugin.getLogger().warning("缺少文案列表键: " + key);
        }
        return out;
    }

    public void send(CommandSender target, String key, Object... pairs) {
        if (target != null) {
            target.sendMessage(get(key, pairs));
        }
    }

    public void sendLines(CommandSender target, String key, Object... pairs) {
        if (target != null) {
            for (String line : list(key, pairs)) {
                target.sendMessage(line);
            }
        }
    }

    public void broadcast(String key, Object... pairs) {
        Bukkit.broadcastMessage(get(key, pairs));
    }

    private static String format(String text, Object... pairs) {
        String out = text;
        if (pairs != null) {
            for (int i = 0; i + 1 < pairs.length; i += 2) {
                out = out.replace("{" + String.valueOf(pairs[i]) + "}", String.valueOf(pairs[i + 1]));
            }
        }
        return out;
    }
}
