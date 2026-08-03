package org.katacr.kafurnace.storage;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 在数据库 BLOB 与五个额外输出槽经验值之间执行稳定二进制转换。 */
final class DoubleListCodec {
    /** 禁止实例化纯静态数值编解码器。 */
    private DoubleListCodec() {
    }

    /** 将有限非负经验列表写入带长度前缀的 BLOB。 */
    static byte[] encode(List<Double> values) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeInt(values.size());
            for (double value : values) {
                output.writeDouble(value);
            }
        }
        return bytes.toByteArray();
    }

    /** 从 BLOB 恢复最多五个经验值，空字段按空列表处理。 */
    static List<Double> decode(byte[] bytes) throws IOException {
        if (bytes == null || bytes.length == 0) {
            return List.of();
        }
        try (DataInputStream input = new DataInputStream(new ByteArrayInputStream(bytes))) {
            int size = input.readInt();
            if (size < 0 || size > 5) {
                throw new IOException("invalid additional experience count: " + size);
            }
            List<Double> values = new ArrayList<>(size);
            for (int index = 0; index < size; index++) {
                double value = input.readDouble();
                if (!Double.isFinite(value) || value < 0.0D) {
                    throw new IOException("invalid additional output experience");
                }
                values.add(value);
            }
            return Collections.unmodifiableList(values);
        }
    }
}
