package dev.dsmnh.horizon.gacha.service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import org.bukkit.inventory.ItemStack;

/** 把塞入红包的物品随机分成若干份（每份至少一件、总量守恒）。 */
public final class ItemPartition {

    private ItemPartition() {
    }

    /**
     * @param source 原始物品堆（不会被修改）
     * @param shares 目标份数
     * @param lucky  true = 拼手气（份内件数随机），false = 平分（份内件数最多差 1）
     * @param random 随机源
     * @return 打乱顺序的份列表；每份由若干 ItemStack 组成
     */
    public static List<List<ItemStack>> split(List<ItemStack> source, int shares, boolean lucky, Random random) {
        if (shares < 1) {
            throw new IllegalArgumentException("份数必须大于 0");
        }
        List<ItemStack> units = new ArrayList<ItemStack>();
        for (ItemStack stack : source) {
            if (stack == null || stack.getType() == org.bukkit.Material.AIR || stack.getAmount() <= 0) {
                continue;
            }
            for (int i = 0; i < stack.getAmount(); i++) {
                ItemStack one = stack.clone();
                one.setAmount(1);
                units.add(one);
            }
        }
        int total = units.size();
        if (total == 0) {
            throw new IllegalArgumentException("红包里还没有放物品");
        }
        if (shares > total) {
            throw new IllegalArgumentException("份数（" + shares + "）不能超过物品件数（" + total + "）");
        }
        Collections.shuffle(units, random);

        List<List<ItemStack>> chunks = new ArrayList<List<ItemStack>>();
        if (shares == 1) {
            chunks.add(new ArrayList<ItemStack>(units));
        } else if (lucky) {
            List<Integer> pool = new ArrayList<Integer>(total - 1);
            for (int i = 1; i < total; i++) {
                pool.add(i);
            }
            Collections.shuffle(pool, random);
            List<Integer> cuts = new ArrayList<Integer>(pool.subList(0, shares - 1));
            Collections.sort(cuts);
            int prev = 0;
            for (Integer cut : cuts) {
                chunks.add(new ArrayList<ItemStack>(units.subList(prev, cut)));
                prev = cut;
            }
            chunks.add(new ArrayList<ItemStack>(units.subList(prev, total)));
        } else {
            int base = total / shares;
            int rem = total % shares;
            int idx = 0;
            for (int s = 0; s < shares; s++) {
                int size = base + (s < rem ? 1 : 0);
                chunks.add(new ArrayList<ItemStack>(units.subList(idx, idx + size)));
                idx += size;
            }
        }

        Collections.shuffle(chunks, random);

        List<List<ItemStack>> merged = new ArrayList<List<ItemStack>>();
        int outTotal = 0;
        for (List<ItemStack> chunk : chunks) {
            List<ItemStack> bundle = mergeUnits(chunk);
            if (bundle.isEmpty()) {
                throw new IllegalStateException("红包分配产生了空份");
            }
            merged.add(bundle);
            for (ItemStack stack : bundle) {
                outTotal += stack.getAmount();
            }
        }
        if (outTotal != total) {
            throw new IllegalStateException("红包分配数量不守恒: " + total + " -> " + outTotal);
        }
        return merged;
    }

    /** 把一份里的单位物品重新合并为尽量少、尽量满的物品堆。 */
    private static List<ItemStack> mergeUnits(List<ItemStack> units) {
        List<ItemStack> out = new ArrayList<ItemStack>();
        for (ItemStack unit : units) {
            boolean placed = false;
            for (ItemStack existing : out) {
                if (existing.getAmount() < existing.getMaxStackSize() && existing.isSimilar(unit)) {
                    existing.setAmount(existing.getAmount() + 1);
                    placed = true;
                    break;
                }
            }
            if (!placed) {
                ItemStack copy = unit.clone();
                copy.setAmount(1);
                out.add(copy);
            }
        }
        return out;
    }
}
