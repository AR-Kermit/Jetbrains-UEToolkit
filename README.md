# UE Toolkit · Rider 的 UE 工具箱

在同一个工具窗口里选择构建预设、跟踪 Unreal 构建和 Cook 进度、打包项目、控制 UE 编辑器、查看运行日志并定位 INI 配置。界面跟随 Rider 的语言设置，支持简体中文和英文。

[下载 3.5.1](https://github.com/AR-Kermit/Jetbrains-UEToolkit/releases/tag/3.5.1) · [赞助开发](#赞助开发) · [贡献指南](CONTRIBUTING.md) · [GPL-3.0-only](LICENSE)

<table>
  <tr>
    <td align="center">
      <a href="https://plugins.jetbrains.com/embeddable/card/37376" title="查看 JetBrains 官方插件卡片">
        <picture>
          <source media="(prefers-color-scheme: dark)" srcset="src/main/resources/META-INF/pluginIcon_dark.svg">
          <img src="src/main/resources/META-INF/pluginIcon.svg" width="48" height="48" alt="UE Toolkit 官方插件卡片">
        </picture>
      </a>
    </td>
    <td>
      <strong><a href="https://plugins.jetbrains.com/plugin/37376-ue-toolkit">UE Toolkit</a></strong> · AR_Kermit<br>
      Rider 2024.3 – 2026.3.x · Windows
    </td>
    <td align="center">
      <a href="https://plugins.jetbrains.com/embeddable/install/37376"><img src="docs/marketplace/install-to-rider.svg" width="172" height="40" alt="Install to Rider · 打开 JetBrains 官方安装按钮"></a>
    </td>
  </tr>
</table>

![构建进度](docs/marketplace/screenshots/01-build.png)

## 3.5.1 更新日志

- **按项目忽略问题和运行日志。** 右键忽略单条记录，或在[设置页](docs/marketplace/screenshots/04-settings.png)搜索和管理普通文本、正则表达式规则。可以分别指定规则适用于构建问题、运行日志或两者。
- **查看忽略项及级别计数。** “显示已忽略”旁显示命中的条目数。勾选后，忽略项保留原级别和颜色，旁边标记 ⊘，并正常计入统计。各级别菜单显示对应条目数。
- **保留筛选条件。** 重新构建、刷新或重开项目后，搜索词、多选条件和“显示已忽略”开关继续生效。已移除问题页的重置按钮，清空搜索词或在对应菜单中点击“全选”即可取消筛选。
- **集中提供项目链接。** 点击标题栏的爱心图标，可查看源代码、反馈问题或支持开发。

## 安装与使用

3.5.1 使用同一个安装包覆盖平台 243 至 263.*。实测构建号和测试范围见[兼容性记录](docs/COMPATIBILITY.md)。

**从旧版迁移**  3.1.2 起插件 ID 为 `com.arkermit.uetoolkit`。Rider 会将其识别为独立插件。如果已安装 3.1.1 或更早版本，请先卸载旧版，避免工具窗口和操作重复注册。

1. 点击上方 **Install to Rider** 从插件市场安装。也可直接下载 [UEToolkit-3.5.1.zip](https://github.com/AR-Kermit/Jetbrains-UEToolkit/releases/download/3.5.1/UEToolkit-3.5.1.zip)，无需解压，在 Rider 中通过 **Settings → Plugins → 齿轮 → Install Plugin from Disk…** 选择该文件，按提示重启。
2. 从 **工具 → UE 工具箱**（英文界面为 **Tools → UE Toolkit**）直接打开需要的工具。也可以在 **View → Tool Windows** 中打开 UE Toolkit，或在 **Settings → Keymap** 中为各工具分配快捷键。
3. 工具箱会在解决方案目录和下两级目录内查找 `.uproject`。点击工具箱左上角的项目名或“选择项目”，可手动指定 `.uproject`，也可选择“自动检测”恢复自动匹配。选择按 Rider 项目记忆。

**折叠侧栏**  点击左侧栏底部的箭头即可在文字和图标模式之间切换。收起后悬停图标可查看名称，点击顶部图标仍能切换项目。每个 Rider 项目单独记住折叠状态。

**自定义侧栏**  右键单击某项功能可直接隐藏它。右键单击左侧栏空白处可查看全部功能，勾选显示，取消勾选隐藏。选择按 Rider 项目保存，收起侧栏后也可操作。隐藏构建进度后，构建不会自动打开工具窗口。仍可从“工具 → UE 工具箱”临时打开隐藏的页面。

**切换语言**  在 Rider 设置中搜索 `Language and Region`（语言和区域），选择 English 或简体中文，按 IDE 提示重启。其他语言使用英文资源。UBT 原始日志、编译器诊断和 INI 值保留原文。[英文界面预览](docs/marketplace/screenshots/en/01-build.png)

插件描述和更新说明提供英文和简体中文。切换工具箱中的 UE 工程不会切换 Rider 解决方案，标题栏中的构建、重建和取消仍针对 Rider 当前解决方案。

## 工具页

| 页面 | 常用操作 |
| --- | --- |
| [构建进度](docs/marketplace/screenshots/01-build.png) | 查看 UBT 进度、剩余时间、动作、问题和构建日志。点击状态栏中的 UE 进度可返回构建页。 |
| [运行日志](docs/marketplace/screenshots/02-runtime.png) | 查看 `Saved/Logs/<项目名>.log`，可多选类别和级别，叠加文本搜索，暂停或跟随最新输出，复制完整行。 |
| UE 编辑器控制 | 查看连接状态和进程号，控制 PIE、附加调试器、触发 Live Coding、配置联机调试、切换地图、执行控制台命令和 Python 脚本。 |
| 游戏辅助（Beta） | 默认隐藏。查看 PIE 中的角色、Actor 和组件，监控或修改属性，定位对象并执行常用调试命令。[独立客户端使用说明](docs/GAME_ASSIST.md) |
| 打包构建（Beta） | 默认隐藏。对工具箱选中的工程执行 Cook、打包和归档，查看包数、阶段、错误及警告，单独停止当前任务。 |
| [配置检索](docs/marketplace/screenshots/03-config.png) | 在项目和本地插件的 Config 目录中搜索 INI 声明，筛选数组操作或重复键，双击定位原始行，用 Ctrl+C 复制带节名的配置。 |

### UE 编辑器控制

在 Rider 中启用 UnrealLink，在 UE 编辑器中启用与之匹配的 RiderLink，再打开同一个工程。顶部显示连接的工程名、进程号、PIE 和编译状态。连接的工程名与工具箱所选工程名不一致时，远程操作会禁用。工具箱保留原有的“运行日志”页，原生 UnrealLink 日志窗口仍可从 Rider 打开。[JetBrains 的 UnrealLink 与 RiderLink 说明](https://www.jetbrains.com/help/rider/Unreal_Engine__UnrealLink_RiderLink.html)

- **运行和调试**　点击“运行”使用 UE 当前的运行配置。运行中可暂停或停止，暂停后可单帧执行或继续。附加调试器和 Live Coding 调用 Rider 原生命令，具体编译方式取决于 UE 启用的 Live Coding 或热重载功能。
- **联机预设**　选择单人、双人监听服务器或专用服务器，点击“应用预设”写入 UE 的运行设置，再点击“运行”。可另存为项目预设，调整网络模式、玩家数、独立服务器、进程、窗口和出生位置。选择预设本身不会改变 UE 设置。
- **切换地图**　从项目 Content 目录扫描的地图中选择，或填写资源路径，例如 /Game/Maps/Harbor。停止 PIE、保存修改后再打开。脚本检测到未保存的地图或资源时会拒绝切换。
- **控制台命令**　选择编辑器或当前编辑器进程内的 PIE 世界，输入命令后按 Enter 执行。另一个进程中的客户端或服务器不属于当前编辑器世界。命令的实际效果和日志可在 UE 中查看。
- **自定义 Python**　可直接编辑代码、打开 UTF-8 编码的 .py 文件，或将脚本保存在当前 Rider 项目的脚本库。载入脚本后点击“运行脚本”才会执行。输出和报错显示在下方。脚本可修改工程，请只运行可信代码，避免在脚本库中保存密钥。

联机预设和脚本接口按 Rider 2026.3 的 UnrealLink 通信模型实现。地图、控制台和 Python 操作需要 RiderLink 的 RiderAgentTools 模块及 UE 的 Python Editor Script Plugin。单次脚本请求的超时为 60 秒。连接中断或等待超时后，请先在 UE 中确认结果再决定是否重试。

### 游戏辅助（Beta）

Rider 中右键单击侧栏空白处，勾选“游戏辅助（Beta）”，打开页面后点击“连接”。策划可使用 Windows 独立客户端，无需安装 Rider。两个入口共用界面和数据协议，均需在本机 UE 编辑器中启用 Python Editor Script Plugin，并以编辑器内的 PIE 世界为调试目标。详见[游戏辅助使用与扩展说明](docs/GAME_ASSIST.md)。

### 打包构建（Beta）

右键单击左侧栏空白处，勾选“打包构建（Beta）”即可显示入口。隐藏入口不会中止正在执行的任务。

1. 确认左上角的工程，选择引擎安装目录和归档目录。工具箱按工程关联版本查找本机引擎，也可手动指定引擎根目录。归档默认写入工程的 `Saved/Packages`。
2. 选择“仅 Cook”“Cook 并打包”或“打包已 Cook 的内容”。最后一项复用本地 Cook 结果，请确认内容和平台一致。按需选择平台、游戏配置、代码编译、增量 Cook、Cook 全部内容、Pak、IoStore、压缩和运行库。地图可留空使用项目设置，或用 `+` 分隔，如 `/Game/Maps/A+/Game/Maps/B`。
3. 点击“预览参数”检查选项，点击“开始”运行该引擎的 AutomationTool。需要已编译的 AutomationTool、相应平台的工具链和 SDK。该页面跟踪由它启动的任务，使用独立的打包配置，切换页面时继续执行。停止任务或关闭项目会终止本次进程树，已产生的文件保留。
4. Cook 阶段使用引擎报告的已处理包数和当前总数计算百分比。总数可能随依赖发现变化。其余阶段显示阶段名称，最后以进程退出码判断结果。[Epic 的构建与打包说明](https://dev.epicgames.com/documentation/en-us/unreal-engine/build-operations-cooking-packaging-deploying-and-running-projects-in-unreal-engine)

### 阅读长消息

运行日志的“消息”列和构建问题的“内容”列会按筛选结果中最长的一条自动调整宽度。表格超出窗口时，可拖动表格底部的横向滚动条查看末尾。点击“消息”或“内容”列会更新预览，横向阅读位置保持不变。跟随最新日志只滚动纵向位置。

单击一行即可在底部查看自动换行的完整预览。可以滚动预览、选中文字复制，也可以点击“复制原文”或“复制详情”复制整条记录。切换筛选条件时，若选中行仍在结果里，预览会保留阅读位置。

### 配置与日志

- 保存 INI 文件后，点击配置检索页的“刷新”重新读取磁盘内容。
- 配置保留文件中的重复项与数组操作符。重复键按节名与去掉数组操作符的键名匹配，不区分大小写。结果按声明展示，不推断引擎最终生效值。单个配置文件上限为 4 MiB，配置最多索引 50,000 条。
- 运行日志页只在可见且未暂停时轮询。打开或继续时从 UTF-8 日志末尾最多 2 MiB 开始读取，保留最近 5,000 行。单独指定的日志文件和其他进程实例的日志不会合并。[Epic 日志说明](https://dev.epicgames.com/documentation/en-us/unreal-engine/logging-in-unreal-engine)

## 构建页说明

标题栏提供 Rider 自带的构建、重新构建和取消命令，以及工具箱设置。点击设置齿轮左侧的爱心按钮，打开“UE 工具箱项目与支持”面板，可访问 [GitHub 仓库](https://github.com/AR-Kermit/Jetbrains-UEToolkit)、[插件主页与评价](https://plugins.jetbrains.com/plugin/37376-ue-toolkit)、[反馈问题或提出功能建议](https://github.com/AR-Kermit/Jetbrains-UEToolkit/issues)、[参与讨论](https://github.com/AR-Kermit/Jetbrains-UEToolkit/discussions)或[赞助开发](#赞助开发)。

构建按钮右边的预设菜单会切换 Rider 当前解决方案配置，构建和重建均沿用 Rider 命令。Win64 下的开发模式默认选择 `Development Editor`，调试模式选择 `DebugGame Editor`，调试游戏模式选择 `Development`（Game 目标），发布选择 `Shipping`。选择“跟随 Rider”保留原有配置。可从当前预设另存为新预设，修改名称、解决方案配置、平台，再从菜单中编辑或删除。若 Rider 找不到预设指定的配置，工具箱会先询问是否使用当前配置构建。

构建日志和打包输出中的可识别文件路径会显示为带下划线的链接。单击可在 Rider 中打开文件，并根据 `File.cpp(42,7)` 或 `File.cpp:42:7` 等位置标记跳转到对应行列。

点击进度摘要右侧的“打开构建日志”可在 Rider 中打开 UBT 的 `Log.txt`，文本日志不存在或不可读时打开 `Log.json`。动作、问题和日志页签都能使用这个按钮。

摘要显示构建状态、目标、平台、配置、动作进度和耗时。总动作数未知时显示动态进度条。动作全部输出后仍需等待 UBT 报告最终结果。并行构建时，“最近动作”仅表示最新一条输出。

| 页签 | 使用方式 |
| --- | --- |
| 动作 | 按编译、链接或其他动作筛选，叠加级别多选和关键字搜索，点击表头排序。动作颜色取自该条 UBT 输出的级别。记录间隔是相邻输出的时间差，不能据此判断单个动作的耗时。 |
| 问题 | 可多选级别、文件、插件和代码，搜索内容、路径或代码。单击查看并复制详情，双击或按 Enter 跳转到可定位的源码。 |
| 日志 | 可多选错误、警告、信息、调试和其他级别，结合文字搜索，取消“跟随最新”可停下来阅读。筛选覆盖缓存内的所有记录。 |

**忽略问题和运行日志**　在“问题”或“运行日志”中右键忽略一条记录。构建问题按级别、文件路径、行号、代码和消息精确匹配，运行日志按级别、类别和消息匹配，不受时间或帧号影响。

两个页面各自保存“显示已忽略”开关。开关旁显示当前缓存中已忽略的条目数，同一条记录命中多条规则也只计一次。关闭时，忽略项隐藏且不计数。打开时，忽略项保留原级别和颜色，只在级别旁标记 ⊘，并正常计入筛选、摘要、页签和后续通知。原始日志和 UBT 报告的构建结果保持不变。

在 **设置 → 工具 → UE 工具箱 → 问题忽略列表** 中可按条目内容或应用范围搜索，也可添加或删除规则。搜索不区分大小写，按字面匹配正则片段。规则可选择仅用于问题、仅用于运行日志或两者通用。普通文本按不区分大小写的子串匹配。勾选“正则”后，按 Java 正则表达式分别匹配消息、问题代码、文件路径或运行日志类别。例如，使用 `^C49\d{2}$` 匹配 C4900 至 C4999。正则回溯过多时，该字段按未匹配处理。右键取消忽略可为匹配规则的单条记录添加例外。

动作、问题、构建日志和运行日志的级别菜单显示各级别的条目数，按“显示已忽略”开关决定是否包含忽略项，不受其他筛选条件影响。同一个筛选框内勾选的任一项均可匹配，多个筛选框和关键字同时生效。点击“清空选择”后可只勾选需要的项，点击“全选”可恢复显示。错误消息为红色，警告为橙黄色，调试信息为灰色。

动作、问题、构建日志、运行日志和配置检索的筛选条件按 Rider 项目保存，重新构建、刷新或重开项目后保留。摘要和状态栏始终反映整次构建，问题页单独显示筛选结果。日志级别可能也应用于同一条编译诊断的多行源码上下文，因此日志行数与问题数会不同。

## 设置

点击标题栏齿轮，或进入 **设置 → 工具 → UE 工具箱**（**Settings → Tools → UE Toolkit**）。默认显示构建进度，可将其他工具页设为初始页。构建预设、打包选项、忽略列表、筛选条件和手动选择的工程路径按项目保存，其他设置对所有项目生效。

- 默认在工具窗口隐藏时自动显示构建页。若正在使用其他工具，侧栏会显示构建状态并保留当前页面。可以关闭自动显示或指定构建页签。
- 默认在构建失败时切到问题页。没有诊断时切到日志页。可以关闭自动切换。
- 可关闭预计剩余时间。估算依据是已有动作的平均完成速度，链接阶段可能有较大偏差。
- 通知可以选择成功或失败时、仅失败时或从不。取消和结果未知均不弹出成功或失败通知。

插件沿用原有设置文件和构建页签操作 ID。若本地仍保留 1.x 配置，插件会读取自动打开、结束通知和默认页签设置。

## 数据来源和限制

- 构建服务每 400 毫秒检查一次 `%LOCALAPPDATA%\UnrealBuildTool\Log.json`，按行读取新增的 JSON。打开项目时会跳过日志已有内容，因此中途打开 Rider 可能只能看到部分进度。
- UBT 的 `Log-backup-*.json` 是旧日志的备份，单个文件未必对应一次完整的项目编译。工具箱不会扫描、回放或删除这些文件。插件也不会保存构建档案。
- 只有识别到目标、生成 makefile、动作总数、编译动作或目标已是最新等构建标记才会展示。仅查询目标或输出一行结果不会替换上次构建。没有写入上述路径、在产生标记前就失败或只输出到控制台的任务可能不会显示，请查看 Rider 的 Build 窗口。
- 插件用同目录 `Log.txt` 头部的项目参数与选中或唯一匹配的 `.uproject` 交叉核对。无法定位工程文件时，仅在 Rider 报告该项目正在构建时接收日志。多个工程共用一个日志路径，缺少项目参数或并发构建时无法保证匹配。
- 成功、失败、取消以 UBT 的明确结果为准。若日志被替换，或观察到 Rider 从构建中回到空闲且日志持续静默，仍无结果则显示“结果未知”。仅凭静默不会判为取消。外部进程异常退出且未写入结果时，可能要等到日志被替换。
- 构建页保留最近 5,000 条动作、2,000 条去重诊断和 20,000 条日志，日志页显示最近 5,000 条匹配记录。项目关闭后释放缓存。

## 工程目录

| 路径 | 用途 |
| --- | --- |
| `src/main/java/com/uecpp/toolkit/` | 工具箱侧栏、项目选择、运行日志与配置检索。 |
| `src/main/java/com/uecpp/buildprogress/` | 原有构建跟踪、界面和设置兼容代码。 |
| `src/main/resources/META-INF/` | 插件描述文件及市场用的浅色、深色图标。 |
| `src/main/resources/icons/` | 工具窗口、动作和状态的界面图标。 |
| `src/main/resources/messages/` | 英文默认资源和简体中文翻译，共用相同的消息键。 |
| `src/test/java/` | 解析回放、静态校验与 Rider 界面自检。 |
| `tools/fixtures.py` | 生成用于回放和界面自检的模拟 UBT 日志。 |
| `tools/` | 离线构建与验证脚本，共用 `project.py` 定位工程和 Rider。 |
| [docs/marketplace/screenshots/](docs/marketplace/screenshots/) | 准备用于市场页面的截图，与构建缓存分开保存。 |
| `build/distributions/` | 可安装的版本化 ZIP。 |
| `build/offline/` | 离线构建临时文件，结束后自动清理。 |
| `build/sandbox/` | Rider 测试实例的设置、插件副本、日志与截图。 |

## 离线开发

在 Windows 上使用本机 Rider 的 JBR 和 Python 3.8 或更高版本。安装在自定义目录时，将环境变量 `RIDER_HOME` 设为含 `build.txt`、`jbr` 和 `lib` 的 Rider 根目录。未设置时依次查找 `%LOCALAPPDATA%\Programs\Rider` 和 `%ProgramFiles%\JetBrains\Rider`。

```powershell
python tools/test.py
python tools/build.py
python tools/eps.py
python tools/smoke.py --selftest --locale=en
python tools/smoke.py --selftest --locale=zh-CN
```

离线构建优先使用 `build/compat/RD-2024.3` 下的最低版本 SDK，可用 `--rider` 指定其他路径。未找到该 SDK 时，构建脚本会使用本机 Rider 进行开发构建。发布前请按[兼容性记录](docs/COMPATIBILITY.md)在最低版本编译并验证同一份 ZIP。

前三步分别运行日志回放、打包校验、扩展点检查。最后两步分别启动英文和简体中文的 Rider 测试实例，截图保存在 `build/sandbox/screenshots/en/` 和 `build/sandbox/screenshots/zh-CN/`。测试和自检会自动在 `build/fixtures/` 生成模拟日志，不会触发真实工程编译。自检只在独立测试配置中临时信任当次生成的空解决方案目录，退出时恢复该配置。

直接运行 Java 回放测试前，可用 `python tools/fixtures.py` 单独生成样本。使用 Gradle 时，可通过 `-PriderHome=build/compat/RD-2024.3` 指定已解压的 Rider SDK。版本号由 `src/main/resources/META-INF/plugin.xml` 提供。更多信息见 [发布说明](docs/PUBLISH.md)。

## 赞助开发

如果 UE Toolkit 帮你节省了排查构建问题的时间，欢迎通过 [爱发电](https://ifdian.net/a/ar_kermit) 或 [Liberapay](https://liberapay.com/AR_Kermit/donate) 支持后续开发和 Rider 版本适配。也可以用支付宝或微信扫描下方二维码。感谢你的支持！

<table>
  <tr>
    <th align="center">支付宝</th>
    <th align="center">微信支付</th>
  </tr>
  <tr>
    <td align="center"><img src="src/main/resources/support/alipay.png" width="184" alt="支付宝赞助二维码"></td>
    <td align="center"><img src="src/main/resources/support/wechat.png" width="184" alt="微信支付赞助二维码"></td>
  </tr>
</table>

## 许可证

Copyright © 2026 AR_Kermit

UE Toolkit 按 [GNU 通用公共许可证第 3 版](LICENSE)（`GPL-3.0-only`，仅第 3 版）授权，不提供任何担保。允许商业使用、修改和再分发。分发受此协议约束的衍生作品时，须按 GPL 第 3 版授权，并按协议要求向接收者提供对应源码。仅使用插件开发游戏不会改变游戏本身的许可证。

Gradle Wrapper 及其启动脚本沿用 [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)，许可证随 `gradle-wrapper.jar` 提供。
