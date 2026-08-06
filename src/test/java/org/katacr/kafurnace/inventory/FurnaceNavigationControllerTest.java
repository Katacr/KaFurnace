package org.katacr.kafurnace.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryView;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.katacr.kafurnace.furnace.FurnaceData;
import org.katacr.kafurnace.furnace.FurnaceEngine;
import org.katacr.kafurnace.furnace.FurnaceType;
import org.katacr.kafurnace.i18n.MessageService;
import org.katacr.kafurnace.permission.FurnacePermissionService;
import org.katacr.kafurnace.render.NavigationMenuRenderer;
import org.katacr.kafurnace.render.NavigationUiLayout;
import org.katacr.kafurnace.service.FurnaceService;
import org.katacr.kafurnace.storage.FurnaceRepository;
import org.katacr.kafurnace.test.BukkitTestBootstrap;

/** 验证主菜单购买、右键升级入口和设备类型切换的实际点击链路。 */
class FurnaceNavigationControllerTest {
    /** 安装能够创建内存箱子库存的最小 Bukkit 测试服务器。 */
    @BeforeAll
    static void installBukkit() {
        BukkitTestBootstrap.install();
    }

    /** 验证玩家可购买第二座熔炉，并把第一座空炉切换为高炉。 */
    @Test
    void purchasesAndChangesSelectedFurnaceTypeThroughMenuClicks() {
        FurnaceService service = new FurnaceService(
                new FurnaceEngine((type, input) -> Optional.empty(), fuel -> Optional.empty(), 64),
                new InMemoryRepository(),
                0L,
                10
        );
        NavigationUiLayout mainLayout = NavigationUiLayout.main(load("main.yml"));
        NavigationUiLayout upgradeLayout = NavigationUiLayout.upgrade(load("upgrade.yml"));
        NavigationMenuRenderer renderer = new NavigationMenuRenderer(
                new MessageService(null),
                mainLayout,
                upgradeLayout
        );
        FurnaceNavigationController controller = new FurnaceNavigationController(
                service,
                null,
                renderer,
                new MessageService(null)
        );
        UUID ownerId = UUID.randomUUID();
        AtomicReference<Inventory> opened = new AtomicReference<>();
        Player player = player(ownerId, opened);

        controller.openMain(player);
        Inventory firstMain = opened.get();
        assertInstanceOf(MainMenuHolder.class, firstMain.getHolder());
        InventoryClickEvent purchase = click(
                player, firstMain, mainLayout.positions('b').get(0), ClickType.LEFT
        );
        assertTrue(controller.handleClick(purchase));
        assertTrue(purchase.isCancelled());
        assertEquals(2, service.list(ownerId).size());

        Inventory secondMain = opened.get();
        assertInstanceOf(MainMenuHolder.class, secondMain.getHolder());
        InventoryClickEvent selectFirst = click(
                player, secondMain, mainLayout.positions('f').get(0), ClickType.RIGHT
        );
        assertTrue(controller.handleClick(selectFirst));
        Inventory upgrade = opened.get();
        assertInstanceOf(UpgradeMenuHolder.class, upgrade.getHolder());

        InventoryClickEvent chooseBlast = click(
                player, upgrade, upgradeLayout.positions('b').get(0), ClickType.LEFT
        );
        assertTrue(controller.handleClick(chooseBlast));
        assertEquals(FurnaceType.BLAST_FURNACE, service.list(ownerId).get(0).type());
        assertInstanceOf(MainMenuHolder.class, opened.get().getHolder());
        service.close();
    }

    /** 验证零初始数量不自动建炉，免费补足数量同时受玩家持有权限上限约束。 */
    @Test
    void initialFurnacesRespectZeroConfigurationAndPermissionLimit() {
        FurnaceService service = new FurnaceService(
                new FurnaceEngine((type, input) -> Optional.empty(), fuel -> Optional.empty(), 64),
                new InMemoryRepository(),
                0L,
                10
        );
        NavigationMenuRenderer renderer = new NavigationMenuRenderer(
                new MessageService(null),
                NavigationUiLayout.main(load("main.yml")),
                NavigationUiLayout.upgrade(load("upgrade.yml"))
        );
        FurnaceNavigationController controller = new FurnaceNavigationController(
                service,
                null,
                renderer,
                new MessageService(null),
                null,
                null,
                new FurnacePermissionService(),
                0
        );
        AtomicReference<Inventory> opened = new AtomicReference<>();
        UUID zeroOwner = UUID.randomUUID();

        controller.openMain(player(zeroOwner, opened, Set.of("kafurnace.limit.furnaces.2")));
        assertTrue(service.list(zeroOwner).isEmpty());
        assertEquals(
                FurnaceNavigationController.DirectOpenResult.NOT_FOUND,
                controller.openOwnedFurnace(
                        player(zeroOwner, opened, Set.of("kafurnace.limit.furnaces.2")),
                        1
                )
        );

        controller.updateInitialFurnaceCount(3);
        UUID limitedOwner = UUID.randomUUID();
        controller.openMain(player(
                limitedOwner,
                opened,
                Set.of("kafurnace.limit.furnaces.2")
        ));
        assertEquals(2, service.list(limitedOwner).size());
        service.close();
    }

    /** 创建指定顶部库存、原始槽位和点击类型的事件。 */
    private InventoryClickEvent click(
            Player player,
            Inventory top,
            int rawSlot,
            ClickType clickType
    ) {
        return new InventoryClickEvent(
                view(player, top),
                InventoryType.SlotType.CONTAINER,
                rawSlot,
                clickType,
                InventoryAction.PICKUP_ALL
        );
    }

    /** 创建只暴露测试玩家、顶部库存和标题的箱子视图。 */
    private InventoryView view(Player player, Inventory top) {
        return new InventoryView() {
            @Override
            public Inventory getTopInventory() {
                return top;
            }

            @Override
            public Inventory getBottomInventory() {
                return top;
            }

            @Override
            public HumanEntity getPlayer() {
                return player;
            }

            @Override
            public InventoryType getType() {
                return InventoryType.CHEST;
            }

            @Override
            public String getTitle() {
                return "KaFurnace Test";
            }
        };
    }

    /** 创建记录最近一次打开库存的玩家替身。 */
    private Player player(UUID ownerId, AtomicReference<Inventory> opened) {
        return player(ownerId, opened, null);
    }

    /** 创建可选限定权限集合的玩家替身，null 表示授予全部权限。 */
    private Player player(UUID ownerId, AtomicReference<Inventory> opened, Set<String> permissions) {
        return (Player) Proxy.newProxyInstance(
                Player.class.getClassLoader(),
                new Class<?>[]{Player.class},
                (proxy, method, arguments) -> switch (method.getName()) {
                    case "getUniqueId" -> ownerId;
                    case "hasPermission" -> permissions == null
                            || permissions.contains((String) arguments[0]);
                    case "openInventory" -> {
                        if (arguments[0] instanceof Inventory inventory) {
                            opened.set(inventory);
                            yield view((Player) proxy, inventory);
                        }
                        yield null;
                    }
                    case "equals" -> proxy == arguments[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> "KaFurnaceTestPlayer[" + ownerId + "]";
                    default -> defaultValue(method.getReturnType());
                }
        );
    }

    /** 读取中文内置导航菜单。 */
    private org.bukkit.configuration.file.YamlConfiguration load(String fileName) {
        String path = "templates/zh_CN/" + fileName;
        try (InputStream stream = getClass().getClassLoader().getResourceAsStream(path)) {
            if (stream == null) {
                throw new IllegalStateException("测试资源中缺少 " + path);
            }
            return org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(
                    new InputStreamReader(stream, StandardCharsets.UTF_8)
            );
        } catch (Exception exception) {
            throw new IllegalStateException("无法读取 " + path, exception);
        }
    }

    /** 为动态代理未使用的方法返回基本类型零值或 null。 */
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

    /** 提供导航测试所需的无 I/O 仓库。 */
    private static final class InMemoryRepository implements FurnaceRepository {
        /** 导航测试从空仓库开始。 */
        @Override
        public List<FurnaceData> loadAll() {
            return List.of();
        }

        /** 导航断言只观察服务内存状态，无需记录保存请求。 */
        @Override
        public void save(FurnaceData data) {
        }

        /** 导航测试把关键保存视为立即成功。 */
        @Override
        public void saveCritical(FurnaceData data) {
        }

        /** 关闭时无需持久化内存测试数据。 */
        @Override
        public void flush(Collection<FurnaceData> data) {
        }

        /** 内存仓库没有可关闭资源。 */
        @Override
        public void close() {
        }
    }
}
