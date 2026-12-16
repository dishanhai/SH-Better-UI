# UUK 原生富文本互转

`RichTextComponents.resolve(prefix, component)` 接收原版逻辑文本。`RichTextComponents.resolve(prefix, sequence)` 接收 `FormattedCharSequence` 的回调结果，按视觉顺序保留 Unicode 码点和原版 `Style`。相邻且原版样式相等的码点合并到同一个 UUK `TextRun`。快照同时保留可信的悬停、点击及插入样式，事件分派由宿主负责。

```java
var snapshot = RichTextComponents.resolve(id, formattedSequence);
var text = NativeRichTextBlock.prepare(snapshot, font, availableWidth);
text.draw(graphics, left, top, color);
```

`RichTextView.prepare(snapshot, ...)` 同样接受视觉快照。NeoForge 26.1.2 的 `NativeRichDocumentView` 提供接受该快照的构造函数。视觉快照中保存的是已排好的字形回调顺序；转换与绘制保持这一顺序，导出的序列索引为视觉顺序下的 UTF-16 偏移。需要原始逻辑顺序、翻译键或者可逆编辑的消费者保留原始 `Component`。

`RichTextComponents.toFormattedCharSequence(document)` 使用当前语言生成视觉序列。传入此前捕获的视觉 `Snapshot` 可直接导出同顺序序列。原版组件和序列之间只保留原生可表达的样式，行内对象使用替代文本投影。需要原状渲染行内对象时使用对应的 UUK 视图。

共享 Forge／NeoForge 1.21.1 回归由 `RichTextInterchangeTest` 检查 RTL 顺序、重算索引、代理对、原生样式与 sink 提前中止。NeoForge 26.1.2 和 26.2 通过原生富文档视图测试。GTSH 的 Jade 标题使用其裁切后的 `FormattedCharSequence` 走同一测量和绘制路径。
