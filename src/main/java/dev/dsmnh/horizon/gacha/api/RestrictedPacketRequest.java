package dev.dsmnh.horizon.gacha.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import org.bukkit.inventory.ItemStack;

/** 原生受限受领人红包请求。itemTemplates 只作为模板，Gacha 会复制并校验。 */
public final class RestrictedPacketRequest {
    public final List<UUID> eligiblePlayerUuids;
    public final List<ItemStack> itemTemplates;
    public final boolean lucky;
    public final String description;

    public RestrictedPacketRequest(List<UUID> eligiblePlayerUuids, List<ItemStack> itemTemplates,
            boolean lucky, String description) {
        this.eligiblePlayerUuids = Collections.unmodifiableList(new ArrayList<UUID>(eligiblePlayerUuids == null ? Collections.<UUID>emptyList() : eligiblePlayerUuids));
        this.itemTemplates = Collections.unmodifiableList(new ArrayList<ItemStack>(itemTemplates == null ? Collections.<ItemStack>emptyList() : itemTemplates));
        this.lucky = lucky;
        this.description = description;
    }
}
