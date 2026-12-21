package dev.dsmnh.horizon.gacha.command;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import dev.dsmnh.horizon.gacha.GachaSettings;
import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;
import dev.dsmnh.horizon.gacha.data.GameData;
import dev.dsmnh.horizon.gacha.data.PoolItem;
import dev.dsmnh.horizon.gacha.model.BuffPool;
import dev.dsmnh.horizon.gacha.model.DrawOutcome;
import dev.dsmnh.horizon.gacha.service.PoolItemService;
import dev.dsmnh.horizon.gacha.util.Text;
import dev.dsmnh.horizon.gacha.util.TimeText;

/** 管理命令 /ckadmin：定时抽卡、大乐透、奖池投稿审核与统计。 */
public final class BuffCommand implements CommandExecutor {

    private final HorizonGachaPlugin plugin;

    public BuffCommand(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage(status());
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        try {
            if ("help".equals(sub)) {
                help(sender);
            } else if ("status".equals(sub)) {
                sender.sendMessage(status());
            } else if ("on".equals(sub)) {
                turnOn(sender);
            } else if ("off".equals(sub)) {
                turnOff(sender);
            } else if ("now".equals(sub)) {
                now(sender);
            } else if ("clear".equals(sub)) {
                clear(sender);
            } else if ("log".equals(sub)) {
                log(sender);
            } else if ("rank".equals(sub)) {
                rank(sender);
            } else if ("time".equals(sub)) {
                time(sender);
            } else if ("extend".equals(sub)) {
                extend(sender, args);
            } else if ("end".equals(sub)) {
                end(sender);
            } else if ("target".equals(sub)) {
                target(sender, args);
            } else if ("afk".equals(sub)) {
                afk(sender, args);
            } else if ("lottery".equals(sub)) {
                lottery(sender, args);
            } else if ("cards".equals(sub)) {
                cards(sender, args);
            } else if ("card".equals(sub)) {
                card(sender, args);
            } else if ("stats".equals(sub)) {
                stats(sender);
            } else if ("group".equals(sub)) {
                group(sender, args);
            } else if ("reload".equals(sub)) {
                reload(sender);
            } else {
                sender.sendMessage(Text.c("&c[ckadmin] 未知子命令。"));
                help(sender);
            }
        } catch (NumberFormatException nfe) {
            sender.sendMessage(Text.c("&c[ckadmin] 参数不是有效数字，请检查用法。"));
        } catch (Throwable t) {
            plugin.getLogger().warning("执行 /ckadmin " + sub + " 失败: " + t);
            sender.sendMessage(Text.c("&c[ckadmin] 执行失败，请查看控制台日志。"));
        }
        return true;
    }

    private void help(CommandSender sender) {
        sender.sendMessage(Text.c("&6===== HorizonGacha /ckadmin 管理命令 ====="));
        sender.sendMessage(Text.c("&7/ckadmin status &8- &7显示目标、开关、AFK、倒计时和最近开奖"));
        sender.sendMessage(Text.c("&7/ckadmin on | off &8- &7开启 / 关闭定时开奖（不改变截止时间）"));
        sender.sendMessage(Text.c("&7/ckadmin now &8- &7立刻对目标手动开一次奖"));
        sender.sendMessage(Text.c("&7/ckadmin clear &8- &7清空目标当前所有药水效果"));
        sender.sendMessage(Text.c("&7/ckadmin log &8- &7查看最近 20 次开奖记录"));
        sender.sendMessage(Text.c("&7/ckadmin rank &8- &7在公屏播报欧皇榜"));
        sender.sendMessage(Text.c("&7/ckadmin time &8- &7查看本轮剩余时间"));
        sender.sendMessage(Text.c("&7/ckadmin extend [分钟] &8- &7延长活动，默认 "
                + plugin.getSettings().defaultExtendMinutes + " 分钟"));
        sender.sendMessage(Text.c("&7/ckadmin end &8- &7立刻结束本轮活动"));
        sender.sendMessage(Text.c("&7/ckadmin target <玩家名|auto> &8- &7指定目标或自动随机在线玩家"));
        sender.sendMessage(Text.c("&7/ckadmin afk [on|off] &8- &7查看或手动设置 AFK（挂机暂停开奖）"));
        sender.sendMessage(Text.c("&7/ckadmin lottery [start|draw] &8- &7查看大乐透 / 立即开新一期 / 立即开奖"));
        sender.sendMessage(Text.c("&7/ckadmin cards [页码] &8- &7分页查看两类奖池里的玩家投稿"));
        sender.sendMessage(Text.c("&7/ckadmin card remove <编号> &8- &7下架某条投稿并把物品退回投稿者"));
        sender.sendMessage(Text.c("&7/ckadmin stats &8- &7查看活动、奖池、红包与大乐透概览"));
        sender.sendMessage(Text.c("&7/ckadmin group [status|reconnect] &8- &7查看群组数据库与节点状态 / 重连数据库"));
        sender.sendMessage(Text.c("&7/ckadmin reload &8- &7重新读取 config.yml（不改动存档数据）"));
        sender.sendMessage(Text.c("&7权限节点：horizongacha.admin（默认 OP）"));
    }

    private String targetText() {
        String t = plugin.getData().target;
        return t == null || t.trim().isEmpty() ? "未设置" : t.trim();
    }

    private String status() {
        GameData d = plugin.getData();
        GachaSettings s = plugin.getSettings();
        return "§6[ckadmin] §7目标 §f" + targetText() + " §7| " + (d.enabled ? "§a开启" : "§c关闭")
                + " §7| AFK：" + (d.afk ? "§e是（挂机不开奖）" : "§a否")
                + " §7| 内置池 §e" + BuffPool.all().size() + "§7 条 | 玩家投稿 §e"
                + plugin.getPoolItems().all().size() + "§7 格 | 每 §e" + s.intervalSeconds + "s§7 开 1 次"
                + " §7| 时长 §e" + s.durationSeconds + "s§7 | " + plugin.getGacha().leftText()
                + " §7| 已开 §e" + d.count + "§7 次 | 最近 "
                + (d.last == null || d.last.isEmpty() ? "§7尚未开奖" : "§f" + d.last);
    }

    private void turnOn(CommandSender sender) {
        if (plugin.getGacha().leftMillis() <= 0L) {
            sender.sendMessage(Text.c("&c[ckadmin] 活动已结束，用 /ckadmin extend "
                    + plugin.getSettings().defaultExtendMinutes + " 续场"));
            return;
        }
        plugin.getGacha().setEnabled(true);
        sender.sendMessage(Text.c("&a[ckadmin] 已开启§r ") + status());
    }

    private void turnOff(CommandSender sender) {
        plugin.getGacha().setEnabled(false);
        sender.sendMessage(Text.c("&c[ckadmin] 已关闭§r（已中的 buff 最多再持续 "
                + plugin.getSettings().durationSeconds + " 秒）"));
    }

    private void now(CommandSender sender) {
        DrawOutcome outcome = plugin.getGacha().manualApply("手动");
        if (outcome == null) {
            sender.sendMessage(Text.c("&c[ckadmin] 无法开奖：" + failureReason()));
            return;
        }
        sender.sendMessage(Text.c("&a[ckadmin] 抽到 [" + outcome.tier().getLabel() + "] "
                + outcome.name() + "，已生效§r"));
    }

    private String failureReason() {
        GameData d = plugin.getData();
        if (plugin.getGacha().leftMillis() <= 0L) {
            return "活动已结束（/ckadmin extend 续场）";
        }
        if (d.afk) {
            return "目标处于 AFK 状态，已暂停开奖";
        }
        if (plugin.getGacha().findTargetPlayer() == null) {
            return d.target == null || d.target.trim().isEmpty() ? "尚未设置目标（/ckadmin target <玩家名|auto>）"
                    : "目标 " + d.target + " 不在线";
        }
        return "目标不在线 / AFK / 活动已结束";
    }

    private void clear(CommandSender sender) {
        Player target = plugin.getGacha().findTargetPlayer();
        if (target == null) {
            sender.sendMessage(Text.c("&c[ckadmin] 目标 " + targetText() + " 不在线"));
            return;
        }
        plugin.getGacha().dispatch("effect " + target.getName() + " clear");
        sender.sendMessage(Text.c("&e[ckadmin] 已清空（若开关仍开着，最多 "
                + plugin.getSettings().intervalSeconds + "s 后再开奖）"));
    }

    private void log(CommandSender sender) {
        List<String> history = plugin.getData().history;
        sender.sendMessage(Text.c("&6[ckadmin] 最近 " + history.size() + " 次开奖：§r"));
        for (String line : history) {
            sender.sendMessage("  " + line);
        }
    }

    private void rank(CommandSender sender) {
        plugin.getBoard().broadcast();
        sender.sendMessage(Text.c("&a[ckadmin] 欧皇榜已发到公屏§r（共 " + plugin.getBoard().all().size() + " 人上榜）"));
    }

    private void time(CommandSender sender) {
        long left = plugin.getGacha().leftMillis();
        sender.sendMessage(Text.c("&6[ckadmin] 本轮" + (left <= 0L ? "已结束，剩余 00:00"
                : "剩余时间，" + plugin.getGacha().leftText()) + "§r"));
    }

    private void extend(CommandSender sender, String[] args) {
        int minutes = plugin.getSettings().defaultExtendMinutes;
        if (args.length >= 2) {
            minutes = Integer.parseInt(args[1]);
        }
        if (minutes <= 0) {
            sender.sendMessage(Text.c("&c[ckadmin] 分钟数必须是正整数。用法：/ckadmin extend [分钟]"));
            return;
        }
        plugin.getGacha().extend(minutes);
        sender.sendMessage(Text.c("&a[ckadmin] 活动延长 " + minutes + " 分钟，结束时间 "
                + TimeText.clock(plugin.getData().deadline) + "，" + plugin.getGacha().leftText() + "§r"));
    }

    private void end(CommandSender sender) {
        plugin.getGacha().endRound();
        sender.sendMessage(Text.c("&a[ckadmin] 已结束本轮活动 ") + status());
    }

    private void target(CommandSender sender, String[] args) {
        if (args.length < 2) {
            sender.sendMessage(Text.c("&c[ckadmin] 用法：/ckadmin target <玩家名|auto>"));
            return;
        }
        String name = args[1].trim();
        if (name.isEmpty() || name.length() > 16) {
            sender.sendMessage(Text.c("&c[ckadmin] 玩家名不合法。用法：/ckadmin target <玩家名|auto>"));
            return;
        }
        plugin.getGacha().setTarget(name);
        if ("auto".equalsIgnoreCase(name)) {
            sender.sendMessage(Text.c("&a[ckadmin] 目标已切换为自动：每次开奖随机选择一名在线玩家。"));
            return;
        }
        boolean online = plugin.getGacha().findTargetPlayer() != null;
        sender.sendMessage(Text.c("&a[ckadmin] 目标已切换为 " + name + (online ? "" : "  当前不在线")));
    }

    private void afk(CommandSender sender, String[] args) {
        GameData d = plugin.getData();
        if (args.length == 1) {
            sender.sendMessage(Text.c("&6[ckadmin] " + targetText() + " 当前 AFK："
                    + (d.afk ? "是（不开奖）" : "否（正常开奖）")
                    + " · 可用 /ckadmin afk on|off 手动覆盖"));
            return;
        }
        String arg = args[1].toLowerCase(Locale.ROOT);
        if ("on".equals(arg)) {
            plugin.getGacha().setAfk(true);
            sender.sendMessage(Text.c("&e[ckadmin] 已手动标记 " + targetText() + " 为 AFK，暂停开奖§r"));
        } else if ("off".equals(arg)) {
            plugin.getGacha().setAfk(false);
            DrawOutcome outcome = plugin.getGacha().onAfkCleared();
            sender.sendMessage(Text.c("&a[ckadmin] 已解除 AFK 标记§r"
                    + (outcome != null ? "，立刻抽到 " + outcome.name() : "，下一个周期开始开奖")));
        } else {
            sender.sendMessage(Text.c("&c[ckadmin] 用法：/ckadmin afk [on|off]"));
        }
    }

    private void lottery(CommandSender sender, String[] args) {
        long now = System.currentTimeMillis();
        if (args.length == 1) {
            sender.sendMessage(plugin.getLottery().statusLine(now));
            return;
        }
        String arg = args[1].toLowerCase(Locale.ROOT);
        if ("start".equals(arg)) {
            plugin.getLottery().initRound(now, true);
            sender.sendMessage(Text.c("&a[ckadmin] 已开启第 " + plugin.getLottery().currentRoundNo()
                    + " 期大乐透，" + plugin.getSettings().lotteryPeriodHours + " 小时后开奖§r"));
        } else if ("draw".equals(arg)) {
            plugin.getLottery().draw(now);
            sender.sendMessage(Text.c("&a[ckadmin] 已强制开奖，下一期已排期§r"));
        } else {
            sender.sendMessage(Text.c("&c[ckadmin] 用法：/ckadmin lottery [start|draw]"));
        }
    }

    private void cards(CommandSender sender, String[] args) {
        int page = 1;
        if (args.length >= 2) {
            page = Integer.parseInt(args[1]);
        }
        List<PoolItem> all = new ArrayList<PoolItem>(plugin.getPoolItems().all());
        java.util.Collections.sort(all, new java.util.Comparator<PoolItem>() {
            @Override
            public int compare(PoolItem a, PoolItem b) {
                return Long.compare(a.id, b.id);
            }
        });
        int size = 8;
        int pages = Math.max(1, (all.size() + size - 1) / size);
        if (page < 1) {
            page = 1;
        }
        if (page > pages) {
            page = pages;
        }
        sender.sendMessage(Text.c("&6[ckadmin] 奖池投稿列表（第 " + page + "/" + pages + " 页，共 "
                + all.size() + " 格）"));
        int start = (page - 1) * size;
        for (int i = start; i < all.size() && i < start + size; i++) {
            PoolItem item = all.get(i);
            sender.sendMessage(Text.c("&7#" + item.id + " §e" + PoolItemService.channelLabel(item.channel)
                    + "§7 " + item.tier.getDisplay() + " §f" + item.describe() + " §7投稿者 §f" + item.donorName
                    + " §7命中率 §e" + PoolItemService.formatPercent(plugin.getPoolItems().probability(item))));
        }
        if (all.isEmpty()) {
            sender.sendMessage(Text.c("&7当前没有玩家投稿。"));
        }
        if (pages > 1) {
            sender.sendMessage(Text.c("&7翻页：/ckadmin cards <页码>"));
        }
    }

    private void card(CommandSender sender, String[] args) {
        if (args.length < 3 || !"remove".equalsIgnoreCase(args[1])) {
            sender.sendMessage(Text.c("&c[ckadmin] 用法：/ckadmin card remove <编号>"));
            return;
        }
        long id = Long.parseLong(args[2]);
        PoolItem removed = plugin.getPoolItems().adminRemove(id);
        if (removed == null) {
            sender.sendMessage(Text.c("&c[ckadmin] 找不到编号为 " + id + " 的投稿。"));
            return;
        }
        sender.sendMessage(Text.c("&a[ckadmin] 已下架投稿 #" + id + "：" + removed.describe()
                + "（投稿者 " + removed.donorName + "），物品已退回或记录待退。"));
    }

    private void stats(CommandSender sender) {
        GameData d = plugin.getData();
        int gacha = plugin.getPoolItems().countChannel(PoolItem.CHANNEL_GACHA);
        int lottery = plugin.getPoolItems().countChannel(PoolItem.CHANNEL_LOTTERY);
        int activeEnvelopes = plugin.getRedEnvelopes().activeCount();
        sender.sendMessage(Text.c("&6===== HorizonGacha 概览 ====="));
        sender.sendMessage(Text.c("&7目标：&f" + targetText() + " &7| 活动：" + (d.enabled ? "&a开启" : "&c关闭")
                + " &7| 已开奖 &e" + d.count + "&7 次"));
        sender.sendMessage(Text.c("&7抽卡池玩家投稿：&e" + gacha + "&7 格 | 大乐透池玩家投稿：&e" + lottery + "&7 格"));
        sender.sendMessage(Text.c("&7红包：可抢 &e" + activeEnvelopes + "&7 个 | 总记录 &e" + d.envelopes.size() + "&7 条"));
        sender.sendMessage(Text.c("&7大乐透：第 &e" + plugin.getLottery().currentRoundNo() + "&7 期 | 报名 &e" + plugin.getLottery().enteredCount() + "&7 人"));
        sender.sendMessage(Text.c("&7待退投稿物品：&e" + (plugin.getGroup().isActive() ? plugin.getGroup().pendingAwardCount() : d.pendingItems.size()) + "&7 条"));
        if (plugin.getSettings().groupEnabled) {
            sender.sendMessage(Text.c("&7群组模式：" + (plugin.getGroup().isActive() ? "&a已连接" : "&c未连接")
                    + " &7| group-id &f" + plugin.getSettings().groupId + " &7| server-id &f" + plugin.getSettings().serverId));
        }
    }

    private void group(CommandSender sender, String[] args) {
        if (args.length >= 2 && "reconnect".equalsIgnoreCase(args[1])) {
            if (!plugin.getSettings().groupEnabled) {
                sender.sendMessage(Text.c("&c[ckadmin] 群组模式未开启，请先在 config.yml 的 group.enabled 设为 true 并重启。"));
                return;
            }
            plugin.getGroup().reconnect();
            sender.sendMessage(Text.c("&a[ckadmin] 已尝试重新连接群组数据库。"));
        }
        for (String line : plugin.getGroup().statusLines()) {
            sender.sendMessage(Text.c("&6[ckadmin] &7" + line));
        }
        if (!plugin.getSettings().groupEnabled) {
            sender.sendMessage(Text.c("&7当前为单服模式；群组设置修改后需要重启服务端生效。"));
        }
    }

    private void reload(CommandSender sender) {
        plugin.reloadGachaSettings();
        sender.sendMessage(Text.c("&a[ckadmin] 配置已重新读取（存档数据没有重载）。"));
    }
}
