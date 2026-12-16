<!-- 作者：山海／dishanhai -->
# 开发与发版流程

## 从新克隆构建

Linux 或 WSL 需要 Bash、curl、unzip、SHA 校验工具以及可通过 rustup 安装目标的 Rust 1.88+。安装 JDK 17、21、25，将 `JAVA_HOME` 指向 JDK 21。Gradle 会探测已安装的工具链。若工具链位于自定义路径，分别设置 `JAVA_HOME_17_X64`、`JAVA_HOME_21_X64`、`JAVA_HOME_25_X64`。

```bash
bash scripts/ci-build.sh all
```

脚本按 [四平台清单](../scripts/build-platforms.csv) 下载并校验 Gradle、准备游戏依赖、运行 `test`、`kernelTest`、`build` 和 `verifyLibraryJar`。Forge 还会执行 Rust 单元测试。Gradle 工具链按平台选择 Java 版本。若 `libs/` 已有同名且内容不同的 Forge 依赖，先核实来源和版本，再决定使用哪个文件。

Windows 日常打包用 `簡易構建.bat --no-pause`，覆盖 Forge 1.20.1 和 NeoForge 1.21.1。JDK、Forge 本地 Gradle 8.8、`libs/` 和依赖缓存准备完成后，运行 `.\gradlew.bat --no-pause` 执行四平台完整构建。显式传入 Gradle 参数时，根脚本仍将任务交给 Forge。单独验证 NeoForge 可用 `neoforge-1.21.1/gradlew.bat -p <平台目录> test kernelTest verifyLibraryJar`。26.x 需额外安装 JDK 25。

Windows 构建脚本用绿色显示成功、红色显示失败、青色标记测试阶段，普通提示沿用终端颜色。重定向日志保留文字状态。

## 开发和合并

1. 从用户实际入口定位改动。通用契约和逻辑测试放入 UUK。平台相关测试放入对应平台的测试目录。26.x 自动纳入平台测试目录，兼容的旧版共享测试继续由 [26.x 构建脚本](../gradle/neoforge-26-port.gradle) 逐项纳入。
2. 提交 UI、资源或原生适配改动时，记录对应 Minecraft 版本、加载器和入口。图标变更同时提交 SVG 和两种尺寸的纹理，可用 `python scripts/render-visual-icons.py --icon <id> --check` 验证指定图标。
3. PR 中查看四平台的 `SHBUI platform build required`。该任务在平台清单和每个矩阵任务均成功时通过。Web、Bridge、字体工具和测试配置的相关变更还应查看 Regression 工作流。
4. 工作流首次上线后，在同仓库 PR 确认聚合检查实际出现。然后在 GitHub 的 `main` 规则里启用 PR 和必过检查 `SHBUI platform build required`，并确认失败的 PR 无法合并。

播放器续播由各运行实例保存在 `config/muonium/playback_resume.json`。旧检出升级前，可备份各实例的这份文件。更新后可将它放回原处，Git 会忽略该运行状态。

## 发布记录模板

每次发布从同一个已验证提交取得四个 JAR，在发布说明中沿用以下记录。填写实际游戏端验证结果，未执行的场景记为待验收并附上跟踪项。

- 发布标签、完整提交 SHA 和四平台构建链接
- 每个 JAR 的文件名、Minecraft／加载器版本和 SHA-256 校验值
- 通过的自动化检查，包含相关的 Web、Bridge 或 Rust 检查
- 每个平台的客户端验收入口、图形后端和关键操作。26.2 涉及视觉变化时记录 OpenGL 与 Vulkan 的结果
- 本次改动需要覆盖的第三方消费模组、专服或整合包验证，以及剩余待验收项

| 目标 | JAR 文件名、SHA-256 | CI／游戏验证链接与结论 |
| --- | --- | --- |
| Forge 1.20.1 | | |
| NeoForge 1.21.1 | | |
| NeoForge 26.1.2 | | |
| NeoForge 26.2 | | |

客户端烟测命令见 [README](../README.md#vulkan-与-glfw-65540)。将发布页和 JAR 再读回核对，确认四个文件均对应发布记录。

## 2026-12-03 流程修订

- 将四平台清单用于 Windows 完整构建及 Linux／WSL 和 GitHub 转交的构建。PR 聚合检查把所有平台的结果汇为一个必过状态。Regression 在 Web 实现、测试及相关工具变更时运行。
- 26.x 平台测试目录自动发现新测试。共享旧版测试保留兼容筛选。
- 双击图标的上方短划移入透明边界以内，分别重新导出 16 px 和 64 px 纹理。播放器续播配置保留在本地实例，移出 Git 跟踪。
- Windows 仅在无法创建符号链接夹具时跳过对应字体工具测试，能创建夹具的环境仍执行拒绝符号链接的断言。

本地验证覆盖两种入口的四平台调度及失败退出码、Actions 矩阵和必过检查条件，以及 NeoForge 26.1.2／26.2 的测试源集发现。相关工作流通过 `actionlint`，Bash 入口通过语法检查。Inkscape 1.4.2 重导并复核了两个双击纹理，全库 1,078 张 SVG 派生纹理通过透明边检查。

Forge 1.20.1 和 NeoForge 1.21.1 各通过 36 项 `NetworkIconTest`。NeoForge 1.21.1 的正常测试编译仍被工作区原有的 `LocalPingFangResourcesTest` 阻塞，图标回归通过临时 Gradle 初始化脚本单独编译并运行。Web 通过 53 项测试及 fixture 检查。字体工具通过 5 项，符号链接夹具因当前 Windows 权限跳过。

GitHub PR 检查、远程分支规则和 Minecraft 客户端验收未执行。GitHub 上线验收见 [TODO](../TODO.md)。
