# KaFurnace

KaFurnace 第一版 DEMO 使用原版熔炉界面，实现完全虚拟的个人熔炉。

## 当前范围

- `/kafurnace` 或 `/kf` 打开个人熔炉；
- 支持普通左右键和 Shift 点击放入、取出原料与燃料；
- 结果槽只能取出，并按取出比例结算经验；
- 界面关闭后继续后台熔炼，进度按绝对毫秒时间计算，不按 Tick 累加；
- 玩家离线时暂停，登录后恢复；
- SQLite 保存虚拟槽位、加工、燃烧和经验状态；
- `lang/zh_CN.yml` 与 `lang/en_US.yml` 支持全局语言配置，并自动补全新版本缺失键；
- 不使用 NMS。

熔炼途中改变物品时：

- 同签名原料只改变数量时保留加工进度；
- 原料取空或更换为不同物品时重置加工进度；
- 已经点燃的燃料已经被消耗，取走燃料槽余量不会取消当前燃烧时间；
- 输出满或不兼容时停止产出且不消耗输入；
- 每次 GUI 事务先按点击发生的绝对时间结算，再执行物品搬运。

暂不支持拖拽到顶部槽位、数字键交换、双击收集、漏斗、高炉、烟熏炉、自定义配方和离线升级。

## 运行

第一版通过内嵌并重定位的 Libby 在 `onLoad` 阶段检查 SQLite JDBC `3.42.0.0`。首次启动需要访问 Maven Central 或阿里云 Maven 镜像，依赖会复用服务端根目录的 `libraries` 文件夹，不会重复打包进插件 JAR。

运行后文件：

- `plugins/KaFurnace/config.yml`：语言、引擎周期、检查点设置；配置版本升级时先备份旧文件，再保留新版仍存在的用户键；
- `plugins/KaFurnace/lang/`：中英文消息，可修改已有值；
- `plugins/KaFurnace/furnaces.db`：虚拟槽位和熔炼状态；
- `libraries/org/xerial/sqlite-jdbc/`：共享 SQLite JDBC 运行库。

## 构建

构建目标固定为 JDK 17。正常联网构建：

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew clean build
```

本机已有 Spigot API 缓存时可离线构建：

```bash
JAVA_HOME=/usr/lib/jvm/java-17-openjdk-amd64 ./gradlew clean build --offline \
  -PspigotApiLocal=/absolute/path/to/spigot-api-1.16.5-R0.1-SNAPSHOT.jar
```

产物位于 `build/libs/KaFurnace-0.1.0-demo.jar`。

当前限制与上线前待验证项见 [DEMO_REMAINING_RISKS.md](DEMO_REMAINING_RISKS.md)。
