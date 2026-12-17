# UE Toolkit 发布清单

## 交付文件

- 当前版本的安装包为 `build/distributions/UEToolkit-3.5.1.zip`，内含 `UEToolkit/lib/UEToolkit.jar`。后续构建会使用 `plugin.xml` 中的版本号命名。
- 主 JAR 的 `META-INF/` 中应有 `plugin.xml`、`pluginIcon.svg` 和 `pluginIcon_dark.svg`。市场图标采用 40 × 40 的 SVG，见 [JetBrains 图标规范](https://plugins.jetbrains.com/docs/intellij/plugin-icon-file.html)。
- `build/sandbox/toolkit-plugins/` 内的自检副本包含测试代码，只供本机验证。测试日志、截图和旧版本归档均无需随 ZIP 上传。
- [简体中文截图](marketplace/screenshots/) 和 [英文截图](marketplace/screenshots/en/) 包含构建进度、运行日志、配置检索、问题详情和设置页，尺寸为 1280 × 800。自检重跑只更新沙箱截图，确认内容后再替换文档目录中的图片。

## 插件标识与语言

- 3.1.2 起使用 `com.arkermit.uetoolkit`。Gradle 和离线工具都从 `plugin.xml` 读取 ID。发布后应保持此 ID 稳定，参见 [JetBrains 插件标识规范](https://plugins.jetbrains.com/docs/intellij/plugin-configuration-file.html#id)。若旧 ID 已公开发布，新 ID 不能作为原条目的普通更新提交。
- 描述和更新说明均为英文在前、简体中文在后。描述开头的 40 个字符用于市场预览。发布时检查 Marketplace 后台是否使用 `plugin.xml` 中的描述，避免旧的手动文案覆盖双语内容。参见 [Marketplace 上架指南](https://plugins.jetbrains.com/docs/marketplace/best-practices-for-listing.html)。

## 构建与检查

1. 核对 `src/main/resources/META-INF/plugin.xml` 中的版本、说明和变更记录。保持插件 ID `com.arkermit.uetoolkit` 和供应商 `AR_Kermit`。当前支持 Windows 版 Rider 2024.3 至 2026.3 系列，构建号范围为 `243` 至 `263.*`。
2. 准备好 [Rider 兼容性测试环境](COMPATIBILITY.md)，运行 `python tools/test.py build/compat/RD-2024.3` 验证工程识别、配置检索、日志读取及构建回放，再运行 `python tools/build.py --rider build/compat/RD-2024.3`。检查 `VERIFY OK` 和 `PACKAGE OK`。离线构建会先验证暂存内容，再替换同版本 ZIP。若构建失败，目录中可能仍有上一次成功的包。
3. 运行 `python tools/eps.py` 检查本机 IDE 扩展点。分别运行 `python tools/smoke.py --selftest --locale=en` 和 `python tools/smoke.py --selftest --locale=zh-CN` 检查两种语言下的菜单、界面和计数。语言设置仅作用于沙箱，测试退出后恢复。此命令从 ZIP 读取正式 JAR，只在测试副本中加入自检类和监听器。检查 `SMOKE OK` 和 `build/sandbox/screenshots/` 中的新截图。
4. 自检使用独立配置和随机的临时工程目录。脚本只将该目录临时列入测试 Rider 的 [Trusted Locations](https://www.jetbrains.com/help/rider/Project_security.html)，退出时恢复沙箱原配置。自检会断言上级目录未获信任。使用 `python tools/smoke.py` 可单独检查未加入自检代码的安装包能否加载。离线脚本的静态检查和界面自检不能代替 JetBrains Plugin Verifier 或真实 UE 工程测试。
5. 对准备上传的同一份 ZIP 运行 `python tools/compat.py --ui`。核对每个版本的扩展点、官方验证器结论及中英文界面检查，并将结果中的 SHA-256 和待上传文件比对。重新打包后需重新检查。
6. 发布前用目标 Rider 在 UE 测试项目验证项目切换、运行日志、配置跳转、完整构建、无变更构建、失败、取消、多项目匹配和升级后的设置保留。检查准备公开的截图，避免包含私有源码、工程名和用户路径。若准备开源，请单独检查测试样本与 Git 历史。

## 提交市场

- 检查 JAR 内的 `META-INF/LICENSE` 与仓库根目录的 `LICENSE` 一致。核对 Marketplace 许可说明与 `GPL-3.0-only` 一致。
- 同步提供与安装包完全对应的源码（含构建脚本），在下载页明确链接到该版本的公开源码归档。使用未登录的浏览器确认可以免费下载，避免只链接到不断变化的默认分支。
- 发布源码前检查待发布的文件、提交历史及作者和提交者邮箱。勿直接打包整个工作目录。保留插件内的赞助资源，排除原始收款码、真实工程日志、演示视频和本地验证报告。

参考 [JetBrains 发布指南](https://plugins.jetbrains.com/docs/intellij/publishing-plugin.html) 和 [签名说明](https://plugins.jetbrains.com/docs/intellij/plugin-signing.html) 核对签名及提交资料。离线脚本不签名，也不上传。首次发布需要登录 [JetBrains Marketplace](https://plugins.jetbrains.com/) 手动添加插件，已有条目则从该条目上传新版本。
