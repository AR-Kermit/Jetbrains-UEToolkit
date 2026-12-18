# 游戏辅助（Beta）

在本机 Unreal Editor 中预览和调试 PIE 对象。只需选用一个入口。同一编辑器同时保留一个游戏辅助会话，重新配对会断开上一个会话。没有独立游戏进程、远端服务器或 Shipping 包的接入能力。

## 给策划的 Windows 客户端

1. 在 UE 编辑器的插件管理器中启用 **Python Editor Script Plugin**，按提示重启编辑器。无需安装 Rider、RiderLink 或系统 Python。
2. 解压整个 `UE-Game-Assist-Windows.zip`，保留 app 和 runtime 目录，运行 `UE-Game-Assist.exe`。如果已有 Java 21 或以上版本，也可用 `java -jar UE-Game-Assist.jar` 启动轻量版。
3. 点击“连接”，复制弹窗中的命令。在两分钟内粘贴到目标工程的 **输出日志 → Cmd** 输入框，按 Enter。命令的形式为 `py "临时文件路径.py"`。只运行你自己启动的可信客户端刚生成的命令，不要分享配对文件。
4. 在 UE 中选择“当前视口”或“新建编辑器窗口”运行 PIE。建议使用单进程。连接后会显示工程名和世界名，确认目标后再调试。关闭客户端或点击“断开”结束连接。

## 从 Rider 使用

启用 UnrealLink 及匹配的 RiderLink，在侧栏空白处右键勾选“游戏辅助（Beta）”，点击“连接”。此入口通过 Rider 2026.3 版 UnrealLink 的脚本接口启动相同的采集程序，不需要手工复制命令。游戏辅助与“UE 编辑器控制”共用同一个 UE 编辑器，但各自的功能不同。编辑器控制负责启动、暂停和停止游戏。游戏辅助的“冻结”只暂停数据刷新。

## 使用面板

- **对象树** 默认查看 Pawn，可切换至全部 Actor。每页最多 500 个对象，支持按当前页的名称或类型筛选。首次发现本地玩家时自动选中。收藏按工程名和对象路径保存，动态生成的对象改名后可能需要重新收藏。置顶仅在当前世界内生效。
- **属性表** 在 Actor 和组件间切换，查看变换、速度和 UE Python 可读取的属性。变化值短暂高亮。点击“监控”可按 UE Python 属性名补充字段，例如 `custom_time_dilation`。一次最多检查 256 个属性，容器只显示类型及数量。
- **刷新** 对象列表约每 5 秒更新，选中对象默认每秒更新。可调至 250 毫秒、500 毫秒、3 秒或手动刷新。实际速度受 UE 帧率与响应时间影响。切走页面后停止轮询。
- **修改和定位** 双击可编辑的值，或选中后点击“修改数值”。位置与缩放按 X、Y、Z 输入，旋转按 Roll、Pitch、Yaw 输入。支持布尔、整数、浮点和字符串，UE 仍可拒绝只读属性。写入后以回读结果为准。“定位”移动编辑器视口摄像机，不传送角色。
- **调试命令** 输入 PIE 控制台命令，按 Enter 执行。可保存命名命令并从下拉框载入，载入不会执行。命令输出请查看 UE 输出日志。操作会修改正在运行的游戏，可能影响存档。请使用测试数据，不要在常用命令中保存密钥。
- **数据范围** 仅访问当前编辑器进程的默认 PIE 世界。项目私有 C++ 数据、无 Actor 的 Mass 实体与专用业务调试接口需另行适配。

## 构建与扩展

```powershell
python tools/build_assist.py "C:\path\to\jdk"
python tools/build_assist.py "C:\path\to\jdk" --portable
```

使用 JDK 21 或更新版本。第二条命令需要 Windows 完整 JDK（含 jpackage），将 Java 运行时一起打包。产物位于 `build/distributions/`。若对外发布，请另核对所用 JDK 的再分发许可。

- `com.uecpp.toolkit.assist.AssistPanel` 为独立 Swing 界面，只依赖 JDK。宿主提供本地化、偏好和启动方式。Rider 适配器在 `GameAssistPage`，独立入口在 `tools/standalone/GameAssistDesktop.java`。
- `GameBackend` 是数据接口。新数据源可通过 `AssistPanel.attach` 接入。请求在后台串行执行，支持 list、inspect、set、focus、command。列表返回世界、对象和分页信息，详情返回组件及分组字段。读写必须校验会话、对象和组件身份。
- `LocalGameSession` 仅在用户发起连接时监听 127.0.0.1 的随机端口，使用一次性双向配对值，建立连接后立即关闭监听。每个请求是一行 UTF-8 JSON，响应由若干行对象和 end 记录组成。UE 不监听网络端口。协议不提供任意 Python 求值入口。
- `src/main/resources/assist/game_assist.py` 通过 UE 的 Slate 回调处理请求。项目扩展可将查询和操作实现在自有后端中，按字段类别生成详情，在游戏线程调用业务方法。避免将游戏私有代码或存档数据打包到通用客户端中。
