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
| `SecureStore`（Keystore + AES-GCM）、`CookieJar`（属性解析/持久化）、`Bridge.doRequest` 的重定向状态机 | 保留，改写为 Kotlin（见第 6 节与 `ARCHITECTURE.md` 第 12 节） |
| 手动补课 / 调课 / 停课、隐藏格、37 项外观设置 | 功能保留，**数据由用户在新版重建**（第 9 节） |
| 旧版本地数据本身 | 保留在设备上，**不读、不删、不覆盖**（第 2 节） |

### 1.3 对用户的影响（必须在更新说明与首启页写清）

1. 覆盖安装后**需要用户显式重新登录一次**。旧 `SecureStore` 里的 `pwd` 与 `jar` 在初始化开始时即被清除，不参与、也不能替代这一次登录（不预填密码、不自动提交）。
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
| `shared_prefs/neuq_secure.xml` | `jar`（加密 cookie 串）、`pwd`（加密密码） | 保留 | **首启一律清除**（认证清理，见 `ARCHITECTURE.md` 第 10 节）；此后只写本次安装内用户显式登录后选择记住的密码 |
| `shared_prefs/neuq_widget.xml` | `data`（组件快照） | 保留 | 首启成功前**继续被四组件读取**，新版只在数据完整时覆写 |
| `shared_prefs/neuq_widget_log.xml` | 组件排障日志 | 保留 | 不使用 |
| `shared_prefs/neuq_reminders.xml`、`neuq_exam_reminders.xml` | 已排的闹钟记录 | 保留 | 首启成功后由新版重排并覆盖 |
| `databases/neuq.db` | Room 业务库（v2） | 阶段 2 起才存在 | 使用 |
| Android Keystore 条目 `neuq_secure_v1` | RSA 密钥 | 覆盖安装保留，**卸载即删** | 使用（`SecureStore` 不变） |

结论：**旧数据物理上还在**，只是新版没有读取路径。这正是「允许丢失」的实现方式——不迁移、不清理、不解释旧库，避免多写一套解析与合并逻辑，也保住「回退旧版仍可用」。

## 3. 初始化状态机

### 3.1 两类步骤：核心与可选

「能不能进主界面」只由**核心步骤**决定，其余都算可补的可选同步。这个划分是本节的唯一判据，任何实现不得另立标准。

| 类别 | 步骤 | 失败后果 |
| --- | --- | --- |
| **核心（必需）** | `home`（学期 / 教学周 / 学号）、课表（`ids` + `courseTable`，且解析出 ≥ 1 门课） | 状态为 `INCOMPLETE`，停在初始化页；**不进主界面**、不写 `init.completedAt` |
| **可选（可补）** | 成绩、考试、Widget 快照、提醒重排 | **不改变状态**：核心成功即为 `INITIALIZED`，可正常进主界面；失败项记进 `sync.pendingSteps`，主界面提示并可单独重试 |

结论直说：**课表成功、成绩失败 → 允许进主界面**，`init.state` 仍是 `INITIALIZED`，`sync.pendingSteps=grades`。成绩属于「拉不到就没有」的数据，不能因为它拖住整个应用。

### 3.2 持久化字段

全部在 DataStore（不进 Room，避免与业务表耦合）：

| 键 | 类型 | 含义 |
| --- | --- | --- |
| `init.state` | String | `NOT_INITIALIZED` / `INCOMPLETE` / `INITIALIZED`（冗余快照，判定以 3.4 的规则为准） |
| `init.startedAt` | Long | 最近一次初始化尝试开始时间（毫秒） |
| `init.completedAt` | Long | **核心步骤**全部成功的时间；只在核心成功那一刻写一次，此后不再改写 |
| `init.failedSteps` | String | 导致核心未完成的步骤，逗号分隔，如 `home,timetable` |
| `sync.pendingSteps` | String | 可选步骤待补清单，逗号分隔，如 `grades,widget`；与 `init.failedSteps` 语义不同，不得混用 |

内存态（不持久化）：`IDLE`、`LOGGING_IN`、`SYNCING`、`SUCCEEDED`、`FAILED`。

### 3.3 冷启动分支（重启后不得无故要求完整登录）

```
读 init.state，并用库内实际数据复算判定（见 3.4）

INITIALIZED
  → 直接进主界面。后台 probeSession 只做会话校验：
      有效            → 什么都不做
      失效 + 有密码   → 静默重登，成功即恢复，界面不打断
      失效 + 无密码   → 顶部非阻断提示「登录状态已失效」，点进去再登录
  → 绝不因为「会话过期」重新走初始化流程

INCOMPLETE
  → 先尝试续跑，不立刻要用户登录：
      ① probeSession 有效                → 自动继续未完成的核心步骤（不要求输入密码）
      ② 会话失效 + 有本次安装记住的密码   → 静默重登一次后继续
      ③ 两者都不成立                     → 初始化页：预填学号、密码留空，要求显式登录

NOT_INITIALIZED
  → 初始化页：必须由用户显式输入学号 + 密码（见 3.5）
```

要点：`INCOMPLETE` 的重启**默认不弹登录页**，只有当「没有有效会话」且「没有可用的已记住密码」时才要求登录；登录后从**未完成的那一步**继续，已成功的核心步骤不重跑。

### 3.4 判定式（以库为准，不看单一标记）

```
INITIALIZED    ⇔ init.completedAt != null ∧ terms 存在 active 学期 ∧ courses 非空
INCOMPLETE     ⇔ 非 INITIALIZED ∧ (init.startedAt != null ∨ 库内存在部分数据)
NOT_INITIALIZED⇔ 非 INITIALIZED ∧ init.startedAt == null ∧ 库内无业务数据
```

这条规则解决四个真实场景：用户手动清除应用数据（Room 没了但 DataStore 还在）、写库中途被杀（DataStore 已标记完成但表为空）、覆盖安装（旧 localStorage 有数据但新库为空 → 必须是 `NOT_INITIALIZED`，不能因为「设备上有旧数据」就当成已初始化）、以及可选步骤失败（核心已完整 → 仍是 `INITIALIZED`，不受 `sync.pendingSteps` 影响）。

### 3.5 首次登录必须显式完成（硬规则）

`NOT_INITIALIZED` 推进到 `INITIALIZED` 的过程中，认证只能来自用户当次输入：

1. 开始前清除 `SecureStore("jar")` 与 `SecureStore("pwd")`（属认证清理，见 `ARCHITECTURE.md` 第 10 节）。
2. **不预填密码**、不自动提交、不做「有旧密码就静默登录」。
3. 旧 Cookie、旧 `pwd`、旧 localStorage 里的任何凭据，都不能替代这一次显式登录；它们既不参与首启，也不作为「已登录」的证据。
4. 用户勾选「记住密码」时，写的也是**本次输入**的密码，供 `INITIALIZED` 之后的静默重登使用，不参与首次初始化本身。

即：**静默重登只在 `INITIALIZED` 之后存在**，首启没有任何静默路径。

## 4. 首次启动流程（时序）

```
0. Application 启动 → AppGraph 初始化 DB / DataStore / 三个仓储
1. InitCoordinator 计算状态：见第 3 节
2. 需要初始化时，先清旧认证（只清认证，不动业务数据）
   a. SecureStore.remove("jar")            // 旧 cookie 串，域名与格式都可能失效
   b. SecureStore.remove("pwd")            // 旧密码一律作废，禁止成为首启的登录捷径
   c. CookieManager 定向删除 ids.neuq.edu.cn / jwxt.neuq.edu.cn 的 cookie
   d. 不调用 CookieManager.removeAllCookies()：会顺带清掉 WebView 里其它站点的 cookie，
      且对旧 localStorage 无意义（后者本就不读）
   e. 写 init.startedAt，state = INCOMPLETE
3. 登录页：学号 + 密码由用户输入（不预填密码、不自动提交）；
   勾选「记住密码」时才 SecureStore.put("pwd", 本次输入)
4. CAS 登录（复用旧流程的语义，见第 6 节）
5. 核心步骤，逐项落结果：
   home（当前学期 / 教学周 / 姓名 / 学号）
     → 学期列表（失败可按 home 学期名兜底）
     → 课表（先取 ids，再拉 courseTable；0 门课按失败处理）
   核心任一项失败 → 停在这里，state = INCOMPLETE，进初始化重试页，不写 completedAt
6. 写库（单事务）：terms(active) / courses
7. 写 DataStore：init.completedAt、init.state = INITIALIZED（核心成功即刻生效）
8. 可选步骤，各自独立、失败不降级状态：
   成绩 → 考试 → Widget 快照（仅当 term 有效且课程非空）→ 重排提醒
   失败项写进 sync.pendingSteps，主界面顶部提示，可单独重试
9. 进主界面
```

约束：

- 第 5 步每一步都要落「成功/失败」事实；核心步骤之间不互相连带（学期列表失败可兜底），但核心失败整体停在初始化页。
- 第 6 步必须是事务：不允许出现「学期写进去了、课程写了一半」。
- 第 7 步与第 6 步的先后关系：**先库后标记**。库提交成功但标记未写 → 下次启动判为 `INCOMPLETE`，重跑按 `termId` 覆盖写，不会产生两套学期。
- 第 8 步失败（成绩 / 考试 / 快照 / 提醒任一失败）**不回滚库、不改 state**，只把条目写进 `sync.pendingSteps`；组件与提醒继续用上一次成功的内容。
- 首次初始化结束于第 7 步；第 8 步属于主界面内的增量同步，可在用户使用过程中反复重试。

## 5. 失败与部分失败

| 场景 | 类别 | 用户可见 | 数据 | state | 后续 |
| --- | --- | --- | --- | --- | --- |
| 学号/密码错 | 核心 | 「账号或密码不正确」 | 不写库 | INCOMPLETE | 改密码重试 |
| 认证页结构变化（找不到 `salt` / `execution` / `lt`） | 核心 | 「认证页结构异常，稍后重试」 | 不写库 | INCOMPLETE | 全流程重试 |
| 网络不可达 / 超时（连接 20s、读 45s） | 核心 | 「网络不可用，请检查网络后重试」 | 不写库 | INCOMPLETE | 重试 |
| 核心步骤中会话失效 | 核心 | 静默重登一次；仍失败提示「登录状态已失效」 | 已成功的核心项保留 | INCOMPLETE | 登录后从**未完成的那一步**续跑 |
| 学期列表失败 | 核心（可兜底） | 无（按 home 学期名兜底） | 继续 | 不变 | 兜底也拿不到学期 → 按核心失败处理 |
| 课表为空（0 门课） | 核心 | 「本学期课表为空」 | **不写空课表**、不写快照 | INCOMPLETE | 允许重试 |
| 课表拉取失败 | 核心 | 「读取课表失败（状态码）」 | 不写库 | INCOMPLETE | 重试 |
| 写库失败（磁盘满 / 约束冲突） | 核心 | 「数据保存失败，请重试」 | 事务回滚，保持上一次状态 | INCOMPLETE | 重试 |
| **成绩接口失败** | 可选 | 主界面顶部「成绩未同步」 | 课表照常，`grades` 不动 | **INITIALIZED**（`pending=grades`） | 主界面单独重试 |
| **考试接口失败** | 可选 | 主界面顶部「考试未同步」 | `exams` 不动 | **INITIALIZED**（`pending=exams`） | 主界面单独重试 |
| 快照写入失败 | 可选 | 无（组件沿用旧快照） | 库已提交 | **INITIALIZED**（`pending=widget`） | 下次同步自动补写 |
| 提醒重排失败 | 可选 | 设置页提示「提醒未能重排」 | 库已提交，旧闹钟仍在 | **INITIALIZED**（`pending=reminder`） | 主界面补排 |
| 中途杀进程 | — | — | 按事务边界：要么整批、要么没有 | 核心完成即 `INITIALIZED`，否则 `INCOMPLETE` | 重启续跑，不重复要求完整登录 |

铁律：

1. **不生成虚假空数据**：任何失败都不允许写「本学期 0 门课」的学期记录或快照；可选步骤失败同样不许写空成绩行、空考试行。
2. **不清除已成功的数据**：成绩失败不得清掉上次成功同步的成绩。
3. **核心未完成绝不写 `init.completedAt`**；可选步骤成功也不写、不改 `init.state`。
4. **可选失败只写 `sync.pendingSteps`**：不改状态、不阻塞界面、不回滚业务库。
5. **首启必须显式登录**（3.5）；`INITIALIZED` 之后的重启不重复走初始化，也不再要求用户重新输入密码。
6. 失败提示只描述事实与下一步动作，不出现堆栈或接口地址。

### 5.1 可选步骤失败后的重试流程

入口有两处，行为一致：

- 主界面顶部 banner：「成绩未同步 · 重试」/「考试未同步 · 重试」；
- 设置 → 数据 → 「重新同步成绩 / 考试 / 提醒」。

```
点重试
  → 复用当前会话（不重跑登录、不重跑课表、不清已有数据）
      ├─ 会话有效            → 直接拉取
      ├─ 会话失效 + 有密码    → 静默重登一次，成功则继续
      └─ 会话失效 + 无密码    → 跳 login 页；登录成功后回到原页面并继续这次重试
  → 成功：写库（replaceTerm 覆盖该学期）→ 从 sync.pendingSteps 移除该项 → 更新 sync.lastAt / lastResult
  → 失败：保留 pending 项与原数据，banner 继续显示，允许再次重试
```

重试**不得**产生副作用：不重写 `init.startedAt`、不动 `init.completedAt`、不清空其它已成功的数据。

### 5.2 重试成功后如何更新初始化状态

| 重试的步骤 | 成功后的状态变化 |
| --- | --- |
| 核心步骤（home / 课表），此前为 `INCOMPLETE` | 写 `init.completedAt`、`init.state = INITIALIZED`，清 `init.failedSteps`；随后自动跑一遍可选步骤 |
| 核心步骤，此前已是 `INITIALIZED` | 不改 `init.*`，只更新数据与 `sync.lastAt` |
| 可选步骤（成绩 / 考试 / 快照 / 提醒） | **不改 `init.state`**，只从 `sync.pendingSteps` 移除该项并记 `sync.lastAt` |
| 可选步骤成功但核心仍未完成 | 状态保持 `INCOMPLETE`——可选步骤无论如何成功，都不能把应用判为已初始化 |

一句话：`init.state` 只由核心步骤决定，`sync.pendingSteps` 只由可选步骤决定，两者不互相写入。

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

旧版还有一处**必须保留的行为**：`ensureSession()` 的静默重登。会话一两天就失效，重新打登录页会让用户以为「数据丢了」；新实现在**应用已 `INITIALIZED`** 的前提下，遇到登录页应先用 `SecureStore` 里的密码静默重登一次，再考虑提示用户。首启阶段没有这条路径（见 3.5）。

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
| `init.state` | String | 见第 3 节，只反映核心步骤 |
| `init.startedAt` / `init.completedAt` | Long | 开始时间 / 核心完成时间（后者只写一次） |
| `init.failedSteps` | String | 导致核心未完成的步骤集合 |
| `sync.pendingSteps` | String | 可选步骤待补清单（`grades` / `exams` / `widget` / `reminder`），与 `init.failedSteps` 互不混用 |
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
2. 核心同步成功后按 `docs/widget-snapshot-contract.md` 写完整快照（14 天 + 根 `exams[]`），键名、字段、格式一字不改。
3. 快照写入失败不回滚业务库，记 `sync.pendingSteps` 加上 `widget`（**不改 `init.state`**），下次同步补写。
4. 组件本身在阶段 6 之前零改动。

## 11. 验收用例（真机）

1. 干净安装 → 显式登录 → 课表 / 成绩 / 考试齐全 → 杀进程重启 → 直接进主界面（`INITIALIZED`），**不再要求登录**。
2. **覆盖安装**（旧版已有数据）→ 首启进入初始化页，**不显示旧课表**；旧 localStorage 未被读取也未被删除（旧版仍能读到）；`neuq_widget` 快照在核心同步成功前未被改写。
3. 密码输错 → 提示「账号或密码不正确」，库内无半截数据，状态 `INCOMPLETE`，可重试。
4. 断网 → 提示网络不可用；恢复网络重试成功。
5. **成绩接口失败**（代理拦该请求）→ 能进主界面、课表可用、状态仍为 `INITIALIZED`、`sync.pendingSteps=grades`、banner 可单独重试成绩。
6. 考试接口失败 → 同上，`pending=exams`，状态不降级。
7. 会话隔天失效 → 触发静默重登；密码未保存时提示重新登录，且不清除已有课表。
8. 写库中途杀进程 → 重启后 `INCOMPLETE`，重跑不产生重复学期（`terms` 仍 1 条 active），也不要求用户重输密码（会话有效时）。
9. 覆盖安装后回退旧版 → 旧版数据仍在（新版从未改写旧存储）。
10. 桌面组件：核心同步成功前显示旧快照；成功后显示新账号数据且字段齐全。
11. 提醒：核心同步成功后重排，数量与触发时间与旧版同账号同时间一致。
12. **可选步骤失败后重启**：成绩失败状态下杀进程再启动 → 直接进主界面，不弹初始化页、不要求重新登录，banner 仍提示成绩未同步。
13. **可选步骤重试成功**：主界面重试成绩成功 → `sync.pendingSteps` 移除 `grades`、`init.state` 不变、`init.completedAt` 未被改写。
14. **保存的密码不能绕过首启**：覆盖安装前设备上已有 `pwd` 与 `jar` → 首启仍停在登录页要求显式输入，未自动登录；输入后旧凭据已被清除。
15. **首启无静默路径**：`NOT_INITIALIZED` 状态下，断开登录输入直接触发同步 → 不得发起任何自动登录请求。

## 12. 回退与共存

- 阶段 3–5 期间旧 H5 仍随包发布，可通过调试入口回到 WebView；旧 localStorage 始终可读。
- 新版「清除数据」只清 Room + DataStore + SecureStore，不碰旧 localStorage 与除 `neuq_widget` 外的旧 prefs。
- 旧数据与旧 prefs 的最终清除交给用户在系统设置里「清除存储」，或阶段 6 之后单独评估——**本轮不做任何破坏性清理**。
