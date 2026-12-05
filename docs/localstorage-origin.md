# localStorage 的 origin 分区：实测报告（历史证据）

> **状态：结论仍然成立，但它服务的迁移方案已作废。**
> 2026-12 起重构版**不读旧 localStorage**（用户重新登录、教务重新拉取，见 `MIGRATION.md` 第 1 节），因此本文第 5 节的采集器要求不再实施。
> 保留本文的原因有两条：一是它解释了为什么旧数据「换端口就读不到」，阶段 3 的认证清理与阶段 6 的数据清除方案都以此为前提；二是若将来重新考虑导入旧数据，第 4 节的三条硬结论（端口参与 origin、路径不影响、8799 无服务）仍然必须先满足。

## 1. 为什么专门验这一项

旧版页面由 `web.loadUrl("http://127.0.0.1:" + port + "/index.html")` 加载（`MainActivity.java:179`），`port` 来自 `LocalServer.start()`：在 **8791、8792、8793、8794、8795** 里抢第一个空闲端口。浏览器按 origin（scheme + host + port）隔离 localStorage，因此：

> 换端口 = 换存储空间。`file://` 读不到，8791 也读不到 8792 的数据。

如果直接删掉 WebView 再「想办法读文件」，老用户的课表会全部消失。这一项必须先证实，再决定迁移实现。

## 2. 实测方法

脚本：`tools/baseline/origin-probe.js`（Playwright + 5 个本地静态服务，复现同一套端口行为）。
运行：`node tools/baseline/origin-probe.js`。

## 3. 实测结果（2026-12-05，Chromium，`127.0.0.1:8791–8795`）

| 场景 | 操作 | 结果 |
| --- | --- | --- |
| 同 origin 读回 | 8791 写入 → 8791 读 | ✅ 读到 `{"owner":"8791"}`，origin `http://127.0.0.1:8791` |
| 换端口读 | 8791 写入 → 8792 读 | ✅ 读到 `null`，origin `http://127.0.0.1:8792` |
| 同 origin 不同路径 | 8791 的 `/probe.html` 写入 → 8791 的 `/other.html` 读 | ✅ 读到同一份（路径不影响） |
| 两端口各自独立 | 8792 再写 `{"owner":"8792"}` | ✅ 8791 仍是 `8791`，8792 是 `8792` |
| 回落端口 8799 | 访问 `http://127.0.0.1:8799/probe.html` | ❌ `ERR_CONNECTION_REFUSED` |

原始输出：

```json
{
  "sameOriginRead":     { "v": "{\"owner\":\"8791\"}", "origin": "http://127.0.0.1:8791" },
  "otherPortRead":      { "v": null, "origin": "http://127.0.0.1:8792" },
  "sameOriginOtherPath":{ "v": "{\"owner\":\"8791\"}", "origin": "http://127.0.0.1:8791" },
  "isolatedA":          { "v": "{\"owner\":\"8791\"}", "origin": "http://127.0.0.1:8791" },
  "isolatedB":          { "v": "{\"owner\":\"8792\"}", "origin": "http://127.0.0.1:8792" },
  "fallback8799":       "ERR_CONNECTION_REFUSED"
}
```

## 4. 结论

1. **端口确实参与 origin**，五个候选端口最多存在五份互不可见的 localStorage。迁移必须**逐个端口尝试**，不能假定 8791。
2. **路径不影响**，所以迁移用的临时读取页可以放在 `/legacy/reader.html`，只要端口一致就能读到旧数据。
3. **8799 回落是空服务**：候选端口全被占用时 `LocalServer` 只赋值不监听，页面加载必定失败。这是既有缺陷，记录在 `docs/BASELINE.md` 第 5 节，阶段 0 不修（改 Java 不在本阶段范围内）。

## 5. 对（已取消的）迁移实现的硬要求

以下四条是当时的要求，**现已不实施**，仅作为「若重启迁移方案必须满足什么」的记录：

- 迁移版保留最小 WebView + 只暴露一个 `deliver(json)` 的 `LegacyBridge`，按 8791→8795 **全部读一遍**并逐份登记（不「命中即停」：同一用户可能在两个端口各有一份数据）。
- 每个命中的 origin 都落 DataStore（`legacyOrigins` 列表 + 主数据来源 `legacyOrigin`），出问题可追溯。
- 迁移过程**只读不写** localStorage，确保用户回退旧版后数据原样还在。
- 该通道在阶段 6 与 H5 一起删除。

现行策略下的对应约束只有两条：**不读**旧 localStorage；**不删**旧 localStorage（用户回退旧版仍可读）。
