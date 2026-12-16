<!-- 作者：山海／dishanhai -->
# 文档索引

本目录收集 API 接入、架构、专题功能及验证记录。项目入口和构建说明见 [README](../README.md)，待完成的客户端验收见 [TODO](../TODO.md)。示例项目见 [kernel-extension](../examples/kernel-extension/README.md)。

构建、合并检查和发布记录模板见[开发与发版流程](DEVELOPMENT_WORKFLOW.md)。

## API 与接入

- [音乐工作台视觉刷新](music-visual-refresh.md)

- [原生导航组与关键帧动画](navigation-motion.md)

- [反重力粒子 API](antigravity-api.md)
- [SH-Better-UI API Reference](API_REFERENCE.en.md)
- [SH-Better-UI API 总览](API_REFERENCE.md)
- [按钮与界面切换反馈](attention-feedback.md)
- [动态主题](DYNAMIC_THEMES.md)
- [自适应停靠与折叠窗口](ADAPTIVE_DOCK.md)
- [可选玻璃效果](effects.md)
- [帧时间轴](FRAME_TIMELINE.md)
- [可打斷動畫](interruptible-animation.md)
- [KubeJS 扩展支持](KUBEJS.md)
- [本机音乐 API](local-music.md)
- [同步歌词 API](lyrics.md)
- [從現有 UI API 遷移](migration-guide.md)
- [第三方模組開發](module-development.md)
- [音乐律动](music-rhythm.md)
- [Forge 與 NeoForge 平台相容性](platform-compatibility.md)
- [Unified UI 公開 API](public-api.md)
- [对话框、气泡提示、动作面板、底部抽屉、下拉刷新与滑动确认](SCREEN_INTERACTIONS.md)
- [二维 UI 弹性挤压](UI_COLLISION.md)
- [SH-Better-UI 视觉对齐 API](VISUAL_ALIGNMENT.md)

## 内核与运行机制

- [能力系統](capability-system.md)
- [設定、狀態與命令](configuration.md)
- [Unified UI Kernel 架構](kernel-architecture.md)
- [生命週期與作用域](lifecycle.md)
- [Unified UI Kernel 效能基準](performance.md)
- [權限與資源所有權](permissions.md)
- [中央調度與失效](scheduler.md)

## 第三方声明式页面

- [第三方接入与架构审计](third-party-integration.md)
- [页面 Schema 与离线验证](page-schema.md)
- [页面协议](protocol.md) · [权限与安全](security.md)
- [KubeJS 声明式页面](kubejs-api.md) · [Paper／Spigot Bridge](paper-spigot-bridge.md)
- [物品与容器](container-integration.md) · [SDK 迁移](sdk-migration.md)
- [验证记录](third-party-verification.md)

## 材质目录

- [用目录生成 Liquid Glass 接入补丁](integration-guide.md)
- [Minecraft 原生材质预览](native-preview-guide.md)
- [WebGL 2 材质目录](web-rendering-guide.md)
- [UMIVP 验证与发布记录](validation-report.md)
- [UMIVP 性能基线](performance-report.md)

- [材质目录兼容性](compatibility-matrix.md)
- [扩展材质目录](extension-guide.md)
- [UUK 材质目录 API](material-api-reference.md)
- [UUK 材质目录架构与实施计划](material-catalog-architecture.md)
- [UMIVP 仓库与材质审计](material-catalog-audit.md)
- [UMIVP 材质覆盖报告](material-coverage-report.md)
- [材质预设交换格式](preset-format.md)

## 富文字与行内内容

- [文件、布局、渲染和交互 API](RICH_TEXT_API.md)
- [Minecraft 编辑器、Web 工作台和发布检查](RICH_TEXT_RELEASE.md)
- [第三方 SDK 与双端示例工程](RICH_TEXT_SDK.md)
- [架构和生命周期](RICH_TEXT_ARCHITECTURE.md)
- [排版、选择和命中](RICH_TEXT_LAYOUT.md)
- [媒体、缓存和资源权限](RICH_TEXT_MEDIA.md)
- [扩展 SPI 与 KubeJS](RICH_TEXT_EXTENSION.md)
- [服务端权威同步](RICH_TEXT_NETWORK.md)
- [阶段进度](RICH_TEXT_PROGRESS.md) · [验证记录和基准](RICH_TEXT_TESTING.md)

## 空间 UI

- [Spatial UI 客户端验证](SPATIAL_VERIFICATION.md)
- [空间属性动画](spatial/Animation.md)
- [Spatial UI 架构](spatial/Architecture.md)
- [视觉高度](spatial/Elevation.md)
- [虚拟光照](spatial/Lighting.md)
- [材质](spatial/Materials.md)
- [接入与迁移](spatial/Migration.md)
- [遮挡与命中](spatial/Occlusion.md)
- [性能和配置](spatial/Performance.md)
- [双平台兼容](spatial/PlatformCompatibility.md)
- [阴影](spatial/ShadowEngine.md)
- [SpatialUI 公共 API](spatial/SpatialAPI.md)
- [测试与复现](spatial/Testing.md)

## 实时表面

- [实时表面无头基准](live-surface-benchmark.md)
- [自适应实时表面实施计划](live-surface-plan.md)
- [实时表面验证记录](live-surface-verification.md)
- [Adaptive Live Surface Engine 接入指南](live-surfaces.md)

## Intelligence 与正确性

- [UI Intelligence & Correctness 架構審計](intelligence-audit.md)
- [Intelligence CPU 基準（1.0.6）](intelligence-performance.md)
- [UI Intelligence & Correctness 實施計畫](intelligence-plan.md)
- [Intelligence 驗證紀錄（1.0.6）](intelligence-verification.md)
- [UI Intelligence & Correctness 接入](intelligence.md)

## 审计、计划与验证

- [SH-Better-UI 代碼複核（2026-11-07）](CODE_REVIEW-20261107.md)
- [动态主题基准](DYNAMIC_THEME_PERFORMANCE.md)
- [动态主题实施计划](DYNAMIC_THEME_PLAN.md)
- [Unified UI Kernel 工程審計](kernel-audit.md)
- [Unified UI Kernel 分階段實施計畫](kernel-migration-plan.md)
- [Unified UI Kernel 与 Liquid Glass 架构审计](liquid-glass-kernel-audit.md)
- [Unified UI Kernel × Liquid Glass 实施计划](liquid-glass-kernel-plan.md)
- [NeoForge 1.21.1 驗證記錄](neoforge-verification.md)
- [中性玻璃顯示維護 · 2026-11-07](neutral-glass-maintenance.md)
