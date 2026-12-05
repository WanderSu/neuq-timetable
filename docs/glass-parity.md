# 液态玻璃：参数取证与对照标准

`minSdk` 为 31，模糊能力在全部支持机型上可用；本文只定参数与验收口径，不再做版本分档。

## 1. 现状取证（`index.html` 里的真实参数）

| 参数 | 取值 | 出现次数 |
| --- | --- | --- |
| `--v5-blur` | `blur(17px) saturate(165%)` | 卡片主模糊 |
| 其他模糊 | `blur(18px)` 4 次、`blur(12px)` 3 次、`blur(8px)` 2 次、`blur(2px)` 2 次、`blur(14px)` 2 次 | 局部（底栏、浮层等） |
| `--v5-stroke`（浅） | `rgba(255,255,255,.60)` | 卡片描边 |
| `--v5-stroke`（深） | `rgba(255,255,255,.14)` | 卡片描边 |
| `--v5-card`（浅） | `rgba(255,255,255,.72)` | 卡片底 |
| `--v5-card`（深） | `rgba(25,32,45,.72)` | 卡片底 |
| 阴影 | `0 0 0 1px var(--v5-stroke), 0 10px 22px rgba(…,.13/.34)` | 1px 描边 + 22px 投影 |
| `backdrop-filter:none` | 22 处（关掉特效的场景） | 已有降级写法 |

关键点：现在的「玻璃」是**背景先被 blur(17px) + 饱和 165%，再叠 72% 半透明卡底与 1px 高亮描边**。三层叠加，少一层观感就不同。

## 2. Compose 侧对应能力

| CSS | Compose | 备注 |
| --- | --- | --- |
| `backdrop-filter: blur(17px)` | `Modifier.blur(17.dp)` / `RenderEffect` | 需把背景单独成层，不能直接对内容容器套 |
| `saturate(165%)` | `ColorFilter` / 手绘 shader | 与模糊分开实现 |
| 半透明卡底 + 1px 描边 + 投影 | `background` + `border` + `shadow` | 一一对应 |
| `backdrop-filter:none` | 不加 `blur` | 场景级开关 |

## 3. 实现路径

```kotlin
Box {
    Box(Modifier.fillMaxSize().blur(17.dp)) { BackgroundLayer(tokens) }   // 背景独立层
    Box(Modifier.fillMaxSize().background(tokens.cardAlpha))               // 72% 卡底
    Box(Modifier.fillMaxSize().border(1.dp, tokens.stroke))                // 1px 描边
    Column(Modifier.padding(16.dp)) { /* 内容 */ }
}
```

注意：

- 模糊层与内容层必须分开，否则文字一起被糊。
- 对大尺寸背景整层 `blur` 在低端机上代价高，优先只模糊可视区域或用降采样背景图。
- 卡片透明度、描边、阴影全部走 `AppTokens`，与 37 项外观设置共用同一套值。

## 4. 对照方法

1. 同一台 31+ 设备，旧版与新版分别截「我的」页、课表页、外观设置二级页，同尺寸叠图比较卡片边缘与背后内容的可辨识度。
2. 判定标准：
   - 卡片背后文字的对比度：新版不低于旧版的 85%；
   - 描边可见性：白色 1px 描边在浅色背景上仍可辨（目视即可）；
   - 不出现「卡片与背景糊成一片」或「卡片像实心块」两种极端。
3. 记录机型、系统版本与截图，差异写进当阶段的验收记录。

## 5. 结论

参数已量化、实现路径已定、对照标准已写死；真正的视觉一致性在 Compose 页面落地后按 §4 验证，未验证前不宣称「玻璃效果无差异」。
