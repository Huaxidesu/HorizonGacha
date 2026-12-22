package dev.dsmnh.horizon.gacha.data;

import org.bukkit.inventory.ItemStack;

import dev.dsmnh.horizon.gacha.util.ItemText;

/** 管理员存入天选之人奖项的一格物品，中奖时整组发给天选之人。 */
public final class SpecialItem {

    public long id;
    public String donorId = "";
    public String donorName = "";
    public long createdAt;
    public ItemStack item;

    public int totalUnits() {
        return item == null ? 0 : item.getAmount();
    }

    public String describe() {
        return ItemText.describe(item);
    }
}
