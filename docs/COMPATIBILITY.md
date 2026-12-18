# UE Toolkit 3.5.1 兼容性记录

支持 Windows 版 Rider 2024.3 至 2026.3 系列。插件 ID 保持为 `com.arkermit.uetoolkit`。Gradle 和离线发布构建以 Rider 2024.3 为最低 API 基线，使用 Java 21 字节码。版本范围由 `src/main/resources/META-INF/plugin.xml` 中的 `243` 和 `263.*` 指定，参见 [JetBrains 构建号规则](https://plugins.jetbrains.com/docs/intellij/build-number-ranges.html)。

## 2026-12-18 验证结果

以下各项使用同一份 `UEToolkit-3.5.1.zip`。测试平台为 Windows 11 x64，使用各版本自带的 JetBrains Runtime。表中每行均通过扩展点检查。

| Rider | 实测构建号 | JBR | Plugin Verifier 1.411 | 英文界面 | 简体中文界面 |
| --- | --- | --- | --- | --- | --- |
| 2024.3 | RD-243.21565.191 | 21.0.5 | Compatible | 通过 | 通过 |
| 2025.1 | RD-251.23774.437 | 21.0.6 | Compatible | 通过 | 通过 |
| 2025.2 | RD-252.23892.524 | 21.0.7 | Compatible | 通过 | 通过 |
| 2025.3 | RD-253.28294.88 | 21.0.8 | Compatible | 通过 | 通过 |
| 2026.1 | RD-261.22158.335 | 25.0.2 | Compatible | 通过 | 通过 |
| 2026.2 | RD-262.8665.328 | 25.0.3 | Compatible | 通过 | 通过 |
| 2026.3 | RD-263.7307.258 | 25.0.4.1 | Compatible | 通过 | 通过 |
| 2026.3.1 | RD-263.8311.205 | 25.0.5.1 | Compatible | 通过 | 通过 |

本次安装包的 SHA-256 为 `ec356eb248e8608f54f8711331c10eab12714f02742e6289581bede0f17999fa`。重新打包会改变时间戳，应按当次报告校验。

- 用 Rider 2024.3 编译并通过 140 项静态检查，核对插件描述文件、Java 21 字节码、许可证和 ZIP 结构。表中 8 个构建均通过文本与 JSON 构建回放、增量日志读取、工程识别、配置检索和忽略规则测试。
- 逐个启动真实 Rider，使用临时空解决方案和模拟日志完成 16 次界面自检。检查了重新构建后保留筛选、右键忽略与恢复、规则搜索和删除、无效正则校验、各级别计数、日志预览、配置检索及项目支持面板。每次核对 10 张新截图。自检监听器只加入沙箱副本，另用原始发布 JAR 在 2024.3 和 2026.3.1 检查插件加载。
- 2024.3 的沙箱启动参数关闭了内置浏览器，规避欢迎页在本机的 JCEF 崩溃。该版本界面自检还暂时停用了 dotTrace/dotMemory，避免分析器迁移配置时阻塞后端。测试结束恢复临时配置。2026.1 的中文自检曾被首次启动的“新界面引导”对话框阻塞。仅在该版本自检进程中关闭此引导后，中英文自检均通过。插件本身不会改动这些功能或用户的信任列表。
- 覆盖范围按上表中的实际构建号计算。没有逐个测试其他补丁版本、EAP、其他操作系统或真实 UE 工程的完整编译、取消及并发构建。发布前的实机检查见[发布清单](PUBLISH.md)。

[查看 3.5.0 兼容性记录](https://github.com/AR-Kermit/Jetbrains-UEToolkit/blob/3.5.0/docs/COMPATIBILITY.md)

## 复测

1. 从 [Rider 正式版下载记录](https://data.services.jetbrains.com/products/releases?code=RD&type=release) 选择表中前 7 个版本的 Windows ZIP，按各自的 `checksumLink` 校验 SHA-256 后，解压到 `build/compat/RD-2024.3`、`build/compat/RD-2025.1` 等目录。每个目录应直接包含 `build.txt`、`jbr` 和 `lib`。也可给 `compat.py` 传入 `--sdks` 指定这些目录的父目录。
2. 将 [JetBrains Plugin Verifier CLI 1.411](https://packages.jetbrains.team/maven/p/intellij-plugin-verifier/intellij-plugin-verifier/org/jetbrains/intellij/plugins/verifier-cli/1.411/verifier-cli-1.411-all.jar) 保存到 `build/compat/verifier.jar`。本次验证器的 SHA-256 为 `d6cc1c1f17761bb5efff187f98b63fb792c7ef2a2fb9202bb5dbea05ebc02bfa`。
3. 在项目根目录运行以下命令。将 `RIDER_HOME` 设为本机 Rider 的安装根目录。仅验证前 7 个版本时，跳过本机 Rider 的回放测试并省略 `--extra` 及其参数。

```powershell
foreach ($version in "2024.3","2025.1","2025.2","2025.3","2026.1","2026.2","2026.3") {
    python tools/test.py "build/compat/RD-$version"
    if ($LASTEXITCODE -ne 0) { throw "Rider $version tests failed" }
}
python tools/test.py "$env:RIDER_HOME"
if ($LASTEXITCODE -ne 0) { throw "Local Rider tests failed" }
python tools/build.py --rider build/compat/RD-2024.3
if ($LASTEXITCODE -ne 0) { throw "Package build failed" }
python tools/compat.py --ui --extra "$env:RIDER_HOME"
```

省略 `--ui` 时只验证安装包、扩展点和二进制兼容性。脚本在 `build/compat/verification-*` 中按构建号保存报告，核对每份官方结论和安装包哈希。检查未通过时返回非零退出码，全部完成时打印 `COMPATIBILITY OK`。界面截图保存在 `build/sandbox/<构建号>/screenshots/<语言>/`。详见 [JetBrains 插件兼容性验证说明](https://plugins.jetbrains.com/docs/intellij/verifying-plugin-compatibility.html)。
