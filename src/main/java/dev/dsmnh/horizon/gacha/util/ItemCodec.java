package dev.dsmnh.horizon.gacha.util;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.Base64;

import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * 无损物品序列化。
 *
 * <p>1.7.10 Bukkit 的 ItemStack.serialize() 只认识原版 ItemMeta，GTNH 物品的大量 NBT
 * 会被丢掉。这里用 NMS 的 ItemStack.writeToNBT + CompressedStreamTools 把完整 NBT
 * 压成 base64 字符串；方法名同时兼容 SRG（运行时）与 MCP（开发映射）两套名字。</p>
 */
public final class ItemCodec {

    private static boolean ready;
    private static Class<?> nmsItemStackClass;
    private static Class<?> nbtCompoundClass;
    private static Method asNMSCopy;
    private static Method asBukkitCopy;
    private static Method writeToNBT;
    private static Method loadItemStackFromNBT;
    private static Method compress;
    private static Method readCompressed;

    private ItemCodec() {
    }

    public static synchronized void init() throws Exception {
        if (ready) {
            return;
        }
        Class<?> craftItemStack = Class.forName("org.bukkit.craftbukkit.v1_7_R4.inventory.CraftItemStack");
        nmsItemStackClass = Class.forName("net.minecraft.item.ItemStack");
        nbtCompoundClass = Class.forName("net.minecraft.nbt.NBTTagCompound");
        Class<?> streamTools = Class.forName("net.minecraft.nbt.CompressedStreamTools");

        asNMSCopy = craftItemStack.getMethod("asNMSCopy", ItemStack.class);
        asBukkitCopy = craftItemStack.getMethod("asBukkitCopy", nmsItemStackClass);
        writeToNBT = findMethod(nmsItemStackClass, new String[]{"func_77955_b", "writeToNBT"}, nbtCompoundClass);
        loadItemStackFromNBT = findMethod(nmsItemStackClass, new String[]{"func_77949_a", "loadItemStackFromNBT"}, nbtCompoundClass);
        compress = findMethod(streamTools, new String[]{"func_74798_a", "compress"}, nbtCompoundClass);
        readCompressed = findMethod(streamTools, new String[]{"func_74796_a", "readCompressed"}, InputStream.class);
        ready = true;
    }

    public static boolean isReady() {
        return ready;
    }

    private static Method findMethod(Class<?> owner, String[] names, Class<?>... params) throws NoSuchMethodException {
        for (String name : names) {
            try {
                Method method = owner.getDeclaredMethod(name, params);
                method.setAccessible(true);
                return method;
            } catch (NoSuchMethodException ignored) {
            }
        }
        throw new NoSuchMethodException(owner.getName() + " <- " + java.util.Arrays.toString(names));
    }

    /** 把完整 NBT 的 ItemStack 编成 base64。 */
    public static String encode(ItemStack stack) throws Exception {
        if (!ready) {
            throw new IllegalStateException("ItemCodec 尚未初始化");
        }
        if (stack == null) {
            throw new IllegalArgumentException("不能序列化 null 物品");
        }
        Object nms = asNMSCopy.invoke(null, stack);
        Object tag = nbtCompoundClass.newInstance();
        Object written = writeToNBT.invoke(nms, tag);
        if (written != null) {
            tag = written;
        }
        byte[] bytes = (byte[]) compress.invoke(null, tag);
        return Base64.getEncoder().encodeToString(bytes);
    }

    public static ItemStack decode(String encoded) throws Exception {
        if (!ready) {
            throw new IllegalStateException("ItemCodec 尚未初始化");
        }
        byte[] bytes = Base64.getDecoder().decode(encoded);
        Object tag = readCompressed.invoke(null, new ByteArrayInputStream(bytes));
        Object nms = loadItemStackFromNBT.invoke(null, tag);
        if (nms == null) {
            return null;
        }
        return (ItemStack) asBukkitCopy.invoke(null, nms);
    }

    /** 插件启动时跑一次，验证 NMS 反射链路没坏。 */
    public static void selfTest() throws Exception {
        ItemStack test = new ItemStack(Material.DIAMOND, 5);
        ItemMeta meta = test.getItemMeta();
        meta.setDisplayName("§e自检");
        test.setItemMeta(meta);
        ItemStack back = decode(encode(test));
        if (back == null || back.getType() != Material.DIAMOND || back.getAmount() != 5
                || back.getItemMeta() == null || !"§e自检".equals(back.getItemMeta().getDisplayName())) {
            throw new IllegalStateException("物品 NBT 往返自检失败");
        }
    }
}
