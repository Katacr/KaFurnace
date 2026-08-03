package org.katacr.kafurnace.storage;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.io.BukkitObjectInputStream;
import org.bukkit.util.io.BukkitObjectOutputStream;

/** 使用 Bukkit 配置序列化机制在 SQLite BLOB 与 ItemStack 之间转换。 */
final class ItemStackCodec {
    /** 禁止实例化纯静态物品编解码器。 */
    private ItemStackCodec() {
    }

    /** 将物品序列化为独立字节数组。 */
    static byte[] encode(ItemStack item) throws IOException {
        if (item == null || item.getAmount() <= 0) {
            return null;
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (BukkitObjectOutputStream output = new BukkitObjectOutputStream(bytes)) {
            output.writeObject(item);
        }
        return bytes.toByteArray();
    }

    /** 从数据库字节数组恢复物品。 */
    static ItemStack decode(byte[] bytes) throws IOException, ClassNotFoundException {
        if (bytes == null || bytes.length == 0) {
            return null;
        }
        try (BukkitObjectInputStream input = new BukkitObjectInputStream(new ByteArrayInputStream(bytes))) {
            return (ItemStack) input.readObject();
        }
    }
}
