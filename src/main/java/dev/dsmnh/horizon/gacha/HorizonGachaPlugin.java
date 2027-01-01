package dev.dsmnh.horizon.gacha;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;

import org.bukkit.Bukkit;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.plugin.java.JavaPlugin;

import dev.dsmnh.horizon.gacha.command.BuffCommand;
import dev.dsmnh.horizon.gacha.command.HongbaoCommand;
import dev.dsmnh.horizon.gacha.data.DataStore;
import dev.dsmnh.horizon.gacha.data.GameData;
import dev.dsmnh.horizon.gacha.group.GroupService;
import dev.dsmnh.horizon.gacha.api.GachaAddonApi;
import dev.dsmnh.horizon.gacha.service.GachaAddonApiImpl;
import dev.dsmnh.horizon.gacha.gui.EnvelopeEditMenu;
import dev.dsmnh.horizon.gacha.gui.PoolSubmitMenu;
import dev.dsmnh.horizon.gacha.gui.SpecialPrizeMenu;
import dev.dsmnh.horizon.gacha.listener.AfkTracker;
import dev.dsmnh.horizon.gacha.listener.ChatListener;
import dev.dsmnh.horizon.gacha.listener.CommandShortcutListener;
import dev.dsmnh.horizon.gacha.listener.GuiListener;
import dev.dsmnh.horizon.gacha.listener.PlayerListener;
import dev.dsmnh.horizon.gacha.model.BuffPool;
import dev.dsmnh.horizon.gacha.service.AddonDrawService;
import dev.dsmnh.horizon.gacha.service.BossBarService;
import dev.dsmnh.horizon.gacha.service.TeleportService;
import dev.dsmnh.horizon.gacha.service.YearBeastLotteryService;
import dev.dsmnh.horizon.gacha.service.AnnouncementService;
import dev.dsmnh.horizon.gacha.service.BoardService;
import dev.dsmnh.horizon.gacha.service.GrantJobService;
import dev.dsmnh.horizon.gacha.service.RestrictedPacketService;
import dev.dsmnh.horizon.gacha.service.GachaService;
import dev.dsmnh.horizon.gacha.service.LoginDeliveryGate;
import dev.dsmnh.horizon.gacha.service.LotteryService;
import dev.dsmnh.horizon.gacha.service.RedEnvelopeService;
import dev.dsmnh.horizon.gacha.service.GiftService;
import dev.dsmnh.horizon.gacha.service.PoolItemService;
import dev.dsmnh.horizon.gacha.util.BogoSortGuard;
import dev.dsmnh.horizon.gacha.util.ItemCodec;
import dev.dsmnh.horizon.gacha.util.Messages;

/** HorizonGacha 插件入口：装配服务、命令、监听器与每秒一次的巡检任务。 */
public final class HorizonGachaPlugin extends JavaPlugin {

    private GachaSettings settings;
    private GameData data;
    private DataStore store;
    private GachaService gacha;
    private LotteryService lottery;
    private BoardService board;
    private RedEnvelopeService redEnvelopes;
    private PoolItemService poolItems;
    private GiftService gift;
    private GroupService group;
    private AfkTracker afkTracker;
    private GachaAddonApiImpl addonApi;
    private AddonDrawService addonDraws;
    private GrantJobService grantJobs;
    private RestrictedPacketService restrictedPackets;
    private AnnouncementService announcements;
    private TeleportService teleports;
    private BossBarService bossBars;
    private YearBeastLotteryService yearBeastLottery;
    private Messages messages;
    private BogoSortGuard sortGuard;
    private final LoginDeliveryGate loginDeliveryGate = new LoginDeliveryGate();
    private int taskId = -1;

    /** 登记一次新登录；等待窗口内所有离线待发奖励保持待发，不提前写入会被同步覆盖的背包。 */
    public void beginLoginDelivery(Player player) {
        if (player != null) {
            loginDeliveryGate.beginLogin(player.getUniqueId(), System.nanoTime());
        }
    }

    /** 玩家退出时清除登录窗口，避免旧会话的延迟任务影响后续会话。 */
    public void endLoginDelivery(Player player) {
        if (player != null) {
            loginDeliveryGate.endSession(player.getUniqueId());
        }
    }

    /** 当前是否已过登录后的背包同步等待期；尚未登记的在线玩家视为已就绪。 */
    public boolean isPendingDeliveryReady(Player player) {
        return player != null && loginDeliveryGate.isReady(player.getUniqueId(), System.nanoTime());
    }

    @Override
    public void onEnable() {
        loadSettingsFromDisk();
        messages = new Messages(this);
        messages.load();
        sortGuard = new BogoSortGuard(this);
        try {
            ItemCodec.init();
            ItemCodec.selfTest();
            getLogger().info("物品 NBT 编解码自检通过");
        } catch (Throwable t) {
            getLogger().severe("物品 NBT 编解码初始化失败，红包与奖池投稿中的物品将无法保存: " + t);
        }

        data = new GameData();
        store = new DataStore(this, data);
        store.load();

        board = new BoardService(this);
        gacha = new GachaService(this);
        lottery = new LotteryService(this);
        redEnvelopes = new RedEnvelopeService(this);
        poolItems = new PoolItemService(this);
        gift = new GiftService(this);
        group = new GroupService(this);
        group.start();
        addonDraws = new AddonDrawService(this);
        grantJobs = new GrantJobService(this);
        restrictedPackets = new RestrictedPacketService(this);
        announcements = new AnnouncementService(this);
        teleports = new TeleportService(this);
        bossBars = new BossBarService(this);
        yearBeastLottery = new YearBeastLotteryService(this);
        try {
            getServer().getMessenger().registerOutgoingPluginChannel(this, "BungeeCord");
        } catch (Throwable t) {
            getLogger().warning("BungeeCord 出站插件消息通道注册失败，跨服传送将返回明确错误: " + t);
        }
        addonApi = new GachaAddonApiImpl(this);
        getServer().getServicesManager().register(GachaAddonApi.class, addonApi, this, org.bukkit.plugin.ServicePriority.Normal);
        afkTracker = new AfkTracker(this);

        long now = System.currentTimeMillis();
        gacha.onEnable(now);
        lottery.onEnable(now);
        afkTracker.init();

        if (getCommand("hongbao") != null) {
            getCommand("hongbao").setExecutor(new HongbaoCommand(this));
        }
        if (getCommand("ckadmin") != null) {
            getCommand("ckadmin").setExecutor(new BuffCommand(this));
        }
        if (getCommand("gift") != null) {
            getCommand("gift").setExecutor(new dev.dsmnh.horizon.gacha.command.GiftCommand(this));
        }
        if (getCommand("sendgift") != null) {
            getCommand("sendgift").setExecutor(new dev.dsmnh.horizon.gacha.command.GiftCommand(this));
        }

        getServer().getPluginManager().registerEvents(new GuiListener(), this);
        getServer().getPluginManager().registerEvents(new ChatListener(this), this);
        getServer().getPluginManager().registerEvents(new CommandShortcutListener(this), this);
        getServer().getPluginManager().registerEvents(new PlayerListener(this), this);

        taskId = getServer().getScheduler().scheduleSyncRepeatingTask(this, new Runnable() {
            @Override
            public void run() {
                tick();
            }
        }, 20L, 20L);
        if (sortGuard != null) {
            sortGuard.scheduleRewrap();
        }

        getLogger().info("HorizonGacha 已启用：定时目标 " + data.target + "，内置抽卡池 "
                + BuffPool.all().size() + " 条，" + gacha.leftText() + (group.isActive() ? "，群组模式已连接" : ""));
    }

    /**
     * 读取插件数据目录的 config.yml。
     *
     * <p>不用 saveDefaultConfig()：Crucible 的插件类加载器会在父加载器里先找到
     * 其它插件的 config.yml，曾导致首次启动写出无关内容。这里直接从本插件 jar 读取。</p>
     */
    private void loadSettingsFromDisk() {
        File folder = getDataFolder();
        if (!folder.exists() && !folder.mkdirs()) {
            getLogger().severe("无法创建插件数据目录: " + folder);
        }
        File file = new File(folder, "config.yml");
        boolean needDefault = !file.isFile();
        if (!needDefault) {
            FileConfiguration probe = YamlConfiguration.loadConfiguration(file);
            if (!probe.contains("gacha")) {
                needDefault = true;
            }
        }
        if (needDefault) {
            if (file.isFile()) {
                File backup = new File(folder, "config.yml.bak-" + System.currentTimeMillis());
                if (file.renameTo(backup)) {
                    getLogger().warning("检测到缺少 gacha 配置的 config.yml，已备份为 " + backup.getName());
                } else {
                    getLogger().warning("旧 config.yml 备份失败，将直接覆盖");
                }
            }
            copyBundledConfig(file);
        }
        FileConfiguration fc = YamlConfiguration.loadConfiguration(file);
        settings = new GachaSettings(fc);
    }

    private void copyBundledConfig(File destination) {
        JarFile jar = null;
        InputStream in = null;
        try {
            jar = new JarFile(getFile());
            ZipEntry entry = jar.getEntry("config.yml");
            if (entry == null) {
                getLogger().severe("插件 jar 内缺少 config.yml，无法写入默认配置");
                return;
            }
            in = jar.getInputStream(entry);
            Files.copy(in, destination.toPath(), StandardCopyOption.REPLACE_EXISTING);
            getLogger().info("已从插件 jar 写出默认 config.yml");
        } catch (Throwable t) {
            getLogger().severe("写出默认 config.yml 失败: " + t);
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
            if (jar != null) {
                try {
                    jar.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void tick() {
        long now = System.currentTimeMillis();
        try {
            if (group != null) {
                group.tick(now);
            }
        } catch (Throwable t) {
            getLogger().warning("群组模式巡检失败: " + t);
        }
        try {
            afkTracker.tick();
        } catch (Throwable t) {
            getLogger().warning("AFK 巡检失败: " + t);
        }
        try {
            gacha.tick(now);
        } catch (Throwable t) {
            getLogger().warning("定时抽卡巡检失败: " + t);
        }
        try {
            lottery.tick(now);
        } catch (Throwable t) {
            getLogger().warning("大乐透巡检失败: " + t);
        }
        try {
            redEnvelopes.tick(now);
        } catch (Throwable t) {
            getLogger().warning("红包巡检失败: " + t);
        }
        try {
            gift.tick(now);
        } catch (Throwable t) {
            getLogger().warning("指定红包巡检失败: " + t);
        }
        try {
            if (grantJobs != null) {
                grantJobs.tick(now);
            }
        } catch (Throwable t) {
            getLogger().warning("附属群组赠抽巡检失败: " + t);
        }
        try {
            if (teleports != null) {
                teleports.tick(now);
            }
        } catch (Throwable t) {
            getLogger().warning("附属传送令牌巡检失败: " + t);
        }
        try {
            if (bossBars != null) {
                bossBars.tick(now);
            }
        } catch (Throwable t) {
            getLogger().warning("附属血条状态巡检失败: " + t);
        }
    }

    @Override
    public void onDisable() {
        if (addonApi != null) {
            addonApi.closeAllSessions();
        }
        try {
            if (bossBars != null) {
                bossBars.shutdown();
            }
        } catch (Throwable t) {
            getLogger().warning("清理附属血条状态失败: " + t);
        }
        if (getServer() != null) {
            try {
                getServer().getMessenger().unregisterOutgoingPluginChannel(this, "BungeeCord");
            } catch (Throwable ignored) {
            }
            getServer().getServicesManager().unregisterAll(this);
        }
        if (taskId != -1) {
            getServer().getScheduler().cancelTask(taskId);
            taskId = -1;
        }
        if (sortGuard != null) {
            sortGuard.shutdown();
        }
        // 关服/重载时不能把玩家编辑中的红包物品弄丢
        for (Player player : Bukkit.getOnlinePlayers()) {
            try {
                Inventory top = player.getOpenInventory() == null ? null
                        : player.getOpenInventory().getTopInventory();
                if (top != null && top.getHolder() instanceof EnvelopeEditMenu) {
                    ((EnvelopeEditMenu) top.getHolder()).forceRefund(true);
                }
                if (top != null && top.getHolder() instanceof PoolSubmitMenu) {
                    ((PoolSubmitMenu) top.getHolder()).forceRefund(true);
                }
                if (top != null && top.getHolder() instanceof SpecialPrizeMenu) {
                    ((SpecialPrizeMenu) top.getHolder()).forceRefund(true);
                }
                if (top != null && top.getHolder() instanceof dev.dsmnh.horizon.gacha.gui.GiftEditMenu) {
                    ((dev.dsmnh.horizon.gacha.gui.GiftEditMenu) top.getHolder()).forceRefund(true);
                }
            } catch (Throwable t) {
                getLogger().warning("关闭塞红包界面失败: " + t);
            }
        }
        if (store != null) {
            store.save();
        }
        if (group != null) {
            group.stop();
        }
        getLogger().info("HorizonGacha 已停用，数据已保存");
    }

    public BogoSortGuard getSortGuard() {
        return sortGuard;
    }

    /** /ckadmin reload：只重读配置，不重载 data.yml。 */
    public void reloadGachaSettings() {
        loadSettingsFromDisk();
        if (messages != null) {
            messages.load();
        }
    }

    public GachaSettings getSettings() {
        return settings;
    }

    /** 供 Messages 等工具读取本插件 jar 内的资源。 */
    public File getPluginFile() {
        return getFile();
    }

    public GameData getData() {
        return data;
    }

    public DataStore getStore() {
        return store;
    }

    public GachaService getGacha() {
        return gacha;
    }

    public LotteryService getLottery() {
        return lottery;
    }

    public BoardService getBoard() {
        return board;
    }

    public RedEnvelopeService getRedEnvelopes() {
        return redEnvelopes;
    }

    public PoolItemService getPoolItems() {
        return poolItems;
    }

    public GiftService getGift() {
        return gift;
    }

    public GroupService getGroup() {
        return group;
    }

    public AddonDrawService getAddonDraws() {
        return addonDraws;
    }

    public GrantJobService getGrantJobs() {
        return grantJobs;
    }

    public RestrictedPacketService getRestrictedPackets() {
        return restrictedPackets;
    }

    public AnnouncementService getAnnouncements() {
        return announcements;
    }

    public TeleportService getTeleports() {
        return teleports;
    }

    public BossBarService getBossBars() {
        return bossBars;
    }

    public YearBeastLotteryService getYearBeastLottery() {
        return yearBeastLottery;
    }

    public GachaAddonApiImpl getAddonApi() {
        return addonApi;
    }

    public Messages getMessages() {
        return messages;
    }

    public AfkTracker getAfkTracker() {
        return afkTracker;
    }
}
