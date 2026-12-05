# 初始化与数据策略（旧数据不迁移）

> 决策（2026-12）：重构版**不读取 6.5.x 的本地数据**。覆盖安装后允许课表、成绩、考试缓存、手动补课、隐藏格与 37 项外观设置全部丢失，用户在新版重新登录、由教务系统重新拉取，个性化项在新版里重新设置。
> 因此原方案的「localStorage 五端口采集 / 备份 / SHA256 / 冲突合并 / 迁移重试」整体取消；**Room 的 v1→v2 正常迁移能力保留**，那是新库自己的版本管理，与旧数据迁移无关。
> 本文描述首启初始化的状态机、失败处理、认证清理与数据契约；结构见 `ARCHITECTURE.md`，阶段安排见 `REFACTOR_PLAN.md`。代码片段为**伪代码**，用于说明时序与判定，不可直接编译。

## 1. 决策与影响面

### 1.1 取消的能力

| 原方案 | 现状 | 说明 |
| --- | --- | --- |
| 8791–8795 五端口 localStorage 采集 | 取消 | 不再创建 WebView、不再读 localStorage |
| 每端口 `OriginDump` 落盘 + `filesDir/legacy/*.json` 备份 | 取消 | 不写任何迁移备份 |
| SHA256 清单、去重键、`migration_sources` / `migration_conflicts` 表 | 取消 | 表也不建 |
| 多 origin 合并、冲突默认「取较新者」 | 取消 | 无合并逻辑 |
| 迁移校验（逐学期成绩对账、`byTerm` 归属） | 取消 | 旧 `byTerm` 双写结构不再解析 |
| 失败重试与「迁移未完成」闸门 | 取消 | 改为初始化重试（见第 5 节） |
| 阶段 2 要求导出 `db2.json` 做对拍 | 取消 | 对拍改用「真实教务页面样本 + 手工构造数据」 |
| `account_backups` / `account_profiles` 迁移表 | 取消 | 换账号时不再迁移旧备份键 |

### 1.2 保留的能力

| 能力 | 状态 |
| --- | --- |
| `AppDatabase` v1 → v2 增量迁移（`MIGRATION_1_2`，只 `CREATE TABLE/INDEX IF NOT EXISTS`） | **保留**，且不得改成 destructive migration |
| 业务表结构（`terms` / `courses` / `grades` / `exams` / `manual_changes` / `hidden_cells` / `app_meta`） | 保留，按第 7 节 |
| 桌面组件快照契约（`neuq_widget` / 键 `data` / 字段与格式） | **保留**，见 `docs/widget-snapshot-contract.md` |
| 包名 `com.neuq.tt`、签名证书 SHA-256 `1a3328e4…dd358` | 保留（否则无法覆盖安装） |
| `SecureStore`（Keystore + AES-GCM）、`CookieJar`（属性解析/持久化）、`Bridge.doRequest` 的重定向状态机 | 保留，改写为 Kotlin（见第 6 节与 `ARCHITECTURE.md` 第 11 节） |
| 手动补课 / 调课 / 停课、隐藏格、37 项外观设置 | 功能保留，**数据由用户在新版重建**（第 9 节） |
| 旧版本地数据本身 | 保留在设备上，**不读、不删、不覆盖**（第 2 节） |

### 1.3 对用户的影响（必须在更新说明与首启页写清）

1. 覆盖安装后**需要重新登录一次**，账号密码不保证可用（旧 `SecureStore` 的 `pwd` 只在用户同意「记住密码」时复用）。
2. 课表、成绩、考试来自教务系统，重新同步即可恢复；**教务未保留的内容会真的消失**（例如教务已下架的旧学期成绩、用户手动加的期中考试）。
3. 手动补课、调课、停课、隐藏格、背景图与全部外观设置需要重设。
4. 新版不会展示旧版备份（`neuq_app_bak_*`）；那些键仍在设备里，但已无入口。
5. 回退旧版：旧数据仍在旧版可读（新版本从未改写它们），但**旧版看不到新版数据**——这是单向的。

## 2. 覆盖安装后设备上实际还剩什么（按代码核对）

| 位置 | 内容 | 覆盖安装后 | 新版是否使用 |
| --- | --- | --- | --- |
| APK 内 `assets/` | H5 页面与 JS | 被替换 | 阶段 3–5 期间旧页面仍随包发布，阶段 6 删除 |
| `app_webview/`（WebView 数据目录） | 8791–8795 五个 origin 的 localStorage、WebView cookie | **保留** | 不使用（仍存在） |
| `shared_prefs/neuq_cookies.xml` | `theme_mode`（`MainActivity.java:38`） | 保留 | 不使用，主题改由 DataStore 管 |
| `shared_prefs/neuq_secure.xml` | `jar`（加密 cookie 串）、`pwd`（加密密码） | 保留 | `jar` 首启清理；`pwd` 仅在「记住密码」流程里复用 |
| `shared_prefs/neuq_widget.xml` | `data`（组件快照） | 保留 | 首启成功前**继续被四组件读取**，新版只在数据完整时覆写 |
| `shared_prefs/neuq_widget_log.xml` | 组件排障日志 | 保留 | 不使用 |
| `shared_prefs/neuq_reminders.xml`、`neuq_exam_reminders.xml` | 已排的闹钟记录 | 保留 | 首启成功后由新版重排并覆盖 |
| `databases/neuq.db` | Room 业务库（v2） | 阶段 2 起才存在 | 使用 |
| Android Keystore 条目 `neuq_secure_v1` | RSA 密钥 | 覆盖安装保留，**卸载即删** | 使用（`SecureStore` 不变） |

结论：**旧数据物理上还在**，只是新版没有读取路径。这正是「允许丢失」的实现方式——不迁移、不清理、不解释旧库，避免多写一套解析与合并逻辑，也保住「回退旧版仍可用」。

## 3. 初始化状态机

持久化只存四个值，全部在 DataStore（不进 Room，避免与业务表耦合）：

| 键 | 类型 | 含义 |
| --- | --- | --- |
| `init.state` | String | `NOT_INITIALIZED` / `INCOMPLETE` / `INITIALIZED` |
| `init.startedAt` | Long | 最近一次尝试开始时间（毫秒） |
| `init.completedAt` | Long | 首次成功完成时间；仅在 `INITIALIZED` 时非空 |
| `init.failedSteps` | String | 上次失败的步骤集合，逗号分隔，如 `grades,exams` |

内存态（不持久化）：`IDLE`、`LOGGING_IN`、`SYNCING`、`SUCCEEDED`、`FAILED`。

```
                ┌──────────────────────────── 用户重试 ───────────────────────────┐
                ▼                                                               │
  冷启动 → 读 init.state                                                          │
    ├─ INITIALIZED    → 校验库内 active 学期存在且课程 > 0？                         │
    │                     ├─ 是 → 直接进主界面（后台静默校验会话，失败不打断）         │
    │                     └─ 否 → 降级为 INCOMPLETE（库被清空/写库中断），显示重试页   │
    ├─ INCOMPLETE     → 初始化页：列出 init.failedSteps，预填上次学号（不预填密码）    │
    └─ NOT_INITIALIZED→ 初始化页：全新登录                                         │
                                                                                │
  初始化页点「登录并同步」→ 清旧认证 → CAS 登录 → 拉取 → 写库 → 写快照 → INITIALIZED ─┘
                                   │
                                   └─ 任一步失败 → INCOMPLETE（已完成的部分保留）
```

判定规则必须可复算，不允许只看一个标记：

```
INITIALIZED    ⇔ init.completedAt != null ∧ terms 表存在 active 学期 ∧ courses 非空
INCOMPLETE     ⇔ 非 INITIALIZED ∧ (init.startedAt != null ∨ 库内存在部分数据)
NOT_INITIALIZED⇔ 非 INITIALIZED ∧ init.startedAt == null ∧ 库内无业务数据
```

这条规则解决三个真实场景：用户手动清除应用数据（Room 没了但 DataStore 还在）、写库中途被杀（DataStore 已标记完成但表为空）、以及覆盖安装（旧 localStorage 有数据但新库为空 → 必须是 `NOT_INITIALIZED`，不能因为「设备上有旧数据」就当成已初始化）。

## 4. 首次启动流程（时序）

```
0. Application 启动 → AppGraph 初始化 DB / DataStore / 三个仓储
1. InitCoordinator 计算状态：见第 3 节
2. 需要初始化时，先清旧认证（只清认证，不动业务数据）
   a. SecureStore.remove("jar")            // 旧 cookie 串，域名与格式都可能失效
   b. CookieManager 定向删除 ids.neuq.edu.cn / jwxt.neuq.edu.cn 的 cookie
   c. 不调用 CookieManager.removeAllCookies()：会顺带清掉 WebView 里其它站点的 cookie，
      且对旧 localStorage 无意义（后者本就不读）
   d. 写 init.startedAt，state = INCOMPLETE
3. 登录页：学号 + 密码；勾选「记住密码」时才 SecureStore.put("pwd", …)
4. CAS 登录（复用旧流程的语义，见第 6 节）
5. 逐项拉取，每项独立结果：
   home（当前学期 / 教学周 / 姓名 / 学号）
     → 学期列表
     → 课表（先取 ids，再拉 courseTable）
     → 成绩
     → 考试
6. 写库（单事务）：terms(active) / courses / grades / exams
7. 写 DataStore：settings 默认值（仅首次）、init.completedAt、init.state = INITIALIZED
8. 生成 Widget 快照（仅当 term 有效且课程非空）→ 触发四组件刷新 → 重排提醒
9. 进主界面
```

约束：

- 第 5 步的每一步都要落「成功/失败」事实，失败不抛穿整个流程（课表成功而成绩失败时，课表必须可用）。
- 第 6 步必须是事务：不允许出现「学期写进去了、课程写了一半」。
- 第 7 步与第 6 步的先后关系：**先库后标记**。库提交成功但标记未写 → 下次启动判为 `INCOMPLETE`，重跑按 `termId` 覆盖写，不会产生两套学期。
- 第 8 步失败（快照写不进）不回滚库，只记日志并把 `init.failedSteps` 加上 `widget`；组件继续显示旧快照。

## 5. 失败与部分失败

| 场景 | 判定 | 用户可见 | 数据 | state | 重试 |
| --- | --- | --- | --- | --- | --- |
| 学号/密码错 | 响应仍是登录页或含 `pwdDefaultEncryptSalt` | 「账号或密码不正确」 | 不写库 | INCOMPLETE | 改密码重试 |
| 认证页结构变化（找不到 `salt` / `execution`） | 解析失败 | 「认证页结构异常，稍后重试」 | 不写库 | INCOMPLETE | 全流程重试 |
| 网络不可达 / 超时（连接 20s、读 45s） | 异常 | 「网络不可用，请检查网络后重试」 | 不写库 | INCOMPLETE | 重试 |
| EAMS 会话失效（同步中） | 响应落到登录页 | 静默重登一次；仍失败提示「登录状态已失效」 | 已成功的项保留 | INCOMPLETE | 提示重新登录 |
| 学期列表失败 | 空列表 | 不阻断：按 home 的学期名兜底 | 继续 | 继续 | 下次同步隐式重试 |
| 课表为空（0 门课） | 解析成功但 0 条 | 「本学期课表为空」 | **不写空课表**，不写快照 | INCOMPLETE | 允许重试 |
| 课表拉取失败 | 非 200 或页面无 `TaskActivity` | 「读取课表失败（状态码）」 | 不写库 | INCOMPLETE | 重试 |
| 成绩接口失败 | 异常 / 非 200 | 主界面提示「成绩未同步」 | 课表照常，`grades` 不动 | INCOMPLETE | 主界面单独重试 |
| 考试接口失败 | 异常 / 批次解析空 | 同上 | `exams` 不动 | INCOMPLETE | 主界面单独重试 |
| 写库失败（磁盘满 / 约束冲突） | 事务回滚 | 「数据保存失败，请重试」 | 回滚，保持上一次状态 | INCOMPLETE | 重试 |
| 快照写入失败 | 异常 | 无（组件用旧快照） | 库已提交 | INCOMPLETE（`failedSteps=widget`） | 下次同步自动补写 |
| 中途杀进程 | — | — | 按事务边界：要么整批、要么没有 | INCOMPLETE | 下次启动提示继续 |

铁律：

1. **不生成虚假空数据**：任何失败都不允许写「本学期 0 门课」的学期记录或快照。
2. **不清除已成功的数据**：成绩失败不得清掉上次成功同步的成绩。
3. **不写 `INITIALIZED`**：只要有一个必需步骤（home / 课表）失败，状态就不是完成态。
4. 失败提示只描述事实与下一步动作，不出现堆栈或接口地址。

## 6. CAS 与网络：可复用资产

旧实现没有独立网络类，全部在 `Bridge.java`（1,000 行）与 `assets/index.html` 的同步函数里。可复用的是**协议语义**，不是代码形态。

| 能力 | 旧位置 | 语义要点 | 新位置 |
| --- | --- | --- | --- |
| 手动重定向 | `Bridge.doRequest` | 关闭自动跟随，最多 9 跳；301/302/303 转 GET，**307/308 保留方法与请求体** | `core/network/AcademicClient` |
| 请求头 | 同上 | 固定移动端 UA、`Accept-Encoding: identity`、`zh-CN` | 同上 |
| Cookie | `CookieJar` + `SecureStore("jar")` | 保留 Domain / Path / Expires / Secure / HttpOnly，按 host + path 匹配发送，Secure 只走 HTTPS | `core/network/PersistentCookieJar` |
| 登录页解析 | `index.html` `login()` | 取 `pwdDefaultEncryptSalt`、`execution`、`lt` | `data/remote/CasLogin` |
| 密码加密 | `index.html` `aesEncrypt` | AES-128-CBC，key = iv = `salt` 前 16 字节；明文 = 64 位随机前缀 + 密码；PKCS#7；Base64 | `core/network/CasCrypto` |
| 登录提交 | `login()` | POST `username` / `password` / `lt` / `dllt=userNamePasswordLogin` / `execution` / `_eventId=submit` / `rmShown=1` / `captchaResponse=` | 同上 |
| 失败识别 | `isAuthPage()` | 响应 URL 含 `authserver` 或正文含 `pwdDefaultEncryptSalt` | 同上 |
| 会话有效性 | `probeSession()` | 打 `homeExt.action`，200 且非登录页、长度 > 200、不含「请不要过快点击」 | `AuthRepository` |
| 首页信息 | `fetchHome()` | 从 `homeExt.action` 抓学期名、教学周、姓名、学号 | `data/remote/HomeParser` |
| 学期列表 | `fetchSemesters()` | `dataQuery.action?dataType=semester`，取形如 `2025-2026…秋` 的 option | `data/remote/SemesterParser` |
| 课表 | `courseTableForStd.action` → `courseTableForStd!courseTable.action` | 先从 form 取 `ids`（学号 / 班级 id），再 POST `ignoreHead=1&setting.kind=std&ids=…&startWeek=&project.id=1&semester.id=…` | `data/remote/GridParser` |
| 成绩 | `teach/grade/course/person!historyCourseGrade.action?projectType=` | 历史成绩表 | `data/remote/GradeParser` |
| 考试 | `stdExamTable.action` → `stdExamTable!examTable.action` | 先取批次，再按 `examBatch.id` 拉表 | `data/remote/ExamParser` |
| 空教室 | `classroom/apply/free.action` → `classroom/apply/free!search.action` | 先 GET 一次建立会话，再 POST 查询 | `data/remote/RoomParser` |
| 凭据存储 | `SecureStore` | RSA 密钥在 Keystore，AES-GCM 密文进 `neuq_secure`，失败不降级明文 | `core/network/SecureStore` |

旧版还有一处**必须保留的行为**：`ensureSession()` 的静默重登。会话一两天就失效，重新打登录页会让用户以为「数据丢了」；新实现遇到登录页应先用 `SecureStore` 里的密码静默重登一次，再考虑提示用户。

### 6.1 尚未验证的能力

以下都是「旧版代码这么写，但本次重构未实测」的项，阶段 3 开工前逐条打点验证；不通过就按未验证处理，不得写进验收结论：

| # | 未验证项 | 风险 |
| --- | --- | --- |
| 1 | `ids.neuq.edu.cn` / `jwxt.neuq.edu.cn` 目前仍为 HTTP，域名未变 | 换 HTTPS 后 cookie 的 `Secure` 标记与端口都要重算 |
| 2 | CAS 登录页仍使用 `pwdDefaultEncryptSalt` + `execution` + `lt` 三件套 | 换 CAS 版本会导致加密方式或字段名变化 |
| 3 | 登录是否需要验证码（`captchaResponse` 恒空是否仍成立） | 出现验证码则无法纯原生登录 |
| 4 | `homeExt.action` 仍返回含 `teach-week` 的 HTML | 首页改版会让学期 / 周次解析全空 |
| 5 | `courseTableForStd!courseTable.action` 的 POST 参数名未变 | 参数改名会让课表永远 0 条 |
| 6 | 成绩接口 `historyCourseGrade.action` 是否仍需额外参数（学年 / 批次） | 可能只返回当前学期 |
| 7 | 考试批次列表 `stdExamTable.action` 的 HTML 结构 | 解析失效 → 考试为空 |
| 8 | 空教室查询的必填参数（日期区间、楼栋、节次） | 查询失败 |
| 9 | 教务限流（「请不要过快点击」）的触发阈值 | 连续同步被拒 |
| 10 | 校园网 / VPN 要求（校外是否可直连） | 校外首启无法完成初始化 |

## 7. Room 契约（保留，不改表）

表结构与阶段 2 一致，`MIGRATION_1_2` 保留：

| 表 | 主键 / 索引 | 初始化写入方 |
| --- | --- | --- |
| `terms` | PK `id`；`active` 全库唯一 | home + 学期列表 |
| `courses` | `idx_courses_term(termId, day, start)` | 课表同步（`replaceTerm`） |
| `grades` | `idx_grades_term(termId)` | 成绩同步（`replaceTerm`） |
| `exams` | PK `id`；`idx_exams_term(termId, date)` | 考试同步（`replaceTerm`） |
| `manual_changes` | 自增 | 用户手动补课 / 调课 / 停课 |
| `hidden_cells` | 自增 | 用户隐藏格子 |
| `app_meta` | PK `key` | 库自身元信息（schema 版本、上次同步时间） |

版本管理硬规则：

1. 升级只走 `addMigrations(...)`，**禁止 `fallbackToDestructiveMigration`**——新版用户的数据同样不能因升级被抹掉。
2. 新增列 / 表必须写 `MIGRATION_n_n+1`，并补一条「迁移后旧行仍可读」的 Robolectric 用例（参照 `AppDatabaseTest` 的 v1→v2 用例）。
3. 正式迁移链建立后打开 `exportSchema`，schema JSON 入库，供后续迁移测试比对。

## 8. DataStore 键

| 键 | 类型 | 说明 |
| --- | --- | --- |
| `theme.mode` | String | `SYSTEM` / `LIGHT` / `DARK`（阶段 2 已有） |
| `week.selected` | Int? | 上次停留周次（阶段 2 已有） |
| `init.state` | String | 见第 3 节 |
| `init.startedAt` / `init.completedAt` | Long | 时间戳 |
| `init.failedSteps` | String | 失败步骤集合 |
| `sync.lastAt` / `sync.lastResult` | Long / String | 最近一次成功同步与结果摘要 |
| 外观 37 项 | 混合 | 首次进入主界面时写默认值；不读旧 `neuq_cfg_v1` |

`week.selected` 与主题属于「轻量设置」，与初始化状态分开存；用户清库不应重置主题，反之亦然。

## 9. 手动数据与个性化设置的重建

不预置、不猜测、不导入。用户在新版里的入口：

| 数据 | 入口 | 落库 |
| --- | --- | --- |
| 手动补课 / 调课 / 停课 | 课表页长按格子 → 编辑 | `manual_changes` |
| 隐藏格子（非本周等） | 课表页 → 显示设置 | `hidden_cells` |
| 外观（背景、圆角、字号、文字色…） | 设置 → 外观 | DataStore |
| 提醒（上课 / 考试） | 设置 → 提醒 | DataStore + `platform/reminder` |

## 10. 桌面组件

1. 首启成功前**不写快照**，四个组件继续显示旧版留下的快照（可能是旧账号数据，属已知影响，文案上不承诺「升级即刻正确」）。
2. 首次成功同步后按 `docs/widget-snapshot-contract.md` 写完整快照（14 天 + 根 `exams[]`），键名、字段、格式一字不改。
3. 快照写入失败不回滚业务库，记 `init.failedSteps=widget`，下次同步补写。
4. 组件本身在阶段 6 之前零改动。

## 11. 验收用例（真机）

1. 干净安装 → 登录 → 课表 / 成绩 / 考试齐全 → 杀进程重启 → 直接进主界面（`INITIALIZED`）。
2. **覆盖安装**（旧版已有数据）→ 首启进入初始化页，**不显示旧课表**；旧 localStorage 未被读取也未被删除（旧版仍能读到）；`neuq_widget` 快照未被改写。
3. 密码输错 → 提示「账号或密码不正确」，库内无半截数据，状态 `INCOMPLETE`，可重试。
4. 断网 → 提示网络不可用；恢复网络重试成功。
5. 成绩接口失败（代理拦该请求）→ 课表可用、成绩为空、状态 `INCOMPLETE`、主界面可单独重试成绩。
6. 会话隔天失效 → 触发静默重登；密码未保存时提示重新登录，且不清除已有课表。
7. 写库中途杀进程 → 重启后 `INCOMPLETE`，重跑不产生重复学期（`terms` 仍 1 条 active）。
8. 覆盖安装后回退旧版 → 旧版数据仍在（新版从未改写旧存储）。
9. 桌面组件：首启成功前显示旧快照；成功后显示新账号数据且字段齐全。
10. 提醒：首启成功后重排，数量与触发时间与旧版同账号同时间一致。

## 12. 回退与共存

- 阶段 3–5 期间旧 H5 仍随包发布，可通过调试入口回到 WebView；旧 localStorage 始终可读。
- 新版「清除数据」只清 Room + DataStore + SecureStore，不碰旧 localStorage 与除 `neuq_widget` 外的旧 prefs。
- 旧数据与旧 prefs 的最终清除交给用户在系统设置里「清除存储」，或阶段 6 之后单独评估——**本轮不做任何破坏性清理**。
