package org.katacr.kafurnace.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.Inventory;
import org.junit.jupiter.api.Test;
import org.katacr.kafurnace.furnace.FurnaceSnapshot;
import org.katacr.kafurnace.furnace.FurnaceState;
import org.katacr.kafurnace.furnace.FurnaceType;
import org.katacr.kafurnace.furnace.FurnaceUpgradeState;
import org.katacr.kafurnace.i18n.MessageService;
import org.katacr.kafurnace.test.BukkitTestBootstrap;

/** 验证字符 Layout 的行宽、i/f/o 预留数量和按钮映射规则。 */
class ChestFurnaceLayoutTest {

    /** 验证发布的默认 Layout 使用完整六行箱子。 */
    @Test
    void bundledLayoutUsesSixRows() {
        FurnaceUiLayout layout = FurnaceUiLayout.from(defaultConfig());

        assertEquals(54, layout.inventorySize());
    }

    /** 验证默认 UI 使用直接文本并展示格式化倒计时与全部完成时间变量。 */
    @Test
    void bundledUiUsesDirectTextAndTimingVariables() {
        YamlConfiguration config = defaultConfig();
        String serialized = config.saveToString();

        assertEquals(1, config.getInt("ui-version"));
        assertFalse(serialized.contains("lang:"));
        assertFalse(serialized.contains("{level}"));
        assertTrue(serialized.contains("{fuel_efficiency_level}"));
        assertTrue(serialized.contains("{smelting_speed_level}"));
        assertTrue(serialized.contains("{cook_progress_bar}"));
        assertTrue(serialized.contains("{burn_progress_bar}"));
        assertTrue(serialized.contains("{burn_remaining_time}"));
        assertTrue(serialized.contains("{cook_all_finish_time}"));
        assertEquals(3, config.getStringList("button.P.display.lore").size());
        assertEquals(3, config.getStringList("button.B.display.lore").size());
        assertTrue(serialized.contains("{fuel_all_remaining_time}"));
        assertTrue(serialized.contains("{fuel_sufficient_for_all_input}"));
    }

    /** 验证默认布局为原料、燃料和产物各预留六个不同位置。 */
    @Test
    void bundledLayoutReservesSixSlotsPerStorageType() {
        FurnaceUiLayout layout = FurnaceUiLayout.from(defaultConfig());

        assertEquals(6, layout.inputSlots().size());
        assertEquals(6, layout.fuelSlots().size());
        assertEquals(6, layout.outputSlots().size());
        assertEquals(3, Set.of(
                layout.inputSlots().get(0),
                layout.fuelSlots().get(0),
                layout.outputSlots().get(0)
        ).size());
    }

    /** 验证缺少任意一个固定功能字符时布局会被拒绝。 */
    @Test
    void missingRequiredStorageKeyIsRejected() {
        YamlConfiguration config = defaultConfig();
        config.set("Layout", config.getStringList("Layout").stream()
                .map(row -> row.replace('f', '#'))
                .toList());

        assertThrows(IllegalArgumentException.class, () -> FurnaceUiLayout.from(config));
    }

    /** 验证任意固定功能字符超过六个预留位置时布局会被拒绝。 */
    @Test
    void moreThanSixReservedSlotsAreRejected() {
        YamlConfiguration config = defaultConfig();
        List<String> rows = config.getStringList("Layout");
        rows.set(0, "i" + rows.get(0).substring(1));
        config.set("Layout", rows);

        assertThrows(IllegalArgumentException.class, () -> FurnaceUiLayout.from(config));
    }

    /** 验证每一行不是九个字符时布局会被拒绝。 */
    @Test
    void invalidRowWidthIsRejected() {
        YamlConfiguration config = defaultConfig();
        List<String> rows = config.getStringList("Layout");
        rows.set(0, "########");
        config.set("Layout", rows);

        assertThrows(IllegalArgumentException.class, () -> FurnaceUiLayout.from(config));
    }

    /** 验证 Layout 使用没有 button 映射的新字符时布局会被拒绝。 */
    @Test
    void characterWithoutButtonDefinitionIsRejected() {
        YamlConfiguration config = defaultConfig();
        List<String> rows = config.getStringList("Layout");
        rows.set(0, "X" + rows.get(0).substring(1));
        config.set("Layout", rows);

        assertThrows(IllegalArgumentException.class, () -> FurnaceUiLayout.from(config));
    }

    /** 验证普通按钮可配置左右键动作，且等级动态按钮仍作为升级快捷入口。 */
    @Test
    void ordinaryButtonsAcceptActionsAndLevelButtonIsRecognized() {
        YamlConfiguration config = defaultConfig();
        config.set("button.#.actions.left-click", List.of("close", "command: main"));
        config.set("button.#.actions.right-click", List.of("console: menu open main %player_name%"));

        FurnaceUiLayout layout = FurnaceUiLayout.from(config);
        int backgroundSlot = layout.positions('#').get(0);
        ChestFurnaceRenderer renderer = new ChestFurnaceRenderer(new MessageService(null), layout);

        assertEquals(List.of("close", "command: main"), layout.actionsAt(backgroundSlot).leftClick());
        assertEquals(
                List.of("console: menu open main %player_name%"),
                layout.actionsAt(backgroundSlot).rightClick()
        );
        assertTrue(renderer.isLevelSlot(layout.positions('L').get(0)));
    }

    /** 验证动态按钮、存储槽和未知动作不能与普通按钮 actions 混用。 */
    @Test
    void invalidButtonActionsAreRejected() {
        YamlConfiguration dynamic = defaultConfig();
        dynamic.set("button.L.actions.left-click", List.of("command: main"));
        assertThrows(IllegalArgumentException.class, () -> FurnaceUiLayout.from(dynamic));

        YamlConfiguration storage = defaultConfig();
        storage.set("button.i.actions.left-click", List.of("close"));
        assertThrows(IllegalArgumentException.class, () -> FurnaceUiLayout.from(storage));

        YamlConfiguration unknown = defaultConfig();
        unknown.set("button.#.actions.left-click", List.of("message: unsupported"));
        assertThrows(IllegalArgumentException.class, () -> FurnaceUiLayout.from(unknown));
    }

    /** 验证按钮 AIR 材质合法且初始化时确实保留为空槽。 */
    @Test
    void airButtonRendersAsAnEmptySlot() {
        BukkitTestBootstrap.install();
        YamlConfiguration config = defaultConfig();
        config.set("button.#.display.material", "AIR");
        FurnaceUiLayout layout = FurnaceUiLayout.from(config);
        Inventory inventory = Bukkit.createInventory(null, layout.inventorySize(), "test");

        new ChestFurnaceRenderer(null, layout).initialize(inventory);

        assertTrue(layout.buttons().get('#').style().material().isAir());
        assertNull(inventory.getItem(layout.positions('#').get(0)));
    }

    /** 验证三种外部物品前缀及两个短别名都能在布局加载阶段规范化。 */
    @Test
    void externalItemPrefixesAreAcceptedAndNormalized() {
        assertEquals(
                "CLOCK",
                UiItemMaterial.parse("minecraft:clock", "test").configuredId()
        );
        assertEquals(
                "itemsadder:pack:item",
                UiItemMaterial.parse("ia:pack:item", "test").configuredId()
        );
        assertEquals(
                "oraxen:custom_item",
                UiItemMaterial.parse("oraxen:custom_item", "test").configuredId()
        );
        assertEquals(
                "craftengine:pack:item",
                UiItemMaterial.parse("ce:pack:item", "test").configuredId()
        );
        assertThrows(IllegalArgumentException.class, () -> UiItemMaterial.parse("itemsadder:", "test"));
    }

    /** 验证 state-materials 与普通按钮一样接受三种外部物品来源和 AIR。 */
    @Test
    void stateMaterialsAcceptExternalItemsAndAir() {
        YamlConfiguration config = defaultConfig();
        config.set("state-materials.idle", "itemsadder:pack:idle");
        config.set("state-materials.running", "oraxen:running");
        config.set("state-materials.paused_offline", "craftengine:pack:paused");
        config.set("state-materials.blocked_output", "AIR");

        FurnaceUiLayout layout = FurnaceUiLayout.from(config);

        assertEquals("itemsadder:pack:idle", layout.stateMaterial(FurnaceState.IDLE).configuredId());
        assertEquals("oraxen:running", layout.stateMaterial(FurnaceState.RUNNING).configuredId());
        assertEquals(
                "craftengine:pack:paused",
                layout.stateMaterial(FurnaceState.PAUSED_OFFLINE).configuredId()
        );
        assertTrue(layout.stateMaterial(FurnaceState.BLOCKED_OUTPUT).isAir());
    }

    /** 验证材质阶段按实际列表长度等分，而不是固定假定十项。 */
    @Test
    void progressMaterialsUseTheConfiguredListLength() {
        YamlConfiguration config = defaultConfig();
        config.set("button.P.display.material", List.of("STONE", "DIRT", "COBBLESTONE", "GRANITE"));
        FurnaceUiLayout.ItemStyle style = FurnaceUiLayout.from(config).buttons().get('P').style();

        assertEquals(4, style.materials().size());
        assertEquals("STONE", style.materialAtProgress(0.0D).configuredId());
        assertEquals("STONE", style.materialAtProgress(0.249D).configuredId());
        assertEquals("DIRT", style.materialAtProgress(0.25D).configuredId());
        assertEquals("COBBLESTONE", style.materialAtProgress(0.50D).configuredId());
        assertEquals("GRANITE", style.materialAtProgress(0.75D).configuredId());
        assertEquals("GRANITE", style.materialAtProgress(1.0D).configuredId());
    }

    /** 验证实际渲染时 cook 正向增长，而 burn 按剩余比例从列表末项降到首项。 */
    @Test
    void rendererSelectsCookAndBurnMaterialsFromSnapshotProgress() {
        BukkitTestBootstrap.install();
        YamlConfiguration config = defaultConfig();
        config.set("button.P.display.material", List.of("STONE", "DIRT", "COBBLESTONE", "GRANITE"));
        config.set(
                "button.B.display.material",
                List.of("COAL", "CHARCOAL", "BLAZE_POWDER", "BLAZE_ROD", "LAVA_BUCKET")
        );
        FurnaceUiLayout layout = FurnaceUiLayout.from(config);
        Inventory inventory = Bukkit.createInventory(null, layout.inventorySize(), "test");
        ChestFurnaceRenderer renderer = new ChestFurnaceRenderer(new MessageService(null), layout);

        renderer.render(inventory, snapshot(0.10D, 0.90D));
        assertEquals(Material.STONE, inventory.getItem(layout.positions('P').get(0)).getType());
        assertEquals(Material.LAVA_BUCKET, inventory.getItem(layout.positions('B').get(0)).getType());

        renderer.render(inventory, snapshot(0.90D, 0.10D));
        assertEquals(Material.GRANITE, inventory.getItem(layout.positions('P').get(0)).getType());
        assertEquals(Material.COAL, inventory.getItem(layout.positions('B').get(0)).getType());
    }

    /** 验证材质列表只允许用于 cook/burn，且空列表和非字符串元素会被拒绝。 */
    @Test
    void invalidProgressMaterialListsAreRejected() {
        YamlConfiguration wrongDynamic = defaultConfig();
        wrongDynamic.set("button.C.display.material", List.of("IRON_INGOT", "GOLD_INGOT"));
        assertThrows(IllegalArgumentException.class, () -> FurnaceUiLayout.from(wrongDynamic));

        YamlConfiguration empty = defaultConfig();
        empty.set("button.P.display.material", List.of());
        assertThrows(IllegalArgumentException.class, () -> FurnaceUiLayout.from(empty));

        YamlConfiguration wrongElement = defaultConfig();
        wrongElement.set("button.B.display.material", List.of("COAL", 2));
        assertThrows(IllegalArgumentException.class, () -> FurnaceUiLayout.from(wrongElement));
    }

    /** 创建进度图标渲染测试使用的轻量熔炉快照。 */
    private FurnaceSnapshot snapshot(double cookProgress, double burnRemainingProgress) {
        return new FurnaceSnapshot(
                UUID.randomUUID(),
                UUID.randomUUID(),
                FurnaceState.RUNNING,
                null,
                null,
                null,
                1L,
                cookProgress,
                burnRemainingProgress,
                Math.round(cookProgress * 1_000L),
                1_000L,
                Math.round(burnRemainingProgress * 1_000L),
                1_000L,
                0L,
                FurnaceType.FURNACE,
                1,
                FurnaceUpgradeState.initial(),
                List.of(),
                List.of(),
                List.of(),
                0,
                0L,
                0L
        );
    }

    /** 从测试 classpath 读取实际发布的默认 UI 配置。 */
    private YamlConfiguration defaultConfig() {
        InputStream stream = getClass().getClassLoader().getResourceAsStream("templates/zh_CN/furnace.yml");
        if (stream == null) {
            throw new IllegalStateException("测试资源中缺少中文内置 furnace.yml");
        }
        try (InputStream input = stream) {
            return YamlConfiguration.loadConfiguration(
                    new InputStreamReader(input, StandardCharsets.UTF_8)
            );
        } catch (Exception exception) {
            throw new IllegalStateException("无法读取默认 UI 配置", exception);
        }
    }
}
