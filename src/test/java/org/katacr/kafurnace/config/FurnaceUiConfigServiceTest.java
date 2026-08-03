package org.katacr.kafurnace.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 验证首次 UI 安装、不覆盖用户文件和资源缺失时的预检边界。 */
class FurnaceUiConfigServiceTest {
    /** 验证安装状态检查不会在首次启动时创建 ui 目录。 */
    @Test
    void installationCheckDoesNotCreateUiDirectory(@TempDir Path dataFolder) {
        Path uiFolder = dataFolder.resolve("ui");

        assertFalse(FurnaceUiConfigService.isInstalled(uiFolder));
        assertFalse(Files.exists(uiFolder));
    }

    /** 验证管理员选择模板后一次释放三份菜单。 */
    @Test
    void installsAllThreeMenusFromSelectedLocale(@TempDir Path dataFolder) throws Exception {
        Path uiFolder = dataFolder.resolve("ui");

        FurnaceUiConfigService.InstallResult result = FurnaceUiConfigService.install(
                uiFolder,
                "en_US",
                this::resource
        );

        assertTrue(result.success());
        assertEquals(3, result.copied());
        assertTrue(FurnaceUiConfigService.isInstalled(uiFolder));
        for (String fileName : new String[]{"main.yml", "furnace.yml", "upgrade.yml"}) {
            assertTrue(Files.readString(uiFolder.resolve(fileName)).contains("template-locale: \"en_US\""));
        }
    }

    /** 验证补齐缺失菜单时保留已有用户内容。 */
    @Test
    void fillsMissingMenuWithoutOverwritingExistingFiles(@TempDir Path dataFolder) throws Exception {
        Path uiFolder = dataFolder.resolve("ui");
        Files.createDirectories(uiFolder);
        Files.writeString(uiFolder.resolve("main.yml"), "user-main", StandardCharsets.UTF_8);
        Files.writeString(uiFolder.resolve("furnace.yml"), "user-furnace", StandardCharsets.UTF_8);

        FurnaceUiConfigService.InstallResult result = FurnaceUiConfigService.install(
                uiFolder,
                "zh_CN",
                this::resource
        );

        assertTrue(result.success());
        assertEquals(1, result.copied());
        assertEquals("user-main", Files.readString(uiFolder.resolve("main.yml")));
        assertEquals("user-furnace", Files.readString(uiFolder.resolve("furnace.yml")));
        assertTrue(Files.readString(uiFolder.resolve("upgrade.yml")).contains("template-locale: \"zh_CN\""));
    }

    /** 验证内置资源预检失败时不会留下半套 UI 文件。 */
    @Test
    void missingBundledResourceLeavesUiDirectoryUntouched(@TempDir Path dataFolder) {
        Path uiFolder = dataFolder.resolve("ui");

        FurnaceUiConfigService.InstallResult result = FurnaceUiConfigService.install(
                uiFolder,
                "zh_CN",
                path -> path.endsWith("upgrade.yml") ? null : resource(path)
        );

        assertFalse(result.success());
        assertFalse(Files.exists(uiFolder));
    }

    /** 从测试 classpath 返回一份内置菜单资源。 */
    private InputStream resource(String path) {
        return getClass().getClassLoader().getResourceAsStream(path);
    }
}
