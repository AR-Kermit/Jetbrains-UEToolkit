# UE Toolkit 3.5.0 兼容性记录

支持 Windows 版 Rider 2024.3 至 2026.3 系列。插件 ID 保持为 `com.arkermit.uetoolkit`。Gradle 和离线发布构建以 Rider 2024.3 为最低 API 基线，使用 Java 21 字节码。版本范围由 `src/main/resources/META-INF/plugin.xml` 中的 `243` 和 `263.*` 指定，参见 [JetBrains 构建号规则](https://plugins.jetbrains.com/docs/intellij/build-number-ranges.html)。

## 2026-12-16 验证结果

以下各项使用同一份 `UEToolkit-3.5.0.zip`。测试平台为 Windows 11 x64，使用各版本自带的 JetBrains Runtime。表中每行均通过扩展点检查。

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

本次安装包的 SHA-256 为 `bb86b5a9bb28246b6ef4ca53f8bc1cc77180aad8aee537bbc12578ed6d778025`。重新打包会改变时间戳，应按当次报告校验。

- 用 2024.3 编译并运行 131 项静态检查，校验全部发布类的字节码版本、插件描述文件和 ZIP 结构。在 2024.3 和 2026.3.1 上运行文本与 JSON 构建回放、增量日志读取、工程识别和配置模型测试。
- 逐个启动真实 Rider，使用临时空解决方案和样本日志。检查工具窗口、标题栏命令、Rider 构建状态读取及恢复空闲、进度与诊断、日志多选与预览、横向滚动、侧栏、配置检索、设置及本地化。每次检查 6 张新截图。自检只向沙箱副本加入测试监听器，另用原始发布 JAR 在 2024.3 和 2026.3 检查插件加载。
- 2024.3 的沙箱启动参数关闭了内置浏览器，规避欢迎页在本机的 JCEF 崩溃。该版本界面自检还暂时停用了 dotTrace/dotMemory，避免分析器迁移配置时阻塞后端。测试结束恢复临时配置。插件本身不会改动这些功能或用户的信任列表。
- 覆盖范围按上表中的实际构建号计算。没有逐个测试其他补丁版本、EAP、其他操作系统或真实 UE 工程的完整编译、取消及并发构建。发布前的实机检查见[发布清单](PUBLISH.md)。

## 复测

1. 从 [Rider 正式版下载记录](https://data.services.jetbrains.com/products/releases?code=RD&type=release) 选择表中前 7 个版本的 Windows ZIP，按各自的 `checksumLink` 校验 SHA-256 后，解压到 `build/compat/RD-2024.3`、`build/compat/RD-2025.1` 等目录。每个目录应直接包含 `build.txt`、`jbr` 和 `lib`。也可给 `compat.py` 传入 `--sdks` 指定这些目录的父目录。
2. 将 [JetBrains Plugin Verifier CLI 1.411](https://packages.jetbrains.team/maven/p/intellij-plugin-verifier/intellij-plugin-verifier/org/jetbrains/intellij/plugins/verifier-cli/1.411/verifier-cli-1.411-all.jar) 保存到 `build/compat/verifier.jar`。本次验证器的 SHA-256 为 `d6cc1c1f17761bb5efff187f98b63fb792c7ef2a2fb9202bb5dbea05ebc02bfa`。
3. 在项目根目录运行以下命令。最后一行将本机 Rider 加入测试，请将 `RIDER_HOME` 设为其安装根目录。仅验证前 7 个版本时，省略 `--extra` 及其参数。

```powershell
python tools/test.py build/compat/RD-2024.3
python tools/build.py --rider build/compat/RD-2024.3
python tools/compat.py --ui --extra "$env:RIDER_HOME"
```

省略 `--ui` 时只验证安装包、扩展点和二进制兼容性。脚本在 `build/compat/verification-*` 中按构建号保存报告，核对每份官方结论和安装包哈希。检查未通过时返回非零退出码，全部完成时打印 `COMPATIBILITY OK`。界面截图保存在 `build/sandbox/<构建号>/screenshots/<语言>/`。详见 [JetBrains 插件兼容性验证说明](https://plugins.jetbrains.com/docs/intellij/verifying-plugin-compatibility.html)。
