package dev.dsmnh.horizon.gacha.command;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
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
import dev.dsmnh.horizon.gacha.util.Messages;
import dev.dsmnh.horizon.gacha.util.TimeText;

/** 管理命令 /ckadmin：定时抽卡、大乐透、奖池投稿审核、群组状态与统计。 */
public final class BuffCommand implements CommandExecutor {

    private final HorizonGachaPlugin plugin;

    public BuffCommand(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        Messages msg = plugin.getMessages();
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
                sender.sendMessage(msg.get("admin.unknown"));
                help(sender);
            }
        } catch (NumberFormatException nfe) {
            sender.sendMessage(msg.get("admin.bad_number"));
        } catch (Throwable t) {
            plugin.getLogger().warning("执行 /ckadmin " + sub + " 失败: " + t);
            sender.sendMessage(msg.get("admin.failed"));
        }
        return true;
    }

    private void help(CommandSender sender) {
        Messages msg = plugin.getMessages();
        sender.sendMessage(msg.get("admin.help.header"));
        for (String line : msg.list("admin.help.lines")) {
            sender.sendMessage(line);
        }
    }

    private String targetText() {
        String t = plugin.getData().target;
        return t == null || t.trim().isEmpty() ? plugin.getMessages().get("common.unset") : t.trim();
    }

    private String status() {
        Messages msg = plugin.getMessages();
        GameData d = plugin.getData();
        GachaSettings s = plugin.getSettings();
        return msg.get("admin.status.line", "target", targetText(),
                "state", d.enabled ? msg.get("common.on") : msg.get("common.off"),
                "afk", d.afk ? msg.get("common.yes_afk") : msg.get("common.no"),
                "builtin", BuffPool.all().size(), "cards", plugin.getPoolItems().all().size(),
                "interval", s.intervalSeconds, "duration", s.durationSeconds, "left", plugin.getGacha().leftText(),
                "count", d.count, "last", d.last == null || d.last.isEmpty() ? msg.get("admin.status.last_empty") : d.last);
    }

    private void turnOn(CommandSender sender) {
        Messages msg = plugin.getMessages();
        if (plugin.getGacha().leftMillis() <= 0L) {
            sender.sendMessage(msg.get("admin.on.ended", "minutes", plugin.getSettings().defaultExtendMinutes));
            return;
        }
        plugin.getGacha().setEnabled(true);
        sender.sendMessage(msg.get("admin.on.done") + " " + status());
    }

    private void turnOff(CommandSender sender) {
        plugin.getGacha().setEnabled(false);
        plugin.getMessages().send(sender, "admin.off.done", "duration", plugin.getSettings().durationSeconds);
    }

    private void now(CommandSender sender) {
        Messages msg = plugin.getMessages();
        DrawOutcome outcome = plugin.getGacha().manualApply("gacha.reason.manual");
        if (outcome == null) {
            sender.sendMessage(msg.get("admin.now.fail", "reason", failureReason()));
            return;
        }
        sender.sendMessage(msg.get("admin.now.success", "tier", outcome.tier().getLabel(), "name", outcome.name()));
    }

    private String failureReason() {
        Messages msg = plugin.getMessages();
        GameData d = plugin.getData();
        if (plugin.getGacha().leftMillis() <= 0L) {
            return msg.get("admin.fail.ended");
        }
        if (d.afk) {
            return msg.get("admin.fail.afk");
        }
        if (plugin.getGacha().findTargetPlayer() == null) {
            return d.target == null || d.target.trim().isEmpty() ? msg.get("admin.fail.target_unset")
                    : msg.get("admin.fail.target_offline", "target", d.target);
        }
        return msg.get("admin.fail.other");
    }

    private void clear(CommandSender sender) {
        Messages msg = plugin.getMessages();
        Player target = plugin.getGacha().findTargetPlayer();
        if (target == null) {
            sender.sendMessage(msg.get("admin.clear.offline", "target", targetText()));
            return;
        }
        plugin.getGacha().dispatch("effect " + target.getName() + " clear");
        sender.sendMessage(msg.get("admin.clear.done", "interval", plugin.getSettings().intervalSeconds));
    }

    private void log(CommandSender sender) {
        Messages msg = plugin.getMessages();
        List<String> history = plugin.getData().history;
        sender.sendMessage(msg.get("admin.log.header", "count", history.size()));
        for (String line : history) {
            sender.sendMessage(msg.get("admin.log.line", "line", line));
        }
    }

    private void rank(CommandSender sender) {
        plugin.getBoard().broadcast();
        plugin.getMessages().send(sender, "admin.rank.done", "count", plugin.getBoard().all().size());
    }

    private void time(CommandSender sender) {
        Messages msg = plugin.getMessages();
        long left = plugin.getGacha().leftMillis();
        if (left <= 0L) {
            sender.sendMessage(msg.get("admin.time.ended"));
        } else {
            sender.sendMessage(msg.get("admin.time.left", "left", plugin.getGacha().leftText()));
        }
    }

    private void extend(CommandSender sender, String[] args) {
        Messages msg = plugin.getMessages();
        int minutes = plugin.getSettings().defaultExtendMinutes;
        if (args.length >= 2) {
            minutes = Integer.parseInt(args[1]);
        }
        if (minutes <= 0) {
            sender.sendMessage(msg.get("admin.extend.invalid"));
            return;
        }
        plugin.getGacha().extend(minutes);
        sender.sendMessage(msg.get("admin.extend.done", "minutes", minutes,
                "end", TimeText.clock(plugin.getData().deadline), "left", plugin.getGacha().leftText()));
    }

    private void end(CommandSender sender) {
        plugin.getGacha().endRound();
        sender.sendMessage(plugin.getMessages().get("admin.end.done") + " " + status());
    }

    private void target(CommandSender sender, String[] args) {
        Messages msg = plugin.getMessages();
        if (args.length < 2) {
            sender.sendMessage(msg.get("admin.target.usage"));
            return;
        }
        String name = args[1].trim();
        if (name.isEmpty() || name.length() > 16) {
            sender.sendMessage(msg.get("admin.target.invalid"));
            return;
        }
        plugin.getGacha().setTarget(name);
        if ("auto".equalsIgnoreCase(name)) {
            sender.sendMessage(msg.get("admin.target.auto"));
            return;
        }
        boolean online = plugin.getGacha().findTargetPlayer() != null;
        sender.sendMessage(msg.get("admin.target.set", "target", name, "status",
                online ? msg.get("admin.target.online_suffix") : msg.get("admin.target.offline_suffix")));
    }

    private void afk(CommandSender sender, String[] args) {
        Messages msg = plugin.getMessages();
        GameData d = plugin.getData();
        if (args.length == 1) {
            sender.sendMessage(msg.get("admin.afk.status", "target", targetText(),
                    "state", d.afk ? msg.get("admin.afk.state.on") : msg.get("admin.afk.state.off")));
            return;
        }
        String arg = args[1].toLowerCase(Locale.ROOT);
        if ("on".equals(arg)) {
            plugin.getGacha().setAfk(true);
            sender.sendMessage(msg.get("admin.afk.set_on", "target", targetText()));
        } else if ("off".equals(arg)) {
            plugin.getGacha().setAfk(false);
            DrawOutcome outcome = plugin.getGacha().onAfkCleared();
            if (outcome != null) {
                sender.sendMessage(msg.get("admin.afk.set_off_draw", "name", outcome.name()));
            } else {
                sender.sendMessage(msg.get("admin.afk.set_off"));
            }
        } else {
            sender.sendMessage(msg.get("admin.afk.usage"));
        }
    }

    private void lottery(CommandSender sender, String[] args) {
        Messages msg = plugin.getMessages();
        long now = System.currentTimeMillis();
        if (args.length == 1) {
            sender.sendMessage(plugin.getLottery().statusLine(now));
            return;
        }
        String arg = args[1].toLowerCase(Locale.ROOT);
        if ("start".equals(arg)) {
            plugin.getLottery().initRound(now, true);
            sender.sendMessage(msg.get("admin.lottery.start", "round", plugin.getLottery().currentRoundNo(),
                    "hours", plugin.getSettings().lotteryPeriodHours));
        } else if ("draw".equals(arg)) {
            boolean ok = plugin.getLottery().draw(now);
            sender.sendMessage(ok ? msg.get("admin.lottery.draw_done") : msg.get("admin.lottery.draw_skipped"));
        } else {
            sender.sendMessage(msg.get("admin.lottery.usage"));
        }
    }

    private void cards(CommandSender sender, String[] args) {
        Messages msg = plugin.getMessages();
        int page = 1;
        if (args.length >= 2) {
            page = Integer.parseInt(args[1]);
        }
        List<PoolItem> all = new ArrayList<PoolItem>(plugin.getPoolItems().all());
        Collections.sort(all, new Comparator<PoolItem>() {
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
        sender.sendMessage(msg.get("admin.cards.header", "page", page, "pages", pages, "total", all.size()));
        int start = (page - 1) * size;
        for (int i = start; i < all.size() && i < start + size; i++) {
            PoolItem item = all.get(i);
            sender.sendMessage(msg.get("admin.cards.line", "id", item.id, "channel", plugin.getPoolItems().channelLabel(item.channel),
                    "tier", item.tier.getDisplay(), "item", item.describe(), "donor", item.donorName,
                    "chance", PoolItemService.formatPercent(plugin.getPoolItems().probability(item))));
        }
        if (all.isEmpty()) {
            sender.sendMessage(msg.get("admin.cards.empty"));
        }
        if (pages > 1) {
            sender.sendMessage(msg.get("admin.cards.hint"));
        }
    }

    private void card(CommandSender sender, String[] args) {
        Messages msg = plugin.getMessages();
        if (args.length < 3 || !"remove".equalsIgnoreCase(args[1])) {
            sender.sendMessage(msg.get("admin.card.usage"));
            return;
        }
        long id = Long.parseLong(args[2]);
        PoolItem removed = plugin.getPoolItems().adminRemove(id);
        if (removed == null) {
            sender.sendMessage(msg.get("admin.card.not_found", "id", id));
            return;
        }
        sender.sendMessage(msg.get("admin.card.removed", "id", id, "item", removed.describe(), "donor", removed.donorName));
    }

    private void stats(CommandSender sender) {
        Messages msg = plugin.getMessages();
        GameData d = plugin.getData();
        int gacha = plugin.getPoolItems().countChannel(PoolItem.CHANNEL_GACHA);
        int lottery = plugin.getPoolItems().countChannel(PoolItem.CHANNEL_LOTTERY);
        int activeEnvelopes = plugin.getRedEnvelopes().activeCount();
        sender.sendMessage(msg.get("admin.stats.header"));
        sender.sendMessage(msg.get("admin.stats.line.target", "target", targetText(),
                "state", d.enabled ? msg.get("common.on") : msg.get("common.off"), "count", d.count));
        sender.sendMessage(msg.get("admin.stats.line.pools", "gacha", gacha, "lottery", lottery));
        sender.sendMessage(msg.get("admin.stats.line.red", "active", activeEnvelopes, "total", d.envelopes.size()));
        sender.sendMessage(msg.get("admin.stats.line.lottery", "round", plugin.getLottery().currentRoundNo(),
                "joined", plugin.getLottery().enteredCount()));
        sender.sendMessage(msg.get("admin.stats.line.pending", "count",
                plugin.getGroup().isActive() ? plugin.getGroup().pendingAwardCount() : d.pendingItems.size() + d.lotteryAwards.size()));
        if (plugin.getSettings().groupEnabled) {
            sender.sendMessage(msg.get("admin.stats.line.group",
                    "state", plugin.getGroup().isActive() ? msg.get("common.connected") : msg.get("common.disconnected"),
                    "group", plugin.getSettings().groupId, "server", plugin.getSettings().serverId));
        }
    }

    private void group(CommandSender sender, String[] args) {
        Messages msg = plugin.getMessages();
        if (args.length >= 2 && "reconnect".equalsIgnoreCase(args[1])) {
            if (!plugin.getSettings().groupEnabled) {
                sender.sendMessage(msg.get("admin.group.disabled"));
                return;
            }
            plugin.getGroup().reconnect();
            sender.sendMessage(msg.get("admin.group.reconnect_sent"));
        }
        for (String line : plugin.getGroup().statusLines()) {
            sender.sendMessage(msg.get("admin.group.line", "line", line));
        }
        if (!plugin.getSettings().groupEnabled) {
            sender.sendMessage(msg.get("admin.group.single_note"));
        }
    }

    private void reload(CommandSender sender) {
        plugin.reloadGachaSettings();
        plugin.getMessages().send(sender, "admin.reload.done");
    }
}
