package dev.dsmnh.horizon.gacha.api;

import org.bukkit.plugin.Plugin;

/** HorizonGacha 附属插件服务入口。v1 约定见项目本地协议文档。 */
public interface GachaAddonApi {
    int getApiVersion();
    boolean isGroupActive();
    AddonSession openSession(Plugin owner, String namespace, String displayName);
}
