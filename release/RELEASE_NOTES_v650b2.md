# 东秦课表 6.5.0-beta2

> 基线：`6.5.0-beta1`（`versionCode 60502 / versionName 6.5.0-beta2`，签名证书 SHA-256 `1a3328e4…ccdd358`）

## 解析与测试

- 把教务页面里的 8 个纯字符串解析函数抽成独立模块 `assets/js/parse.js`：`parseGrid`、`parseWeeks`、`decodeEnt`、`stripHtml`、`parseTitleDetails`、`parseExamBatches`、`parseExamTable`、`parseRoomRows`，页面只负责渲染——抽完后 `index.html` 少 164 行（5,199 → 5,035），加目标绩点反推后为 5,100 行。
- 新增 10 条解析单测：课程名/代码/教室/校区、`index = n*unitCount+m` 合成节次跨度、无 index 不产出、周次区间与单双周、全角冒号时段、未安排地点、线上平台与户外场地过滤。`node --test` 共 **46 条**全通过。

## 成绩

- 成绩页新增「目标绩点反推」：输入目标总平均与「还要修多少学分」，算出剩余学分所需平均绩点；目标达不到时给出「即使全拿满分，最高只能到多少」。
- 计算抽成纯函数 `targetGpa`（`core.js`），配 3 条单测。

## 外观

- 深色模式收尾：绩点趋势折线（线、点、数值与刻度）改用深色配色；目标绩点结果卡、输入框同步深色；原生小组件预览页底色从硬编码 `#F1F4F9` 改为 `@color/pv_bg`，`values-night` 下为 `#0B1018`。
- 重做应用图标：深蓝渐变底 + 白色课表卡与三条课程块（蓝 / 浅灰 / 橙）。新增自适应图标 `mipmap-anydpi-v26/ic_launcher.xml`（`ic_launcher_background` 渐变 + `drawable-*dpi/ic_launcher_foreground`），圆形、方圆形启动器上都不掉角；五档密度 legacy PNG 同步替换。
