package org.katacr.kafurnace.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

/** 验证中英文内置主菜单和升级菜单满足发布布局约束。 */
class NavigationUiLayoutTest {
    /** 验证两个语言模板提供十个熔炉位置、购买入口和普通动作按钮。 */
    @Test
    void bundledMainMenusProvideTenFurnaceSlots() {
        for (String locale : new String[]{"zh_CN", "en_US"}) {
            NavigationUiLayout layout = NavigationUiLayout.main(load(locale, "main.yml"));

            assertEquals(10, layout.positions('f').size());
            assertTrue(layout.positions('u').isEmpty());
            assertFalse(layout.positions('b').isEmpty());
            assertEquals(
                    List.of("close", "command: main"),
                    layout.actionsAt(layout.positions('T').get(0)).leftClick()
            );
        }
    }

    /** 验证两个语言模板都提供三种设备类型和返回入口。 */
    @Test
    void bundledUpgradeMenusProvideAllCookingTypes() {
        for (String locale : new String[]{"zh_CN", "en_US"}) {
            NavigationUiLayout layout = NavigationUiLayout.upgrade(load(locale, "upgrade.yml"));

            assertFalse(layout.positions('n').isEmpty());
            assertFalse(layout.positions('b').isEmpty());
            assertFalse(layout.positions('s').isEmpty());
            assertFalse(layout.positions('r').isEmpty());
        }
    }

    /** 从测试 classpath 读取指定内置菜单模板。 */
    private YamlConfiguration load(String locale, String fileName) {
        String path = "templates/" + locale + "/" + fileName;
        InputStream stream = getClass().getClassLoader().getResourceAsStream(path);
        if (stream == null) {
            throw new IllegalStateException("测试资源中缺少 " + path);
        }
        try (InputStream input = stream) {
            return YamlConfiguration.loadConfiguration(
                    new InputStreamReader(input, StandardCharsets.UTF_8)
            );
        } catch (Exception exception) {
            throw new IllegalStateException("无法读取 " + path, exception);
        }
    }
}
