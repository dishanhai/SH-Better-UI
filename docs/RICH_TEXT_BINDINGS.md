<!-- 作者：山海／dishanhai -->
# 富文本数据绑定与语义样式

`RichDocument` 保留原文、节点 ID、数据引用和语义样式。宿主将采集好的数据和当前主题交给 `RichTextContext`。同一节点随新快照改变显示值，文档及序列化数据继续保留原引用。

## Java API

```java
var reserve = UiId.parse("example:stellar.reserve");
var active = UiId.parse("cosmos:state.active");
var document = RichText.document(UiId.parse("example:telemetry"))
        .text("Stellar reserve: ")
        .binding(reserve, "integer", "—", RichStyle.EMPTY.withToken(active))
        .build();
var style = new RichStyle(0x96dcff, true, false, false, false, false, null);
var context = new RichTextContext(locale, Map.of(reserve, Long.MAX_VALUE), Map.of(active, style));
view.prepare(document, context, font, width);
```

原生组件可使用 `RichTextComponents.toComponent(context.resolve(document))`。已有裁剪和输入的宿主可使用 `NativeRichTextBlock.prepare`，通过 `layout()` 获取绘制和命中共用的几何。未提供上下文的排版、预览及组件投影使用绑定的回退文本。

`RichTextView` 复用未变更的文档与数据快照。按业务更新发布不可变快照。常规视图以文档为单位重新排版，分段宿主可按任务、段落或表格单元缓存测量结果。

## Minecraft 视觉序列

```java
var snapshot = RichTextComponents.resolve(UiId.parse("example:native_line"), visualSequence);
view.prepare(snapshot, font, width);
var restored = RichTextComponents.toFormattedCharSequence(snapshot);
var clipped = UiRichText.fit(font, restored, width);
```

已经排序的 `FormattedCharSequence` 按原生视觉顺序采集，保留每段 `Style`，包括点击、悬停和行内物品标记。原生绘制使用同一顺序，输出快照的序列索引按视觉 UTF-16 顺序生成。已有序列通过 `UiRichText.fit` 单独截断时，保留下来的字形仍携带原索引。需要按逻辑顺序换行及复制的双向段落应传入 `Component`。视图的点击与悬停仍由宿主处理。

## 语法和格式

- `[token=cosmos:state.active]…[/token]` 引用主题中的样式。冒号形式 `[token:cosmos:state.active]` 等价。字体和颜色可以在内层标签覆盖，嵌套退出时恢复外层样式。
- `[value=example:stellar.reserve;integer;—]` 依次指定来源、格式和回退文本。也可写 `[value:example:stellar.reserve,format=integer]`。来源和语义样式都是命名空间 ID。
- `RichMarkdownContent.builder(prefix).markdown(markdown).markup(markup).build()` 依次将两个来源放入同一文档。Markdown 的代码内容按原文处理。
- JSON v1 中绑定节点的 `type` 为 `binding`，字段为 `id`、`source`、`format`、`fallback` 和可选 `style`。语义样式使用 `style.token`。旧文档仍可读取。读取新增字段需要包含本 API 的 UUK 版本。

| 格式 | 输入与输出 |
| --- | --- |
| `plain` | 原字符串或无分组的精确十进制 |
| `integer` | 本地化分组整数 |
| `number` | 本地化分组十进制，保留输入小数精度 |
| `percent`、`percent_1` | 比例值的本地化百分比，后者固定一位小数 |
| `scientific`、`engineering` | 精确尾数与十进制指数，后者的指数为三的倍数 |
| `compact` | 紧凑显示，原值可通过 `plain` 读取 |
| `duration` | 毫秒换算为秒，显示一位小数 |

宿主可通过 `RichTextContext.Formatter` 注册单位或特定业务格式。绑定读取当前宿主提供的键。缺值、未知格式、格式化异常和超出 4 KiB 的输出使用回退文本。JSON 继续执行既有大小、节点数与嵌套限制。可信渲染扩展及外部链接由各自宿主控制。 [扩展接入](RICH_TEXT_EXTENSION.md)
