package dev.dsmnh.horizon.gacha.group;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import dev.dsmnh.horizon.gacha.GachaSettings;
import dev.dsmnh.horizon.gacha.HorizonGachaPlugin;

/** 群组模式 MySQL 连接池与自动建表。 */
public final class GroupDatabase {

    public interface SqlFunction<T> {
        T apply(Connection connection) throws Exception;
    }

    public static final int SCHEMA_VERSION = 6;

    private final HorizonGachaPlugin plugin;
    private final String host;
    private final int port;
    private final String database;
    private final String username;
    private final String password;
    private final String prefix;
    private final int poolSize;
    private final BlockingQueue<Connection> idle = new LinkedBlockingQueue<Connection>();
    private final List<Connection> all = Collections.synchronizedList(new ArrayList<Connection>());
    private volatile boolean connected;
    private String jdbcUrl;

    public GroupDatabase(HorizonGachaPlugin plugin) {
        this.plugin = plugin;
        GachaSettings s = plugin.getSettings();
        this.host = s.groupHost;
        this.port = s.groupPort;
        this.database = s.groupDatabase.replaceAll("[^A-Za-z0-9_]", "");
        this.username = s.groupUsername;
        this.password = s.groupPassword;
        String rawPrefix = s.groupTablePrefix == null ? "hg_" : s.groupTablePrefix.replaceAll("[^A-Za-z0-9_]", "");
        this.prefix = rawPrefix.isEmpty() ? "hg_" : rawPrefix;
        this.poolSize = Math.max(1, Math.min(16, s.groupPoolSize));
    }

    public String table(String name) {
        return prefix + name;
    }

    public boolean isConnected() {
        return connected;
    }

    public synchronized void connect() throws Exception {
        closeAll();
        connected = false;
        if (database.isEmpty()) {
            throw new SQLException("群组数据库名称为空");
        }
        Class.forName("com.mysql.cj.jdbc.Driver");
        String base = "jdbc:mysql://" + host + ":" + port + "/?useUnicode=true&characterEncoding=utf8&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&connectTimeout=5000&socketTimeout=15000";
        try (Connection c = DriverManager.getConnection(base, username, password); Statement st = c.createStatement()) {
            st.executeUpdate("CREATE DATABASE IF NOT EXISTS `" + database + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        } catch (SQLException ex) {
            plugin.getLogger().warning("自动创建群组数据库失败（若数据库已由管理员预先创建可忽略）: " + ex.getMessage());
        }
        this.jdbcUrl = "jdbc:mysql://" + host + ":" + port + "/" + database
                + "?useUnicode=true&characterEncoding=utf8&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&connectTimeout=5000&socketTimeout=15000";
        for (int i = 0; i < poolSize; i++) {
            Connection c = open();
            all.add(c);
            idle.add(c);
        }
        connected = true;
        createTables();
        plugin.getLogger().info("群组数据库已连接：" + host + ":" + port + "/" + database + "（连接池 " + poolSize + "）");
    }

    private Connection open() throws SQLException {
        Connection c = DriverManager.getConnection(jdbcUrl, username, password);
        try {
            c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
        } catch (SQLException ignored) {
        }
        c.setAutoCommit(true);
        return c;
    }

    private boolean usable(Connection c) {
        if (c == null) {
            return false;
        }
        try {
            return !c.isClosed() && c.isValid(2);
        } catch (SQLException ex) {
            return false;
        }
    }

    public Connection borrow() throws SQLException {
        if (!connected) {
            throw new SQLException("群组数据库未连接");
        }
        try {
            Connection c = idle.poll(3, TimeUnit.SECONDS);
            if (c == null) {
                throw new SQLException("群组数据库连接池繁忙");
            }
            if (!usable(c)) {
                closeQuietly(c);
                all.remove(c);
                c = open();
                all.add(c);
            }
            return c;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new SQLException("等待群组数据库连接被中断");
        }
    }

    public void release(Connection c) {
        if (c == null) {
            return;
        }
        try {
            if (!c.getAutoCommit()) {
                try {
                    c.rollback();
                } catch (SQLException ignored) {
                }
                c.setAutoCommit(true);
            }
        } catch (SQLException ignored) {
        }
        if (usable(c)) {
            if (!idle.offer(c)) {
                closeQuietly(c);
                all.remove(c);
            }
        } else {
            closeQuietly(c);
            all.remove(c);
            if (connected) {
                try {
                    Connection n = open();
                    all.add(n);
                    idle.offer(n);
                } catch (SQLException ex) {
                    plugin.getLogger().warning("重建群组数据库连接失败: " + ex.getMessage());
                }
            }
        }
    }

    public <T> T transaction(SqlFunction<T> work) throws Exception {
        Connection c = borrow();
        try {
            c.setAutoCommit(false);
            T result = work.apply(c);
            c.commit();
            return result;
        } catch (Exception ex) {
            try {
                c.rollback();
            } catch (SQLException ignored) {
            }
            throw ex;
        } finally {
            try {
                c.setAutoCommit(true);
            } catch (SQLException ignored) {
            }
            release(c);
        }
    }

    public <T> T query(SqlFunction<T> work) throws Exception {
        Connection c = borrow();
        try {
            return work.apply(c);
        } finally {
            release(c);
        }
    }

    private void createTables() throws SQLException {
        List<String> ddls = new ArrayList<String>();
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("schema") + " (version INT NOT NULL) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("nodes") + " ("
                + "group_id VARCHAR(64) NOT NULL, server_id VARCHAR(64) NOT NULL, plugin_version VARCHAR(32), "
                + "started_at BIGINT, last_heartbeat BIGINT, online_count INT, last_event_id BIGINT DEFAULT 0, "
                + "PRIMARY KEY(group_id, server_id)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("presence") + " ("
                + "group_id VARCHAR(64) NOT NULL, player_uuid CHAR(36) NOT NULL, player_name VARCHAR(32), "
                + "server_id VARCHAR(64), updated_at BIGINT, PRIMARY KEY(group_id, player_uuid), "
                + "KEY idx_presence_server(group_id, server_id)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("pool_items") + " ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, group_id VARCHAR(64) NOT NULL, channel VARCHAR(16) NOT NULL, "
                + "donor_uuid CHAR(36) NOT NULL, donor_name VARCHAR(32), donor_server VARCHAR(64), tier VARCHAR(8), "
                + "total_units INT DEFAULT 0, item_blob LONGBLOB, type_key CHAR(64), status VARCHAR(16) NOT NULL DEFAULT 'active', "
                + "claimed_by_uuid CHAR(36), claimed_by_name VARCHAR(32), claimed_server VARCHAR(64), claimed_at BIGINT, claim_token CHAR(36), "
                + "guaranteed TINYINT(1) NOT NULL DEFAULT 0, "
                + "created_at BIGINT NOT NULL, "
                + "KEY idx_pool_pick(group_id, channel, tier, status, id), "
                + "KEY idx_pool_donor(group_id, donor_uuid, channel, status), "
                + "KEY idx_pool_type(group_id, donor_uuid, channel, type_key)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("quota_locks") + " ("
                + "group_id VARCHAR(64) NOT NULL, donor_uuid CHAR(36) NOT NULL, channel VARCHAR(16) NOT NULL, "
                + "PRIMARY KEY(group_id, donor_uuid, channel)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("player_daily") + " ("
                + "group_id VARCHAR(64) NOT NULL, player_uuid CHAR(36) NOT NULL, day CHAR(10) NOT NULL, "
                + "used INT NOT NULL DEFAULT 0, cooldown_until BIGINT NOT NULL DEFAULT 0, "
                + "PRIMARY KEY(group_id, player_uuid, day)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("lottery_rounds") + " ("
                + "group_id VARCHAR(64) NOT NULL, round_no INT NOT NULL, status VARCHAR(16) NOT NULL DEFAULT 'open', "
                + "start_at BIGINT NOT NULL, end_at BIGINT NOT NULL, announced TINYINT(1) DEFAULT 0, "
                + "remind_half TINYINT(1) DEFAULT 0, remind_ten TINYINT(1) DEFAULT 0, drawn_at BIGINT, drawn_by VARCHAR(64), "
                + "result_summary TEXT, PRIMARY KEY(group_id, round_no)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("lottery_entries") + " ("
                + "group_id VARCHAR(64) NOT NULL, round_no INT NOT NULL, player_uuid CHAR(36) NOT NULL, player_name VARCHAR(32), "
                + "server_id VARCHAR(64), entered_at BIGINT, PRIMARY KEY(group_id, round_no, player_uuid), "
                + "KEY idx_lottery_entries_round(group_id, round_no)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("lottery_results") + " ("
                + "group_id VARCHAR(64) NOT NULL, round_no INT NOT NULL, player_uuid CHAR(36) NOT NULL, player_name VARCHAR(32), "
                + "pick_count INT NOT NULL DEFAULT 0, picks_text TEXT, notified TINYINT(1) NOT NULL DEFAULT 0, created_at BIGINT NOT NULL, "
                + "PRIMARY KEY(group_id, round_no, player_uuid)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("awards") + " ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, group_id VARCHAR(64) NOT NULL, award_type VARCHAR(32) NOT NULL, "
                + "player_uuid CHAR(36) NOT NULL, player_name VARCHAR(32), preferred_server VARCHAR(64), item_blob LONGBLOB, "
                + "type_key CHAR(64), tier VARCHAR(8), total_units INT DEFAULT 0, buff_id INT DEFAULT 0, amplifier INT DEFAULT 0, "
                + "buff_name VARCHAR(128), buff_action VARCHAR(32), extra VARCHAR(255), reason VARCHAR(128), "
                + "status VARCHAR(16) NOT NULL DEFAULT 'pending', claim_token CHAR(36), created_at BIGINT NOT NULL, "
                + "delivered_at BIGINT, delivered_by VARCHAR(64), source_id BIGINT, "
                + "KEY idx_awards_pending(group_id, status, player_uuid), KEY idx_awards_created(group_id, created_at)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("events") + " ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, group_id VARCHAR(64) NOT NULL, event_type VARCHAR(32) NOT NULL, "
                + "payload MEDIUMTEXT, origin_server VARCHAR(64), created_at BIGINT NOT NULL, "
                + "KEY idx_events_group(group_id, id)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("settings") + " ("
                + "group_id VARCHAR(64) NOT NULL, setting_key VARCHAR(64) NOT NULL, setting_value VARCHAR(255) NOT NULL, "
                + "updated_at BIGINT NOT NULL, PRIMARY KEY(group_id, setting_key)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("special_items") + " ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, group_id VARCHAR(64) NOT NULL, donor_uuid CHAR(36) NOT NULL, "
                + "donor_name VARCHAR(32), item_blob LONGBLOB, type_key CHAR(64), total_units INT DEFAULT 0, "
                + "created_at BIGINT NOT NULL, KEY idx_special_group(group_id, id)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("known_players") + " ("
                + "group_id VARCHAR(64) NOT NULL, player_uuid CHAR(36) NOT NULL, player_name VARCHAR(32), last_seen BIGINT, server_id VARCHAR(64), "
                + "PRIMARY KEY(group_id, player_uuid), KEY idx_known_name(group_id, player_name)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("gifts") + " ("
                + "id BIGINT AUTO_INCREMENT PRIMARY KEY, group_id VARCHAR(64) NOT NULL, sender_uuid CHAR(36) NOT NULL, "
                + "sender_name VARCHAR(32), sender_server VARCHAR(64), target_uuid CHAR(36) NOT NULL, target_name VARCHAR(32), "
                + "items MEDIUMTEXT, total_stacks INT NOT NULL DEFAULT 0, total_units INT NOT NULL DEFAULT 0, summary VARCHAR(512), "
                + "status VARCHAR(16) NOT NULL DEFAULT 'pending', created_at BIGINT NOT NULL, delivered_at BIGINT, delivered_by VARCHAR(64), "
                + "KEY idx_gifts_pending(group_id, status, target_uuid), KEY idx_gifts_created(group_id, created_at)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("grant_jobs") + " ("
                + "job_id CHAR(36) NOT NULL PRIMARY KEY, group_id VARCHAR(64) NOT NULL, namespace VARCHAR(64) NOT NULL, "
                + "idempotency_key VARCHAR(128) NOT NULL, request_hash CHAR(64) NOT NULL, description VARCHAR(256), "
                + "global_draws INT NOT NULL DEFAULT 0, ttl_seconds INT NOT NULL DEFAULT 120, "
                + "ignored_damage_candidates INT NOT NULL DEFAULT 0, draw_mode VARCHAR(16) NOT NULL DEFAULT 'STANDARD', created_at BIGINT NOT NULL, expires_at BIGINT NOT NULL, updated_at BIGINT NOT NULL, "
                + "UNIQUE KEY uq_grant_jobs_request(group_id, namespace, idempotency_key), "
                + "KEY idx_grant_jobs_group(group_id, expires_at)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("grant_targets") + " ("
                + "job_id CHAR(36) NOT NULL, group_id VARCHAR(64) NOT NULL, ordinal INT NOT NULL DEFAULT 0, "
                + "player_uuid CHAR(36) NOT NULL, player_name VARCHAR(32), snapshot_server_id VARCHAR(64), "
                + "global_draws INT NOT NULL DEFAULT 0, damage_draws INT NOT NULL DEFAULT 0, requested_draws INT NOT NULL DEFAULT 0, "
                + "delivered_draws INT NOT NULL DEFAULT 0, failed_draws INT NOT NULL DEFAULT 0, "
                + "state VARCHAR(20) NOT NULL DEFAULT 'pending', reason_code VARCHAR(64), reason_message VARCHAR(512), "
                + "claimed_by_server VARCHAR(64), claim_token CHAR(36), claimed_at BIGINT NOT NULL DEFAULT 0, lease_until BIGINT NOT NULL DEFAULT 0, "
                + "completed_at BIGINT NOT NULL DEFAULT 0, attempts INT NOT NULL DEFAULT 0, receipts_json MEDIUMTEXT, "
                + "PRIMARY KEY(job_id, player_uuid), KEY idx_grant_targets_state(state), KEY idx_grant_targets_group(state, group_id), "
                + "KEY idx_grant_targets_claimed(claimed_by_server, state), KEY idx_grant_targets_player(player_uuid, state, lease_until)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("packet_grants") + " ("
                + "packet_id CHAR(36) NOT NULL PRIMARY KEY, group_id VARCHAR(64) NOT NULL, namespace VARCHAR(64) NOT NULL, "
                + "description VARCHAR(256), lucky TINYINT(1) NOT NULL DEFAULT 0, total_units INT NOT NULL, eligible_count INT NOT NULL, "
                + "shares INT NOT NULL, allocated_units INT NOT NULL DEFAULT 0, inventory_units INT NOT NULL DEFAULT 0, "
                + "dropped_units INT NOT NULL DEFAULT 0, failed_units INT NOT NULL DEFAULT 0, status VARCHAR(16) NOT NULL, "
                + "created_at BIGINT NOT NULL, updated_at BIGINT NOT NULL, completed_at BIGINT NOT NULL DEFAULT 0, "
                + "KEY idx_packet_grants_group(group_id, created_at), KEY idx_packet_grants_status(status)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("packet_shares") + " ("
                + "packet_id CHAR(36) NOT NULL, player_uuid CHAR(36) NOT NULL, player_name VARCHAR(32), share_order INT NOT NULL DEFAULT 0, "
                + "allocated_units INT NOT NULL DEFAULT 0, allocated_stacks INT NOT NULL DEFAULT 0, inventory_units INT NOT NULL DEFAULT 0, "
                + "dropped_units INT NOT NULL DEFAULT 0, failed_units INT NOT NULL DEFAULT 0, status VARCHAR(16) NOT NULL, "
                + "items MEDIUMTEXT, item_summaries TEXT, error_code VARCHAR(64), error_message VARCHAR(512), delivered_at BIGINT NOT NULL DEFAULT 0, "
                + "PRIMARY KEY(packet_id, player_uuid), KEY idx_packet_shares_packet(packet_id), KEY idx_packet_shares_player(player_uuid)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("addon_lotteries") + " ("
                + "lottery_id CHAR(36) NOT NULL PRIMARY KEY, group_id VARCHAR(64) NOT NULL, namespace VARCHAR(64) NOT NULL, "
                + "idempotency_key VARCHAR(128) NOT NULL, request_hash CHAR(64) NOT NULL, description VARCHAR(128), "
                + "participant_count INT NOT NULL, shares INT NOT NULL, awarded_items INT NOT NULL, awarded_buffs INT NOT NULL DEFAULT 0, unfilled_shares INT NOT NULL, "
                + "announced TINYINT(1) NOT NULL DEFAULT 0, created_at BIGINT NOT NULL, completed_at BIGINT NOT NULL, result_json MEDIUMTEXT, "
                + "UNIQUE KEY uq_addon_lottery_request(group_id, namespace, idempotency_key), KEY idx_addon_lottery_group(group_id, created_at)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("addon_teleports") + " ("
                + "token CHAR(36) NOT NULL PRIMARY KEY, group_id VARCHAR(64) NOT NULL, namespace VARCHAR(64) NOT NULL, "
                + "source_server VARCHAR(64) NOT NULL, target_key VARCHAR(256) NOT NULL, button_label VARCHAR(64) NOT NULL, button_hover VARCHAR(128) NOT NULL, "
                + "created_at BIGINT NOT NULL, expires_at BIGINT NOT NULL, KEY idx_addon_teleport_expiry(expires_at)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("addon_teleport_tickets") + " ("
                + "token CHAR(36) NOT NULL, player_uuid CHAR(36) NOT NULL, group_id VARCHAR(64) NOT NULL, namespace VARCHAR(64) NOT NULL, "
                + "source_server VARCHAR(64) NOT NULL, target_key VARCHAR(256) NOT NULL, button_label VARCHAR(64) NOT NULL, button_hover VARCHAR(128) NOT NULL, "
                + "created_at BIGINT NOT NULL, expires_at BIGINT NOT NULL, claimed_at BIGINT NOT NULL DEFAULT 0, "
                + "PRIMARY KEY(token, player_uuid), KEY idx_addon_ticket_player(player_uuid, expires_at)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        ddls.add("CREATE TABLE IF NOT EXISTS " + table("addon_bossbars") + " ("
                + "group_id VARCHAR(64) NOT NULL, bar_id VARCHAR(128) NOT NULL, namespace VARCHAR(64) NOT NULL, owner_server VARCHAR(64) NOT NULL, "
                + "title VARCHAR(128) NOT NULL, current_value DOUBLE NOT NULL, max_value DOUBLE NOT NULL, color VARCHAR(16) NOT NULL, "
                + "revision BIGINT NOT NULL, ttl_seconds INT NOT NULL, expires_at BIGINT NOT NULL, updated_at BIGINT NOT NULL, "
                + "PRIMARY KEY(group_id, bar_id), KEY idx_addon_bossbars_expiry(group_id, expires_at)) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4");
        try (Connection c = borrow(); Statement st = c.createStatement()) {
            for (String ddl : ddls) {
                st.executeUpdate(ddl);
            }
            try (PreparedStatement ps = c.prepareStatement("SELECT version FROM " + table("schema") + " LIMIT 1"); ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    try (PreparedStatement ins = c.prepareStatement("INSERT INTO " + table("schema") + "(version) VALUES (?)")) {
                        ins.setInt(1, SCHEMA_VERSION);
                        ins.executeUpdate();
                    }
                } else {
                    int version = rs.getInt(1);
                    if (version > SCHEMA_VERSION) {
                        throw new SQLException("群组数据库结构版本 " + version + " 高于插件支持的版本 " + SCHEMA_VERSION);
                    }
                    if (version < 3) {
                        // 2.3.4：投稿时可选择「本次大乐透开奖」必发，pool_items 增加 guaranteed 标记。
                        try (Statement alter = c.createStatement()) {
                            alter.executeUpdate("ALTER TABLE " + table("pool_items") + " ADD COLUMN guaranteed TINYINT(1) NOT NULL DEFAULT 0");
                        } catch (SQLException ex) {
                            if (ex.getErrorCode() != 1060) {
                                throw ex;
                            }
                        }
                    }
                    if (version < 6) {
                        // 2.6.0：群组赠抽任务持久化抽奖模式；旧任务视为 STANDARD。
                        try (Statement alter = c.createStatement()) {
                            alter.executeUpdate("ALTER TABLE " + table("grant_jobs") + " ADD COLUMN draw_mode VARCHAR(16) NOT NULL DEFAULT 'STANDARD'");
                        } catch (SQLException ex) {
                            if (ex.getErrorCode() != 1060) {
                                throw ex;
                            }
                        }
                    }
                    if (version < SCHEMA_VERSION) {
                        try (PreparedStatement upd = c.prepareStatement("UPDATE " + table("schema") + " SET version=?")) {
                            upd.setInt(1, SCHEMA_VERSION);
                            upd.executeUpdate();
                        }
                    }
                }
            }
        }
    }

    private static void closeQuietly(Connection c) {
        try {
            if (c != null) {
                c.close();
            }
        } catch (SQLException ignored) {
        }
    }

    public synchronized void closeAll() {
        connected = false;
        idle.clear();
        synchronized (all) {
            for (Connection c : all) {
                closeQuietly(c);
            }
            all.clear();
        }
    }
}
