package dev.dsmnh.horizon.gacha.listener;

import java.io.File;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

import org.bukkit.Bukkit;

import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.GameData;

/**
 * 通过日志行 “玩家 is now AFK / is no longer AFK” 判断目标是否挂机。
 * 继续读 logs/latest.log 的新增内容，并保留 /ckadmin afk on|off 手动开关。
 */
public final class AfkTracker {

    private static final int TAIL_BYTES = 256 * 1024;

    private final HorizonGachaPlugin plugin;
    private File logFile;
    private long position;
    private String pending = "";
    private String watchedTarget = "";
    private boolean broken;

    public AfkTracker(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
    }

    public void init() {
        logFile = resolveLogFile();
        if (logFile == null) {
            plugin.getLogger().info("未找到 logs/latest.log，自动 AFK 检测停用（仍可用 /ckadmin afk on|off）");
            broken = true;
            return;
        }
        watchedTarget = plugin.getData().target == null ? "" : plugin.getData().target;
        position = Math.max(0L, logFile.length() - TAIL_BYTES);
        StringBuilder tail = new StringBuilder();
        readFromPosition(tail);
        String tailText = tail.toString();
        int lastNl = tailText.lastIndexOf('\n');
        pending = lastNl >= 0 ? tailText.substring(lastNl + 1) : tailText;
        Boolean state = parseStateFromTail(tailText, watchedTarget);
        boolean nowAfk = state != null && state.booleanValue();
        if (nowAfk != plugin.getData().afk) {
            plugin.getData().afk = nowAfk;
            plugin.getLogger().info("从日志恢复 AFK 状态: " + watchedTarget + " = " + nowAfk);
            plugin.getStore().save();
        }
    }

    private File resolveLogFile() {
        try {
            File worldContainer = plugin.getServer().getWorldContainer();
            File a = new File(worldContainer, "logs/latest.log");
            if (a.isFile()) {
                return a;
            }
            File b = new File(worldContainer.getParentFile(), "logs/latest.log");
            if (b.isFile()) {
                return b;
            }
        } catch (Throwable ignored) {
        }
        File c = new File("logs/latest.log");
        return c.isFile() ? c : null;
    }

    private void readFromPosition(StringBuilder out) {
        try {
            long length = logFile.length();
            if (length <= position) {
                return;
            }
            RandomAccessFile raf = new RandomAccessFile(logFile, "r");
            try {
                raf.seek(position);
                byte[] buffer = new byte[64 * 1024];
                while (position < length) {
                    int want = (int) Math.min(buffer.length, length - position);
                    int read = raf.read(buffer, 0, want);
                    if (read < 0) {
                        break;
                    }
                    out.append(new String(buffer, 0, read, StandardCharsets.UTF_8));
                    position += read;
                }
            } finally {
                raf.close();
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("读取日志失败（AFK 检测）: " + t);
        }
    }

    private Boolean parseStateFromTail(String text, String target) {
        if (target == null || target.isEmpty()) {
            return null;
        }
        String nowMarker = " " + target + " is now AFK";
        String backMarker = " " + target + " is no longer AFK";
        Boolean state = null;
        for (String line : text.split("\n")) {
            if (line.contains(nowMarker) || line.contains(target + " is now AFK")) {
                state = Boolean.TRUE;
            } else if (line.contains(backMarker) || line.contains(target + " is no longer AFK")) {
                state = Boolean.FALSE;
            }
        }
        return state;
    }

    /** 管理员切换目标后调用：重新从头扫描目标状态。 */
    public void reset() {
        if (broken || logFile == null) {
            return;
        }
        watchedTarget = plugin.getData().target == null ? "" : plugin.getData().target;
        pending = "";
        position = Math.max(0L, logFile.length() - TAIL_BYTES);
        StringBuilder tail = new StringBuilder();
        readFromPosition(tail);
        String tailText = tail.toString();
        int lastNl = tailText.lastIndexOf('\n');
        pending = lastNl >= 0 ? tailText.substring(lastNl + 1) : tailText;
        Boolean state = parseStateFromTail(tailText, watchedTarget);
        plugin.getData().afk = state != null && state.booleanValue();
    }

    public void tick() {
        if (broken || logFile == null) {
            return;
        }
        try {
            long length = logFile.length();
            if (length < position) {
                position = 0L;
                pending = "";
            }
            if (length == position) {
                return;
            }
            StringBuilder chunk = new StringBuilder();
            long before = position;
            readFromPosition(chunk);
            if (position == before) {
                return;
            }
            pending += chunk.toString();
            int lastNl = pending.lastIndexOf('\n');
            if (lastNl < 0) {
                return;
            }
            String block = pending.substring(0, lastNl);
            pending = pending.substring(lastNl + 1);
            for (String line : block.split("\n")) {
                handleLine(line);
            }
        } catch (Throwable t) {
            plugin.getLogger().warning("处理 AFK 日志失败: " + t);
        }
    }

    private void handleLine(String line) {
        String target = plugin.getData().target;
        if (target == null || target.isEmpty()) {
            return;
        }
        boolean now = line.contains(target + " is now AFK");
        boolean back = line.contains(target + " is no longer AFK");
        if (now && !plugin.getData().afk) {
            plugin.getData().afk = true;
            plugin.getStore().save();
            plugin.getLogger().info(target + " 进入 AFK，暂停开奖");
        } else if (back && plugin.getData().afk) {
            plugin.getData().afk = false;
            plugin.getStore().save();
            plugin.getLogger().info(target + " 退出 AFK，恢复开奖");
            try {
                plugin.getGacha().onAfkCleared();
            } catch (Throwable t) {
                plugin.getLogger().warning("退出 AFK 后开奖失败: " + t);
            }
        }
    }

    public boolean isWatching() {
        return !broken && logFile != null;
    }
}
