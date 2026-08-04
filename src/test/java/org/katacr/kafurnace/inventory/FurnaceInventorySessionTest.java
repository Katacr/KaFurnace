package org.katacr.kafurnace.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.UUID;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.junit.jupiter.api.Test;

/** 验证虚拟熔炉视图在 holder 丢失或事件已取消时仍由插件接管。 */
class FurnaceInventorySessionTest {

    /** 验证事件库存不再暴露 holder 时可通过当前会话实例识别。 */
    @Test
    void activeSessionResolvesWhenInventoryHolderIsMissing() {
        UUID ownerId = UUID.randomUUID();
        Inventory inventory = inventoryWithoutHolder();
        VirtualFurnaceHolder holder = new VirtualFurnaceHolder(ownerId, UUID.randomUUID());
        holder.attach(inventory);

        VirtualFurnaceHolder resolved = FurnaceInventoryController.resolveHolder(
                inventory,
                ownerId,
                Map.of(ownerId, holder)
        ).orElseThrow();

        assertSame(holder, resolved);
    }

    /** 验证同一玩家的其他库存不会被误判为当前虚拟熔炉。 */
    @Test
    void unrelatedInventoryDoesNotMatchActiveSession() {
        UUID ownerId = UUID.randomUUID();
        VirtualFurnaceHolder holder = new VirtualFurnaceHolder(ownerId, UUID.randomUUID());
        holder.attach(inventoryWithoutHolder());

        assertTrue(FurnaceInventoryController.resolveHolder(
                inventoryWithoutHolder(),
                ownerId,
                Map.of(ownerId, holder)
        ).isEmpty());
    }

    /** 验证服务端包装箱子顶部库存时可通过原始 holder 保持五 Tick 进度刷新。 */
    @Test
    void wrappedTopInventoryStillMatchesCurrentView() {
        UUID ownerId = UUID.randomUUID();
        VirtualFurnaceHolder holder = new VirtualFurnaceHolder(ownerId, UUID.randomUUID());
        holder.attach(inventoryWithoutHolder());
        Inventory wrapped = inventoryWithHolder(holder);

        assertTrue(FurnaceInventoryController.isCurrentView(
                wrapped,
                ownerId,
                holder,
                Map.of(ownerId, holder)
        ));
    }

    /** 验证管理员代开会话只允许登记的查看者匹配，所有者 UUID 不能冒用该界面。 */
    @Test
    void delegatedSessionSeparatesViewerFromOwner() {
        UUID viewerId = UUID.randomUUID();
        UUID ownerId = UUID.randomUUID();
        VirtualFurnaceHolder holder = new VirtualFurnaceHolder(
                viewerId, ownerId, UUID.randomUUID()
        );
        Inventory inventory = inventoryWithHolder(holder);
        holder.attach(inventory);

        assertSame(holder, FurnaceInventoryController.resolveHolder(
                inventory, viewerId, Map.of(viewerId, holder)
        ).orElseThrow());
        assertTrue(FurnaceInventoryController.resolveHolder(
                inventory, ownerId, Map.of(viewerId, holder)
        ).isEmpty());
        assertEquals(viewerId, holder.viewerId());
        assertEquals(ownerId, holder.ownerId());
    }

    /** 验证点击与拖拽监听器会收到先前已取消的 KaFurnace 事件。 */
    @Test
    void inventoryHandlersReceivePreviouslyCancelledEvents() throws NoSuchMethodException {
        assertOwnedEventPolicy("onInventoryClick", InventoryClickEvent.class);
        assertOwnedEventPolicy("onInventoryDrag", InventoryDragEvent.class);
    }

    /** 校验一个库存事件处理方法使用最后接管且不忽略取消事件的策略。 */
    private void assertOwnedEventPolicy(String methodName, Class<?> eventType) throws NoSuchMethodException {
        EventHandler annotation = FurnaceListener.class
                .getDeclaredMethod(methodName, eventType)
                .getAnnotation(EventHandler.class);

        assertEquals(EventPriority.HIGHEST, annotation.priority());
        assertFalse(annotation.ignoreCancelled());
    }

    /** 创建只实现本组测试所需行为且不暴露 holder 的库存替身。 */
    private Inventory inventoryWithoutHolder() {
        return inventoryWithHolder(null);
    }

    /** 创建只实现本组测试所需行为并返回指定 holder 的库存替身。 */
    private Inventory inventoryWithHolder(InventoryHolder holder) {
        return (Inventory) Proxy.newProxyInstance(
                Inventory.class.getClassLoader(),
                new Class<?>[]{Inventory.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "getHolder" -> holder;
                    case "equals" -> proxy == arguments[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "InventoryWithoutHolder";
                    default -> defaultValue(method.getReturnType());
                }
        );
    }

    /** 为未使用的 Inventory 方法返回其基本类型零值或 null。 */
    private Object defaultValue(Class<?> type) {
        if (!type.isPrimitive() || type == void.class) {
            return null;
        }
        if (type == boolean.class) {
            return false;
        }
        if (type == char.class) {
            return '\0';
        }
        if (type == byte.class) {
            return (byte) 0;
        }
        if (type == short.class) {
            return (short) 0;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == float.class) {
            return 0.0F;
        }
        return 0.0D;
    }
}
