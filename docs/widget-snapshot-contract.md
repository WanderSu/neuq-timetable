# 桌面组件快照契约（迁移期冻结）

四个桌面组件（今日 / 今明两天 / 周课表 / 考试倒计时）不读业务库，只读一份快照。重构期间**这份格式冻结**，直到组件自身完成迁移。

## 1. 存储位置

| 项 | 值 |
| --- | --- |
| SharedPreferences 文件 | `neuq_widget`（`WidgetData.P`） |
| 唯一键 | `data`（字符串，内容为 JSON） |
| 写入方 | 现在由 H5 通过桥写入（`updateWidget`）；重构后由 `WidgetSnapshotWriter` 写同一份 |
| 读取方 | `WidgetData.load()`（`WidgetData.java:27`） |

## 2. JSON 结构（按读取代码反推）

```json
{
  "sem": "2025-2026-1",
  "days": [
    {
      "date": "2025-12-01",
      "items": [
        { "s": "08:00", "e": "08:45", "name": "高等数学(上)", "room": "A301", "teacher": "王立新" }
      ]
    }
  ]
}
```

| 字段 | 类型 | 用途 |
| --- | --- | --- |
| `sem` | String | 组件标题右侧的学期标签（`sem()`，可为空） |
| `days[].date` | `yyyy-MM-dd` | 与「今天」比较定位当日条目（`todayIndex()`） |
| `items[].s` / `.e` | `HH:mm` | 起止时间；`e > now` 才算「未上完」（`pending()`） |
| `items[].name` / `.room` / `.teacher` | String | 列表主标题、副标题 |

## 3. 兼容规则

1. 字段名、时间格式、日期格式**一个都不能改**——`WidgetData` 用 `SimpleDateFormat("HH:mm")` 与 `ymd()` 严格解析，格式变了组件会静默显示空列表。
2. 新增字段可以（`optXxx` 会忽略未知键），删除或重命名不行。
3. `days` 为空数组或 `data` 为空字符串时，组件走占位态——迁移后必须保证「有数据就非空」，否则会表现为组件空白。
4. 快照只保留**当天与次日**所需条目即可满足四种组件；不要为了「顺便缓存整学期」把 JSON 撑大（组件有 binder 大小限制）。

## 4. 自动检查

`tools/arch-check.sh` 会在存在 `WidgetSnapshotWriter.kt` 时校验：
包含 `sem` / `days` / `date` / `items` / `name` / `room` / `teacher` / `s` / `e` 九个字段名，且 prefs 文件名为 `neuq_widget`、键为 `data`。缺一即失败。
