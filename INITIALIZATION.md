# 初始化与数据策略

> 阶段 3 的实现依据：升级后旧数据怎么办、首启怎么做、失败与重启之后会发生什么。
>
> 结论：本版**不读取 6.5.x 的本地数据**。覆盖安装后课表、成绩、考试、手动补课、隐藏格与 37 项外观设置全部重新建立；用户显式登录一次，由教务系统重新拉取。结构见 `ARCHITECTURE.md`，阶段安排见 `REFACTOR_PLAN.md`。代码片段为伪代码，不可直接编译。

## 1. 决策与影响面

### 1.1 不迁移旧数据

- 不读旧 WebView 的 localStorage / IndexedDB，不读旧 SharedPreferences 里的业务数据，不解析旧版 JSON。
- 不提供导入入口，不生成迁移清单，不做多来源合并，不建迁移表。
- 同包名覆盖安装，旧代码与旧资源仍在包内（`MainActivity` 暂留），但初始化流程不从它们取任何业务数据。
- 新库自己的版本管理照常保留：`AppDatabase` v1 → v2 的 `MIGRATION_1_2` 只做 `CREATE TABLE/INDEX IF NOT EXISTS`，不得改成 destructive migration。

### 1.2 允许触碰的旧存储（硬边界）

只允许三类，且都不读业务数据：

| 用途 | 接触对象 | 时机 |
| --- | --- | --- |
| 认证状态清理 | `SecureStore("jar")`、`SecureStore("jar_v2")`、`SecureStore("pwd")` 与 CookieJar 内存/持久化 Cookie | 本次安装首次初始化开始前，仅执行一次 |
| Widget 快照更新 | 四组件读取的 `neuq_widget` 快照（键 `data`） | 核心同步成功后覆写 |
| 提醒重排 | `neuq_reminders` / `neuq_exam_reminders` 中已登记的闹钟 | 核心同步成功后按新课表重排 |

**禁止**：读取、解析、迁移旧版业务数据；从旧存储推断用户身份或课表内容；用旧 Cookie 或旧密码跳过首次登录；清空旧 localStorage（旧版仍需可读）。

### 1.3 对用户的影响（更新说明与首启页需写清）

1. 覆盖安装后需要显式重新登录一次。旧 `SecureStore` 的 `pwd`、`jar` 与新版自己的 `jar_v2` 在初始化开始时即被清除，不参与、也不能替代这次登录。
2. 课表、成绩、考试来自教务，重新同步即可恢复；教务未保留的内容会真的消失（例如已下架旧学期成绩、用户手动加的期中考试）。
3. 手动补课、调课、停课、隐藏格、背景图与全部外观设置需重设。
4. 旧版备份键 `neuq_app_bak_*` 仍在设备里，但新版无入口。
5. 回退旧版：旧数据仍在、旧版可读（新版从未改写它们），但旧版看不到新版数据——这是单向的。

## 2. 初始化状态

| 状态 | 含义 | 对应界面 |
| --- | --- | --- |
| `INITIALIZED` | 核心数据可用 | 课表 / 今日 / 我的 |
| `INCOMPLETE` | 有会话但核心数据不全（同步中断、课程为空、进程被杀） | 初始化页（续跑） |
| `NOT_INITIALIZED` | 从未成功完成核心步骤 | 初始化页（登录） |

### 2.1 两类步骤：核心与可选

「能不能进主界面」只由**核心步骤**决定，这一划分是唯一判据，实现不得另立标准。

| 类别 | 步骤 | 失败后果 |
| --- | --- | --- |
| **核心（必需）** | `home`（学期 / 教学周 / 学号）、课表（先取 `ids` 再拉 `courseTable`，且解析出 ≥ 1 门课） | `INCOMPLETE`，停在初始化页；不进主界面、不写 `init.completedAt` |
| **可选（可补）** | 成绩、考试、Widget 快照、提醒重排 | 不改变状态：核心成功即 `INITIALIZED`；失败项记进 `sync.pendingSteps`，主界面提示并可单独重试 |

**课表成功、成绩失败 → 允许进主界面**，`init.state` 仍为 `INITIALIZED`，`sync.pendingSteps=grades`。成绩是「拉不到就没有」的数据，不能因它拖住整个应用。

### 2.2 持久化字段

全部在 DataStore（不进 Room，避免与业务表耦合）：

| 键 | 类型 | 含义 |
| --- | --- | --- |
| `init.state` | String | `NOT_INITIALIZED` / `INCOMPLETE` / `INITIALIZED`（冗余快照，判定以 §2.4 为准） |
| `init.startedAt` | Long | 最近一次初始化尝试开始时间（毫秒） |
| `init.completedAt` | Long | 核心步骤全部成功的时间；只写一次，此后不改写 |
| `init.failedSteps` | String | 导致核心未完成的步骤，逗号分隔，如 `home,timetable` |
| `sync.pendingSteps` | String | 可选步骤待补清单，如 `grades,widget`；与 `init.failedSteps` 语义不同，不得混用 |
| `sync.lastAt` / `sync.lastResult` | Long / String | 最近一次成功同步时间与结果摘要 |

内存态（不持久化）：`IDLE`、`LOGGING_IN`、`SYNCING`、`SUCCEEDED`、`FAILED`。

### 2.3 冷启动分支（重启后不得无故要求完整登录）

```
读 init.state，并用库内实际数据复算判定（见 2.4）

INITIALIZED
  → 直接进主界面。后台 probeSession 只做会话校验：
      有效            → 什么都不做
      失效 + 有密码   → 静默重登，成功即恢复，界面不打断
      失效 + 无密码   → 顶部非阻断提示「登录状态已失效」，点进去再登录
  → 绝不因「会话过期」重走初始化流程

INCOMPLETE
  → 先尝试续跑，不立刻要用户登录：
      ① probeSession 有效                → 自动重新执行核心请求链路（不要求输密码）
      ② 会话失效                          → 初始化页：预填学号、密码留空，要求显式登录
      （不读取已保存密码静默重登；「记住密码」只在 INITIALIZED 之后使用）

NOT_INITIALIZED
  → 初始化页：必须由用户显式输入学号 + 密码（见 2.5）
```

`INCOMPLETE` 的重启默认不弹登录页；登录后会重新执行核心请求链路，不保证从上次中断的步骤精确续跑。

### 2.4 判定式（以库为准，不看单一标记）

```
INITIALIZED    ⇔ init.completedAt != null ∧ terms 存在 active 学期 ∧ courses 非空
INCOMPLETE     ⇔ 非 INITIALIZED ∧ (init.startedAt != null ∨ 库内存在部分数据)
NOT_INITIALIZED⇔ 非 INITIALIZED ∧ init.startedAt == null ∧ 库内无业务数据
```

这条规则覆盖四个真实场景：用户手动清除应用数据（Room 没了但 DataStore 还在）、写库中途被杀（已标记完成但表为空）、覆盖安装（设备上有旧数据但新库为空 → 必须 `NOT_INITIALIZED`）、可选步骤失败（核心完整 → 仍 `INITIALIZED`，不受 `sync.pendingSteps` 影响）。

### 2.5 首次登录必须显式完成（硬规则）

`NOT_INITIALIZED` 推进到 `INITIALIZED` 的过程中，认证只能来自用户当次输入：

1. 开始前清除 `SecureStore("jar")`、`SecureStore("jar_v2")` 与 `SecureStore("pwd")`（认证清理，见 `ARCHITECTURE.md` §10）。**只在本次安装的首次初始化执行一次**；之后的失败重试不得再无条件清除刚建立的 Cookie 与密码。当前实现由 `FirstAuthCleanup` 在首次 `AuthRepository.login()` 调用 CAS 之前执行，同时清 CookieJar 内存与持久化，并在成功后写 `auth.firstCleanupAt`；清理失败时登录直接返回 `STORAGE`，不继续 CAS 请求。
2. 不预填密码、不自动提交、不做「有旧密码就静默登录」。
3. 旧 Cookie、旧 `pwd`、旧 localStorage 里的任何凭据都不能替代这次显式登录，也不作为「已登录」的证据。
4. 用户勾选「记住密码」时，**在 CAS 登录成功后**才写入本次输入的密码，供 `INITIALIZED` 之后的静默重登使用；登录失败不保存。

即：**静默重登只在 `INITIALIZED` 之后存在**，首启没有任何静默路径。

## 3. 首次启动流程（时序）

```
0. Application 启动 → AppGraph 初始化 DB / DataStore / 三个仓储
1. InitCoordinator 计算状态：见第 2 节
2. 首次进入 NOT_INITIALIZED 且尚未写过一次性完成标记时，先清旧认证（只清认证，不动业务数据；后续登录失败重试不复清）
   a. CookieJar.clear()：同时清内存与 `SecureStore("jar_v2")` 持久化
   b. SecureStore.remove("jar")、SecureStore.remove("pwd")
   c. 写 `auth.firstCleanupAt` 一次性完成标记
   d. 清理失败 → 登录返回 STORAGE，不继续 CAS 请求，也不写完成标记
3. 登录页：学号 + 密码由用户输入（不预填、不自动提交）；
   勾选「记住密码」时，在 CAS 登录成功后写 SecureStore.put("pwd", 本次输入)
4. CAS 登录（语义见第 5 节）
5. 核心步骤，逐项落结果：
   home（当前学期 / 教学周 / 姓名 / 学号）
     → 学期列表（必须拿到带真实 id 的学期；失败不按 home 学期名猜测兜底）
     → 课表（先取 ids，再拉 courseTable；0 门课按失败处理）
   核心任一项失败 → 停在此处，state = INCOMPLETE，进初始化重试页，不写 completedAt
6. 写库（单事务）：terms(active) / courses
7. 写 DataStore：init.completedAt、init.state = INITIALIZED（核心成功即刻生效）
8. 可选步骤，各自独立、失败不降级状态：
   成绩 → 考试 → Widget 快照（仅当 term 有效且课程非空）→ 重排提醒
   失败项写进 sync.pendingSteps，主界面顶部提示，可单独重试
9. 进主界面
```

约束：

- 第 5 步每步都落「成功/失败」事实；核心步骤之间不互相连带，但核心失败整体停在初始化页。
- 学期列表失败按核心失败处理，不进行无 `semester.id` 的猜测兜底；课表 POST 必须使用真实学期 id。
- 第 6 步必须是事务，不允许「学期写进去了、课程写了一半」。
- **先库后标记**：库提交成功但标记未写 → 下次启动判为 `INCOMPLETE`，按 `termId` 覆盖写，不会产生两套学期。
- 第 8 步失败不回滚库、不改 state，只把条目写进 `sync.pendingSteps`；组件与提醒继续用上一次成功的内容。
- 首次初始化结束于第 7 步；第 8 步属于主界面内的增量同步，可反复重试。

## 4. 失败与部分失败

| 场景 | 类别 | 用户可见 | 数据 | state | 后续 |
| --- | --- | --- | --- | --- | --- |
| 学号/密码错 | 核心 | 「账号或密码不正确」 | 不写库 | INCOMPLETE | 改密码重试 |
| 认证页结构变化（找不到 `salt` / `execution` / `lt`） | 核心 | 「认证页结构异常，稍后重试」 | 不写库 | INCOMPLETE | 全流程重试 |
| 网络不可达 / 超时（连接 20s、读 45s） | 核心 | 「网络不可用，请检查网络后重试」 | 不写库 | INCOMPLETE | 重试 |
| 核心步骤中会话失效 | 核心 | 「登录状态已失效，请重新登录」 | 已成功的核心项保留 | INCOMPLETE | 用户显式登录后重新执行核心请求链路，**不静默重登** |
| 学期列表失败 | 核心 | 无（严格失败） | 不继续 | INCOMPLETE | 不按 home 学期名猜测；重试核心请求 |
| 课表为空（0 门课） | 核心 | 「本学期课表为空」 | **不写空课表**、不写快照 | INCOMPLETE | 允许重试 |
| 课表拉取失败 | 核心 | 「读取课表失败（状态码）」 | 不写库 | INCOMPLETE | 重试 |
| 写库失败（磁盘满 / 约束冲突） | 核心 | 「数据保存失败，请重试」 | 事务回滚，保持上一次状态 | INCOMPLETE | 重试 |
| **成绩接口失败** | 可选 | 主界面顶部「成绩未同步」 | 课表照常，`grades` 不动 | **INITIALIZED**（`pending=grades`） | 主界面单独重试 |
| **考试接口失败** | 可选 | 主界面顶部「考试未同步」 | `exams` 不动 | **INITIALIZED**（`pending=exams`） | 主界面单独重试 |
| 快照写入失败 | 可选 | 无（组件沿用旧快照） | 库已提交 | **INITIALIZED**（`pending=widget`） | 下次同步自动补写 |
| 提醒重排失败 | 可选 | 设置页提示「提醒未能重排」 | 库已提交，旧闹钟仍在 | **INITIALIZED**（`pending=reminder`） | 主界面补排 |
| 中途杀进程 | — | — | 按事务边界：要么整批、要么没有 | 核心完成即 `INITIALIZED`，否则 `INCOMPLETE` | 重启续跑，不重复要求完整登录 |

铁律：

1. **不生成虚假空数据**：任何失败都不允许写「本学期 0 门课」的学期记录或快照；可选失败同样不许写空成绩行、空考试行。
2. **不清除已成功的数据**：成绩失败不得清掉上次成功同步的成绩。
3. **核心未完成绝不写 `init.completedAt`**；可选步骤成功也不写、不改 `init.state`。
4. **可选失败只写 `sync.pendingSteps`**：不改状态、不阻塞界面、不回滚业务库。
5. **首启必须显式登录**（§2.5）；`INITIALIZED` 之后的重启不重走初始化，也不要求重输密码。
6. 失败提示只描述事实与下一步动作，不出现堆栈或接口地址。

### 4.1 可选步骤失败后的重试流程

入口两处，行为一致：主界面顶部 banner（「成绩未同步 · 重试」/「考试未同步 · 重试」）、设置 → 数据（「重新同步成绩 / 考试 / 提醒」）。

```
点重试
  → 复用当前会话（不重跑登录、不重跑课表、不清已有数据）
      ├─ 会话有效                              → 直接拉取
      ├─ 会话失效 + 状态为 INITIALIZED + 有密码  → 静默重登一次，成功则继续
      └─ 其余（非 INITIALIZED 或无密码）         → 跳 login 页；登录成功后回到原页面并继续这次重试
  → 成功：写库（replaceTerm 覆盖该学期）→ 从 sync.pendingSteps 移除该项 → 更新 sync.lastAt / lastResult
  → 失败：保留 pending 项与原数据，banner 继续显示，允许再次重试
```

重试不得产生副作用：不重写 `init.startedAt`、不动 `init.completedAt`、不清空其它已成功的数据。

### 4.2 重试成功后如何更新初始化状态

| 重试的步骤 | 成功后的状态变化 |
| --- | --- |
| 核心步骤（home / 课表），此前为 `INCOMPLETE` | 写 `init.completedAt`、`init.state = INITIALIZED`，清 `init.failedSteps`；随后自动跑一遍可选步骤 |
| 核心步骤，此前已是 `INITIALIZED` | 不改 `init.*`，只更新数据与 `sync.lastAt` |
| 可选步骤（成绩 / 考试 / 快照 / 提醒） | **不改 `init.state`**，只从 `sync.pendingSteps` 移除该项并记 `sync.lastAt` |
| 可选步骤成功但核心仍未完成 | 状态保持 `INCOMPLETE`——可选步骤成功不能把应用判为已初始化 |

一句话：`init.state` 只由核心步骤决定，`sync.pendingSteps` 只由可选步骤决定，两者不互相写入。

## 5. CAS 与网络：复用的协议语义

旧实现没有独立网络类，全部在 `Bridge.java` 与 `assets/index.html` 的同步函数里。复用的是**协议语义**，不是代码形态。

| 能力 | 语义要点 | 新位置 |
| --- | --- | --- |
| 手动重定向 | 关闭自动跟随，最多 9 跳；301/302/303 转 GET，307/308 保留方法与请求体 | `core/network/AcademicClient` |
| 请求头 | 固定移动端 UA、`Accept-Encoding: identity`、`zh-CN` | 同上 |
| Cookie | 保留 Domain / Path / Expires / Secure / HttpOnly，按 host + path 匹配发送，Secure 只走 HTTPS | `core/network/PersistentCookieJar` |
| 登录页解析 | 取 `pwdDefaultEncryptSalt`、`execution`、`lt` | `data/remote/CasLogin` |
| 密码加密 | AES-128-CBC，key = iv = `salt` 前 16 字节；明文 = 64 位随机前缀 + 密码；PKCS#7；Base64 | `core/network/CasCrypto` |
| 登录提交 | POST `username` / `password` / `lt` / `dllt=userNamePasswordLogin` / `execution` / `_eventId=submit` / `rmShown=1` / `captchaResponse=` | 同上 |
| 失败识别 | 响应 URL 含 `authserver` 或正文含 `pwdDefaultEncryptSalt` | 同上 |
| 会话有效性 | 打 `homeExt.action`，200 且非登录页、长度 > 200、不含「请不要过快点击」 | `AuthRepository` |
| 首页信息 | 从 `homeExt.action` 抓学期名、教学周、姓名、学号 | `data/remote/HomeParser` |
| 学期列表 | `dataQuery.action?dataType=semester`，取形如 `2025-2026…秋` 的 option | `data/remote/SemesterParser` |
| 课表 | `courseTableForStd.action` → `courseTableForStd!courseTable.action`；先从 form 取 `ids`，再 POST `ignoreHead=1&setting.kind=std&ids=…&startWeek=&project.id=1&semester.id=…` | `data/remote/GridParser` |
| 成绩 | `teach/grade/course/person!historyCourseGrade.action?projectType=` | `data/remote/GradeParser` |
| 考试 | `stdExamTable.action` → `stdExamTable!examTable.action`，先取批次再按 `examBatch.id` 拉表 | `data/remote/ExamParser` |
| 空教室 | `classroom/apply/free.action` → `classroom/apply/free!search.action`，先 GET 建立会话再 POST | `data/remote/RoomParser` |
| 凭据存储 | RSA 密钥在 Keystore，AES-GCM 密文进 `neuq_secure`，失败不降级明文 | `core/network/SecureStoreCookieStorage`（复用旧 `SecureStore`） |

必须保留的行为：`ensureSession()` 的静默重登。会话一两天就失效，重新打登录页会让用户以为「数据丢了」；新实现在**已 `INITIALIZED`** 的前提下，遇到登录页先用 `SecureStore` 里的密码静默重登一次，再考虑提示用户。`NOT_INITIALIZED` 与 `INCOMPLETE` 没有这条路径（§2.3、§2.5）。**当前状态：尚未实现；本轮不做密码记忆、自动重登或静默重登。**

### 5.1 尚未验证的能力

以下均为「旧版代码这么写、本次重构未实测」的项，阶段 3 开工前逐条打点；不通过就按未验证处理，不得写进验收结论。

| # | 未验证项 | 风险 |
| --- | --- | --- |
| 1 | `ids.neuq.edu.cn` / `jwxt.neuq.edu.cn` 仍为 HTTP，域名未变 | 换 HTTPS 后 cookie 的 `Secure` 标记与端口都要重算 |
| 2 | CAS 登录页仍使用 `pwdDefaultEncryptSalt` + `execution` + `lt` 三件套 | 换 CAS 版本会导致加密方式或字段名变化 |
| 3 | 登录是否需要验证码（`captchaResponse` 恒空是否仍成立） | 出现验证码则无法纯原生登录 |
| 4 | `homeExt.action` 仍返回含 `teach-week` 的 HTML | 首页改版会让学期 / 周次解析全空 |
| 5 | `courseTableForStd!courseTable.action` 的 POST 参数名未变 | 参数改名会让课表永远 0 条 |
| 6 | 成绩接口 `historyCourseGrade.action` 是否仍需额外参数（学年 / 批次） | 可能只返回当前学期 |
| 7 | 考试批次列表 `stdExamTable.action` 的 HTML 结构 | 解析失效 → 考试为空 |
| 8 | 空教室查询的必填参数（日期区间、楼栋、节次） | 查询失败 |
| 9 | 教务限流（「请不要过快点击」）的触发阈值 | 连续同步被拒 |
| 10 | 校园网 / VPN 要求（校外是否可直连） | 校外首启无法完成初始化 |

## 6. Room 契约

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

1. 升级只走 `addMigrations(...)`，禁止 `fallbackToDestructiveMigration`——新版用户的数据同样不能因升级被抹掉。
2. 新增列 / 表必须写 `MIGRATION_n_n+1`，并补一条「迁移后旧行仍可读」的用例（参照 `AppDatabaseTest` 的 v1→v2 用例）。
3. 迁移链建立后打开 `exportSchema`，schema JSON 入库，供后续迁移测试比对。

## 7. DataStore 键

| 键 | 类型 | 说明 |
| --- | --- | --- |
| `theme.mode` | String | `SYSTEM` / `LIGHT` / `DARK` |
| `week.selected` | Int? | 上次停留周次 |
| `init.state` | String | 见第 2 节，只反映核心步骤 |
| `init.startedAt` / `init.completedAt` | Long | 开始时间 / 核心完成时间（后者只写一次） |
| `init.failedSteps` | String | 导致核心未完成的步骤集合 |
| `sync.pendingSteps` | String | 可选步骤待补清单（`grades` / `exams` / `widget` / `reminder`），与 `init.failedSteps` 互不混用 |
| `sync.lastAt` / `sync.lastResult` | Long / String | 最近一次成功同步与结果摘要 |
| 外观 37 项 | 混合 | 首次进入主界面时写默认值，不读旧 `neuq_cfg_v1` |

`week.selected` 与主题属「轻量设置」，与初始化状态分开存；用户清库不重置主题，反之亦然。

## 8. 手动数据与个性化设置的重建

不预置、不猜测、不导入。用户在新版里的入口：

| 数据 | 入口 | 落库 |
| --- | --- | --- |
| 手动补课 / 调课 / 停课 | 课表页长按格子 → 编辑 | `manual_changes` |
| 隐藏格子（非本周等） | 课表页 → 显示设置 | `hidden_cells` |
| 外观（背景、圆角、字号、文字色…） | 设置 → 外观 | DataStore |
| 提醒（上课 / 考试） | 设置 → 提醒 | DataStore + `platform/reminder` |

## 9. 桌面组件与提醒的兼容行为

1. 核心同步前不写快照，四组件继续显示旧版留下的快照（可能是旧账号数据，属已知影响，文案上不承诺「升级即刻正确」）。
2. 核心同步成功后按 `docs/widget-snapshot-contract.md` 写完整快照（14 天 + 根 `exams[]`），键名、字段、格式一字不改。
3. 快照写入失败不回滚业务库，`sync.pendingSteps` 加 `widget`（不改 `init.state`），下次同步补写。
4. 提醒重排在核心同步成功后触发，复用 `Reschedule.all()` 的四个步骤（上课提醒 / 考试提醒 / 组件刷新 / 组件排程），单步失败只记日志。
5. 初始化阶段不弹权限引导；通知权限与精确闹钟权限仍由设置页 / 提醒开关触发，保持旧行为。

## 10. 手动数据重建与清除

- 「我的 → 清除数据」：清 `init` 键与 Room 表，回到 `NOT_INITIALIZED`（等同首次启动），保留 `settings` 中的主题偏好。
- 「退出登录」：只清 `SecureStore("jar_v2")`、`("pwd")` 与内存 Cookie，保留已同步的课表（离线可看），状态转 `INCOMPLETE`，下次启动登录后重同步。
- 两条路径都不触碰旧版存储；旧数据与旧 prefs 的最终清除交给用户在系统设置里「清除存储」。

## 11. 验收用例（真机，16 条）

1. 干净安装 → 显式登录 → 课表 / 成绩 / 考试齐全 → 杀进程重启 → 直接进主界面（`INITIALIZED`），不再要求登录。
2. 覆盖安装（旧版已有数据）→ 首启进入初始化页，不显示旧课表；旧 localStorage 未被读取也未被删除（旧版仍能读到）；`neuq_widget` 快照在核心同步成功前未被改写。
3. 密码输错 → 提示「账号或密码不正确」，库内无半截数据，状态 `INCOMPLETE`，可重试。
4. 断网 → 提示网络不可用；恢复网络重试成功。
5. 成绩接口失败（代理拦该请求）→ 能进主界面、课表可用、状态仍为 `INITIALIZED`、`sync.pendingSteps=grades`、banner 可单独重试成绩。
6. 考试接口失败 → 同上，`pending=exams`，状态不降级。
7. 已 `INITIALIZED` 时会话隔天失效 → 触发静默重登；密码未保存时提示重新登录，且不清除已有课表。`INCOMPLETE` 时会话失效 → 直接要求重新登录，不发起静默登录。
8. 写库中途杀进程 → 重启后 `INCOMPLETE`，重跑不产生重复学期（`terms` 仍 1 条 active），会话有效时不要求重输密码。
9. 覆盖安装后回退旧版 → 旧版数据仍在（新版从未改写旧存储）。
10. 桌面组件：核心同步成功前显示旧快照；成功后显示新账号数据且字段齐全。
11. 提醒：核心同步成功后重排，数量与触发时间与旧版同账号同时间一致。
12. 可选步骤失败后重启：成绩失败状态下杀进程再启动 → 直接进主界面，不弹初始化页、不要求重新登录，banner 仍提示成绩未同步。
13. 可选步骤重试成功：主界面重试成绩成功 → `sync.pendingSteps` 移除 `grades`、`init.state` 不变、`init.completedAt` 未被改写。
14. 保存的密码不能绕过首启：覆盖安装前设备上已有 `pwd`、`jar` 与 `jar_v2` → 首启仍停在登录页要求显式输入，未自动登录；输入后旧凭据与旧 jar_v2 均已被清除。
15. 首启无静默路径：`NOT_INITIALIZED` 状态下不输入登录信息直接触发同步 → 不得发起任何自动登录请求。
16. 初始化重试不清凭据：首启登录成功建立 Cookie 后核心步骤失败 → 直接重试 → 不得再次清除 Cookie 或密码，原会话仍可用。

## 12. 回退与共存

- 阶段 3–5 期间旧 H5 仍随包发布，可通过调试入口回到 WebView；旧 localStorage 始终可读。
- 新版「清除数据」只清 Room + DataStore + SecureStore，不碰旧 localStorage 与 `neuq_widget` 以外的旧 prefs。
- 本轮不做任何破坏性清理。
