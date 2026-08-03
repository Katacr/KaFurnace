package org.katacr.kafurnace.storage;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.bukkit.inventory.ItemStack;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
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

    /** 将额外虚拟槽位列表按顺序序列化为单个数据库 BLOB。 */
    static byte[] encodeList(List<ItemStack> items) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (BukkitObjectOutputStream output = new BukkitObjectOutputStream(bytes)) {
            output.writeInt(items.size());
            for (ItemStack item : items) {
                output.writeObject(item);
            }
        }
        return bytes.toByteArray();
    }

    /** 从数据库 BLOB 恢复有序额外槽位列表。 */
    static List<ItemStack> decodeList(byte[] bytes) throws IOException, ClassNotFoundException {
        if (bytes == null || bytes.length == 0) {
            return List.of();
        }
        try (BukkitObjectInputStream input = new BukkitObjectInputStream(new ByteArrayInputStream(bytes))) {
            int size = input.readInt();
            if (size < 0 || size > 5) {
                throw new IOException("invalid additional slot count: " + size);
            }
            List<ItemStack> items = new ArrayList<>(size);
            for (int index = 0; index < size; index++) {
                items.add((ItemStack) input.readObject());
            }
            return Collections.unmodifiableList(items);
        }
    }
}
