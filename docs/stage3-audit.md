# 阶段 3 第一轮：现状审查与接口验证方案

> 状态：第一轮审查完成；第二轮 2a（网络底座）、2b（CAS 认证核心）与 3a（教务解析器）已按本文落地。
> 分支 `native-compose`。本文描述旧实现的真实行为、新框架接口与验证方法；2a / 2b / 3a 的实现与测试在 §8、§9 已标注。

## 0. 结论摘要

1. **可复用的是协议语义，不是旧代码形态**。CAS 登录、重定向状态机、Cookie 匹配、会话探测、四个教务接口的语义都集中在 `Bridge.java` 与 `assets/index.html`，可以逐条搬进 Kotlin；`Bridge` 本身不进入新链路。
2. **旧实现的强约束有三条**：只允许 HTTP 明文访问 `ids.neuq.edu.cn` / `jwxt.neuq.edu.cn`（`network_security_config.xml` 白名单）、固定移动端 UA、`Accept-Encoding: identity`。这三条不满足会直接登录失败或页面编码错乱。
3. **必须改掉的旧行为**：首启时「CAS 已落到 jwxt 就直接复用登录态」的捷径、旧明文 Cookie 的一次性迁移。二者都与「首次必须显式登录」冲突。
4. **最大未知不在代码，在教务**：CAS 页面字段、课表 `TaskActivity` 结构、成绩表列序都靠正则匹配。本轮不抓包、不使用 HAR：这些外部事实统一在「新版登录界面可用后，由用户在真机手动登录」时验证；在那之前一律标为未验证，自动化测试只证明「按旧语义实现正确」，不证明「教务现在仍这么返回」。
5. **已确认引入 OkHttp 4.12 + 自建 CookieJar**（第二轮 2a 已落地）。理由：手动重定向、Cookie 属性、连接复用都已被生产验证；用 `HttpURLConnection` 重写等于把旧实现的边界 bug 再抄一遍。

## 1. 审查方法与证据等级

- 只读当前仓库 `native-compose` 的代码与文档，未发起任何真实教务请求，未在设备上登录。
- 证据等级：
  - **A｜代码确证**：仓库代码中路径唯一、条件明确，读代码即可确定。
  - **B｜运行历史**：该实现随 6.5.x 发布并被实际使用，说明主路径可用；但本轮没有复现真实会话。
  - **C｜未验证**：依赖教务页面结构、列序、限流阈值等外部事实，只能等新版登录界面完成后由用户真机手动登录确认；自动化测试不能替代这一步。
- 本文所有「实际行为」默认是 A；凡依赖外部服务的判断单独标 C。
- 旧版 `MainActivity` 是 WebView，网络实际由 Java `HttpURLConnection` 执行，JS 只通过 `window.Neuq.request` 拿结果（`index.html:1950-1968`）。所以「旧协议行为」等于 `Bridge.doRequest` 的行为，而不是浏览器 `fetch` 的行为。

## 2. 旧实现位置清单

| 能力 | 文件与行 | 说明 |
| --- | --- | --- |
| HTTP 执行与重定向 | `android/java/com/neuq/tt/Bridge.java:132-177` | 手动跟随，最多 9 跳，超时 20s/45s |
| 请求头 | `Bridge.java:54-55,144-147` | 固定 UA、`Accept-Encoding: identity`、`zh-CN` |
| Cookie 回填 | `Bridge.java:148-149,189-191` | 每跳按当前 URL 生成 `Cookie` 头 |
| Set-Cookie 收集 | `Bridge.java:159,193-203` | 每跳先存 Cookie 再决定是否跳转 |
| Cookie 模型与匹配 | `CookieJar.java:49-73,75-134,201-212` | Domain/Path/Expires/Secure/HttpOnly |
| Cookie 持久化 | `Bridge.java:205-222` + `CookieJar.java:136-176` | 旧版 `SecureStore("jar")`；含旧明文格式迁移（新版用 `jar_v2`，不迁移） |
| 凭据加密 | `SecureStore.java:41-138` | Keystore RSA 包装随机 AES-128-GCM |
| 登录表单（原生对话框） | `Bridge.java:65-105` | 仅输入学号密码，回填 JS |
| JS 网络封装 | `index.html:1948-1971` | 桥调用 + 60s 超时 + 错误归一 |
| CAS / EAMS 地址 | `index.html:1974-1975` | 均为 `http://` |
| 密码加密 | `index.html:1931-1945` | AES-128-CBC，key=iv=salt 前 16 字节 |
| 登录流程 | `index.html:2188-2201` | GET CAS → 解析字段 → POST |
| 登录态判定 | `index.html:2065-2069` | 正文含 `pwdDefaultEncryptSalt` 或 URL 含 `authserver/login` |
| 会话探测 | `index.html:2089-2097` | `homeExt.action` 状态/长度/限流文案 |
| 静默重登与重试 | `index.html:2129-2179` | 5 分钟缓存、`authedReq` 重试一次 |
| 首页解析 | `index.html:2203-2223` | 学期、教学周、姓名、学号 |
| 学期列表 | `index.html:2231-2247` | `dataQuery.action?dataType=semester`，按学年+季节匹配 |
| 课表 ids | `index.html:2522-2527` | 从 `addInput(form,"ids",...)` 取学号/班级 id |
| 课表请求 | `index.html:2528-2530` | POST，校验正文含 `TaskActivity` |
| 课表解析 | `assets/js/parse.js:84-162` | `TaskActivity` 片段 + title 校正教师 |
| 周次解析 | `parse.js:26-38` | 逗号/顿号/单双周 |
| 成绩 | `index.html:2284-2299` | 历史成绩表，≥11 列才收 |
| 考试 | `index.html:3422-3436` + `parse.js:164-191` | 批次选择 + 考试表 |
| 一次同步的编排 | `index.html:2505-2550` | 登录→首页→学期→课表→成绩，含固定等待 |
| 明文流量白名单 | `android/res/xml/network_security_config.xml` | 仅 `ids.neuq.edu.cn`、`jwxt.neuq.edu.cn`、`127.0.0.1` 允许 cleartext |
| 网络权限 | `android/AndroidManifest.xml:7,27-28` | `INTERNET` + `usesCleartextTraffic=true` |

## 3. CAS 与网络协议分析

### 3.1 入口与请求头

- CAS 入口：`http://ids.neuq.edu.cn/authserver/login?service=http%3A%2F%2Fjwxt.neuq.edu.cn%2Feams%2F`（A）。
- EAMS 根：`http://jwxt.neuq.edu.cn/eams/`（A）。
- 固定头：`User-Agent` 为移动端 Chrome UA；`Accept: text/html,...`；`Accept-Language: zh-CN`；`Accept-Encoding: identity`（A，`Bridge.java:144-147`）。
- `identity` 不是优化，是必需：旧代码不处理 gzip，一旦服务端压缩就会把二进制当 HTML 解析。

### 3.2 CAS 登录流程（A）

1. `GET CAS`。
2. 若正文不含 `pwdDefaultEncryptSalt` 且最终 URL 已含 `jwxt.neuq.edu.cn`，旧实现直接认为登录态有效并返回（`index.html:2190`）。**新实现首启禁止走这条捷径。**
3. 从正文提取 `pwdDefaultEncryptSalt = "..."`、`name="execution" value="..."`、`name="lt" value="..."`；salt 与 execution 缺失即报「认证页结构异常」，lt 可空。
4. 表单字段：`username`、`password`（密文）、`lt`、`dllt=userNamePasswordLogin`、`execution`、`_eventId=submit`、`rmShown=1`、`captchaResponse=`（A，`index.html:2197`）。
5. `POST` 的 URL 就是带 `service` 参数的 CAS 地址本身，表单 `application/x-www-form-urlencoded`，UTF-8（A）。
6. 失败判定：最终 URL 含 `authserver` 或正文含 `pwdDefaultEncryptSalt` → 「账号或密码不正确」（A）。
7. 成功后的跳转链会把 `JSESSIONID`、`route` 等 Cookie 存在 jwxt 域下；是否还有 CASTGC 只影响下次免登录，旧实现不专门处理（A 对代码，C 对服务端具体 Cookie 名称）。

### 3.3 密码加密（A）

- AES-128-CBC，`key = iv = UTF-8(salt) 前 16 字节`。
- 明文 = 64 位随机串 + 密码；随机串字符集为 `ABCDEFGHJKMNPQRSTWXYZabcdefhijkmnprstwxyz2345678`（无 I/L/O/U/0/1）。
- PKCS#7 填充（长度正好 16 倍数时补满 16 字节），Base64 标准字母表。
- 兼容性风险：salt 长度不足 16 字节会直接抛错；旧实现未做长度检查。

### 3.4 重定向状态机（A）

- `followRedirects=false`，循环最多 9 次；每个 3xx 都先落 Cookie，再读 `Location`。
- `Location` 只处理以 `/` 开头的相对路径；其余按绝对 URL 使用（`Bridge.java:163-168`）。`//host/x` 或 `x/y` 这类形式会拼错，属旧实现的边界缺陷。**新实现（2a）**统一用 `HttpUrl.resolve`，根相对、路径相对、绝对地址都由标准解析处理（已有单测覆盖）。
- 301/302/303 一律降级为 `GET` 并丢弃 body；307/308 保留方法与 body（`Bridge.java:169`）。
- 9 跳用尽或 3xx 无 `Location` 时返回最后一跳的 3xx + 空 body，JS 侧再按「非 200」报错（A）。**新实现（2a）**直接抛 `TooManyRedirects` / `MissingLocation`，不把 3xx 当正常结果。
- 旧版没有跨域限制，只靠 Cookie 的 host 过滤（A）。**新实现（2a）**在发出下一跳前精确比对 host：仅 `ids.neuq.edu.cn` 与 `jwxt.neuq.edu.cn`，其余一律 `CrossHostRedirect`，不发送 Cookie，也不请求目标域。

### 3.5 Cookie（A）

- 解析 `Set-Cookie`：`name=value` + `Domain`/`Path`/`Max-Age`/`Expires`/`Secure`/`HttpOnly`；`Max-Age` 优先于 `Expires`。
- 无 `Domain` 时落到请求 host；带 `Domain` 时只接受与请求 host **完全一致**的值，`Domain=neuq.edu.cn` 这类父域直接丢弃（旧版会在 ids / jwxt 间共享，本项目没有该业务需求）。
  - 依据：旧 `CookieJar.domainMatch` 用 `host.endsWith("." + domain)`，所以 `Domain=neuq.edu.cn` 确实会同时发给 `ids.neuq.edu.cn` 与 `jwxt.neuq.edu.cn`；但旧代码没有任何一步依赖父域共享——请求分别打到两个 host，Cookie 按响应所在 host 落库，登录流程只要求各自 host 的会话有效。真机尚未验证服务端是否会下发父域 Cookie；若后续登录被证明确实依赖，应显式把该域加入允许名单，而不是恢复任意父域。
- 无 `Path` 时按请求路径取默认目录；匹配要求路径前缀且边界为 `/`。
- 空值、`null`、已过期视为删除；同名 + 同域 + 同路径先删后写。
- 不处理 `SameSite`、不处理 `Partitioned`；值原样拼接，不 URL 编码。
- 持久化：整份 JSON 进 `SecureStore("jar_v2")`，启动时加载；**不读**旧 `SecureStore("jar")`，也不迁移旧明文 `neuq_cookies`。
- 持久化失败：`saveFromResponse` 先留内存快照，写失败回滚到快照并把 `CookieStorageException` 原样上抛；`AcademicClient` 关闭当前 `Response` 并终止请求，不继续使用本次未保存的 Cookie、也不跟随重定向。
- **新实现（2a）已修掉的旧版边界**：`Max-Age=0` 与负数按删除处理（旧版把 0 当会话 Cookie）；`Max-Age` 存在时严格优先于 `Expires`；区分 host-only 与 Domain Cookie，无 Domain 的 Cookie 不发往子域；发送前按 path 长度、创建时间排序；加密存储写入失败抛出 `CookieStorageException` 而非静默忽略。单测固化在 `PersistentCookieJarTest`。

### 3.6 会话有效性（A）

- 探测：`GET homeExt.action`；判定 `status==200 && 非登录页 && 不含「请不要过快点击」 && body.length>200`。
- JS 侧缓存 5 分钟；`INITIALIZED` 之后的自动重登优先用 `SecureStore("pwd")`。
- 业务请求被重定向到登录页时，`authedReq` 会重登一次再重试原请求；仍失败则报「登录态无效」。

### 3.7 教务接口

| 数据 | 请求（A） | 关键参数 | 成功判定 |
| --- | --- | --- | --- |
| 首页 | `GET homeExt.action` | 无 | 含 `teach-week` 与 8 位以上数字；最多 3 次、间隔 900ms |
| 学期 | `GET dataQuery.action?dataType=semester` | 无 | `<option value="id">学年+季节</option>` |
| 课表 ids | `GET courseTableForStd.action` | 无 | `addInput(form,"ids","数字")`，第一个学号、第二个班级 |
| 课表 | `POST courseTableForStd!courseTable.action` | `ignoreHead=1`、`setting.kind=std`、`ids`、`startWeek=`、`project.id=1`、`semester.id` | 正文含 `TaskActivity` |
| 成绩 | `GET teach/grade/course/person!historyCourseGrade.action?projectType=` | 无 | 表格行 ≥11 个 `<td>`，第 2 列含学年 |
| 考试批次 | `GET stdExamTable.action` | 无 | `<select name="examBatch.id">` 的 option |
| 考试表 | `GET stdExamTable!examTable.action` | `examBatch.id`、`project.id=1` | 含「考试日期」「课程名称」的表格 |

- 课表的成功判定只检查正文是否含 `TaskActivity`（A）。该词在页面脚本模板里本就会出现，**空课表很可能也通过这条检查**，最终由 `parseGrid` 返回 0 条（C，需真机确认空课表页面）。新实现必须以解析出的课次数为准：HTTP/结构异常 = 失败；结构正常但 0 条 = 空课表（`INCOMPLETE`），不写空表。
- 首页解析：优先从 `id="teach-week"` 的 `h6` 块取学期名与教学周；取不到再全局匹配 `YYYY-YYYY…学期` 与 `N 教学周`；姓名与学号来自 `姓名 (8 位学号)`（A）。
- 学期匹配用「学年 + 秋/春」归一化后比较（A）。匹配不到时 `semId` 为空，后续课表请求会带空 `semester.id`（A）——新实现应直接判为核心失败。
- 周次与第 1 周：`week1 = 本周周一 - (home.week-1) * 7 天`；总周数取 `max(home.week, 课表最大周, 16)` 再夹到 `[16,26]`（A，`index.html:2540-2545`）。
- 成绩列序（A 对代码、C 对真实页面）：`[1]` 学期、`[2]` 课程代码、`[4]` 课程名、`[5]` 类别、`[7]` 学分、`[8]` 分数、`[9]` 最终分、`[10]` 绩点、`[11]` 状态；第 3、6 列被跳过。
- 考试批次选择：优先「期末 + 学年 + 季节」，其次任意「期末」，最后第一个批次；统一按 `type` 归类，`/期末/` 记为期末。
- 限流文案「请不要过快点击」在成绩与探测里都出现，旧实现只把它当失败，不自动退避（A）。

### 3.8 超时、重试与错误

- 连接 20s、读取 45s；JS 侧另有 60s 总超时（A）。两者不一致：JS 先超时后，Java 请求仍可能继续跑完，结果被丢弃。
- `Bridge.request` 用 3 线程池，多个请求可并发；`CookieJar` 方法全部 `synchronized`。
- 重试只发生在 JS：首页 3 次；`authedReq` 重登后重试 1 次。没有 5xx 重试、没有指数退避。
- 固定等待：同步流程内 `400ms / 800ms / 1500ms` 三处，用于降低触发限流的概率（A）。
- 错误语义：桥返回 `{"error": "..."}`，JS 抛 `Error`；UI 层把「网络/超时/结构异常」与「密码错误」分开提示（A）。

## 4. 新旧实现的边界（必须改变的行为）

| 旧行为 | 新行为 | 原因 |
| --- | --- | --- |
| CAS 落到 jwxt 即复用登录态（`index.html:2190`） | 首启忽略该捷径；只有 `INITIALIZED` 之后才允许静默续用 | `INITIALIZATION.md` §2.5 |
| 启动时把旧明文 `neuq_cookies` 的 jar 迁进 `SecureStore` | 首启直接清 `jar`/`jar_v2`/`pwd`，不读旧明文 | 旧凭据不得绕过首次登录 |
| `logout` 清全部 WebView Cookie | 只清 `ids`/`jwxt` 域 Cookie，不动其它站点 | `ARCHITECTURE.md` §10 |
| `clearAllLocalData` 清 WebStorage、所有 prefs、组件全清 | 新链路只清自己的 Room + DataStore + SecureStore 与三类允许接触项 | 不越界清理 |
| 同步结果写 localStorage `DB` | 只写 Room + DataStore，旧 localStorage 不读不写 | 不维护两套业务状态 |
| JS 与原生各一套超时/错误 | Kotlin 内统一超时与错误映射，桥不再参与新链路 | 单一事实源 |

## 5. 新框架接口设计

### 5.1 包落点（沿用 `ARCHITECTURE.md` §3）

```
core/network/
  AcademicClient.kt       OkHttp 封装：无自动重定向、固定头、超时、错误映射
  RedirectPolicy.kt       307/308 保方法；301/302/303 降 GET；最多 9 跳；精确 origin（HTTP:80）
  PersistentCookieJar.kt  Cookie 属性解析 + 匹配 + JSON 落盘（含 host-only 区分）
  CasCrypto.kt            AES-128-CBC + 64 位前缀 + PKCS#7
  SecureStoreCookieStorage.kt  复用旧 `SecureStore` 的 Keystore 加密，独立键 `jar_v2`
  NetworkException.kt     统一错误类别（Timeout/Connection/HttpStatus/…）
  CasLogin.kt             CAS 页面解析、表单构造、登录/探测响应分类（纯函数，不发请求）
  AuthManager.kt          登录、探测、内存会话态的门面（不写 UI 状态）
data/remote/
  HomeParser.kt  SemesterParser.kt  GridParser.kt  GradeParser.kt  ExamParser.kt
data/repository/
  AuthRepositoryImpl.kt   实现 domain AuthRepository
  AcademicRepositoryImpl.kt 实现 domain AcademicRepository（组合上面解析器）
data/local/
  InitCoordinator.kt      实现 InitRepository；状态写 DataStore
  WidgetSnapshotWriter.kt 已有，阶段 3 只补调用点
domain/model/
  InitState.kt            InitState / CoreStep / OptionalStep / InitStatus
  HomeInfo.kt  Semester.kt  StudentIds.kt  GradeRow.kt
domain/repository/
  AuthRepository.kt  AcademicRepository.kt  InitRepository.kt
domain/usecase/
  InitializeApp.kt        核心/可选的编排、状态迁移、重试
```

> `AcademicRepository` 是对 `ARCHITECTURE.md` §3 仓储清单的一处补充；若不希望新增接口，可把它并入 `InitRepository`，但那会让「初始化状态」和「教务取数」耦合，不推荐。

### 5.2 关键类型

```kotlin
enum class InitState { NOT_INITIALIZED, INCOMPLETE, INITIALIZED }
enum class CoreStep { HOME, TIMETABLE }
enum class OptionalStep { GRADES, EXAMS, WIDGET, REMINDER }

data class InitStatus(
    val state: InitState,
    val failedSteps: Set<CoreStep> = emptySet(),
    val pendingSteps: Set<OptionalStep> = emptySet(),
    val startedAt: Long? = null,
    val completedAt: Long? = null,
)

sealed interface SessionState {
    data object Valid : SessionState
    data object Expired : SessionState
    data class Unavailable(val reason: SessionUnavailableReason) : SessionState
}
enum class SessionUnavailableReason {
    NETWORK, STORAGE, RATE_LIMITED, PROTOCOL_CHANGED, UNEXPECTED_RESPONSE
}

sealed interface LoginOutcome {
    data object Success : LoginOutcome
    data class Failure(val kind: LoginFailureKind) : LoginOutcome
}
enum class LoginFailureKind {
    BAD_CREDENTIALS, CAPTCHA_REQUIRED, RATE_LIMITED, PROTOCOL_CHANGED, NETWORK, STORAGE
}
```

### 5.3 仓储契约

```kotlin
interface InitRepository {
    fun observe(): Flow<InitStatus>
    suspend fun current(): InitStatus
    suspend fun begin(at: Long)                                  // startedAt = now，state = INCOMPLETE
    suspend fun markCoreCompleted(at: Long)                     // completedAt = now，state = INITIALIZED，failedSteps 清空
    suspend fun markCoreFailed(step: CoreStep)                  // failedSteps += step，state = INCOMPLETE
    suspend fun addPending(step: OptionalStep)
    suspend fun clearPending(step: OptionalStep)
    suspend fun reset()                                          // 仅「清除数据」调用
}

interface AuthRepository {
    suspend fun login(studentId: String, password: String): LoginOutcome
    suspend fun probe(): SessionState
    fun currentSession(): SessionState
}

> 2b 只落地上述三个方法：`remember`、`logout` 与 `clearForFirstLaunch` 需要密码存储和首启清理语义，随 3b 初始化编排一起补；现在提前加空接口没有实现价值。

interface AcademicRepository {
    suspend fun home(): HomeInfo
    suspend fun semesters(): List<Semester>
    suspend fun studentIds(): StudentIds
    suspend fun timetable(semesterId: String, ids: StudentIds): List<Course>
    suspend fun grades(): List<GradeRow>
    suspend fun exams(termId: String, termName: String): List<Exam>
}
```

课表写入补一条：`TimetableRepository.replaceCore(term: Term, courses: List<Course>)`，实现里用 `RoomDatabase.withTransaction` 一次写完 `terms(active)` 与 `courses`；成绩/考试已有 `replaceTerm`，直接复用。

### 5.4 初始化编排

```kotlin
class InitializeApp(
    private val auth: AuthRepository,
    private val academic: AcademicRepository,
    private val timetable: TimetableRepository,
    private val grades: GradeRepository,
    private val exams: ExamRepository,
    private val init: InitRepository,
    private val now: () -> Long,
) {
    suspend fun loginAndSync(studentId: String, password: String, remember: Boolean): InitStatus
    suspend fun resume(): InitStatus          // 冷启动：INITIALIZED 只探测；INCOMPLETE 续跑
    suspend fun retry(step: OptionalStep): InitStatus
}
```

迁移规则（与 `INITIALIZATION.md` 一致）：

1. `loginAndSync` 先 `auth.clearForFirstLaunch()`，再 `init.begin()`；任何自动登录都不允许。
2. 核心：`home()` → 学期匹配 → `studentIds()` → `timetable()` → `replaceCore()` → `markCoreCompleted()`。任一步失败只 `markCoreFailed`，**不写空课表、不写 completedAt**。
3. 可选：`grades()`、`exams()`、快照、提醒；逐项 `addPending` / `clearPending`，不改 `state`。
4. `resume()`：`INITIALIZED` 只 `probe()`，失效且有密码才静默重登，不重跑核心；`INCOMPLETE` 先用现有会话续跑，失败再要求显式登录。

## 6. 验证清单

「验证方法」一列分两类证据：**自动化测试**证明「按旧语义实现正确」，**真机手动登录**才证明「教务现在仍这么返回」。标 C 的项在用户真机登录前保持未验证，自动化测试通过不得改写成「服务器已验证」。

| # | 能力 | 旧实现位置 | 实际行为 | 新实现方案 | 验证方法 | 风险 / 未知 |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | CAS 入口与 service | `index.html:1974` | 固定两条 http 地址 | 常量集中在 `AcademicClient`，可被测试替换 | 真机手动登录时确认入口与跳转（C） | 教务可能改 https 或换域名（C） |
| 2 | CAS 页面字段 | `index.html:2192-2195` | 正则取 salt/execution/lt | `CasLogin.parseLoginPage` 兼容属性顺序/引号/实体；缺 salt/execution 报 `PROTOCOL_CHANGED` | 2b 已用合成 HTML 覆盖正常、乱序、缺失、空 lt；真机登录确认字段仍在（C） | 页面改版、字段改名（C） |
| 3 | 密码加密 | `index.html:1931-1945` | AES-128-CBC，key=iv=salt[0,16) | `CasCrypto` 用 JCE 实现 | 固定向量单测，与旧 JS 逐字节比对（2a 已完成） | 已支持注入随机前缀；salt 不足 16 字节直接报错 |
| 4 | 登录提交 | `index.html:2197-2199` | 8 个表单字段，POST 回 CAS 地址 | `CasLogin.buildLoginForm` + `AuthManager` 经 `AcademicClient.postForm` 提交 | 2b 已用 MockWebServer 断言 method、8 个字段与密文；真实提交待真机（C） | 出现验证码则纯原生不可用（C） |
| 5 | 失败识别 | `index.html:2065-2069` | URL 含 authserver 或含 salt | `CasLogin.classifyLogin` 先判限流/验证码，再判登录页；成功要求最终落在 EAMS 根且非登录页、非空正文 | 2b 已覆盖成功、凭据错、验证码、限流、协议变化、空白落点 | 若失败页既无 salt 也不跳 authserver 会判协议变化，不猜成密码错 |
| 6 | 重定向 | `Bridge.java:138-171` | 9 跳；301/302/303 降 GET；307/308 保留 | `RedirectPolicy` + OkHttp 手动链 | 2a 已实现：MockWebServer 覆盖 5 种状态码、根/路径相对、9 跳、无 Location、跨域；origin 单测覆盖端口/scheme/降级 | 旧实现只处理 `/` 开头相对地址，新实现全量解析（行为更正确） |
| 7 | Cookie 保存/匹配 | `CookieJar.java:49-134` | Domain/Path/Expires/Secure/HttpOnly；Max-Age 优先 | `PersistentCookieJar` 自建实现，Domain 只接受与请求 host 一致 | 2a 已实现：单测覆盖域/路径/过期/删除/Secure/host-only/排序/父域丢弃/跨主机不泄漏 | SameSite、Partitioned 未处理（C） |
| 8 | Cookie 持久化 | `Bridge.java:205-222` | JSON 进 `SecureStore("jar")` | 独立键 `jar_v2`，不读旧 jar | 2a 已用内存存储测重启恢复、旧格式不读取；真机重启待 3c 后 | Keystore 在 JVM 不可用，故以接口注入测试 |
| 9 | 会话探测 | `index.html:2089-2097` | 200 + 非登录页 + 无「过快」+ >200 字节 | `AuthManager.probe()` 映射 `SessionState` | 2b 已覆盖有效、过期、限流、短正文与网络异常；真机响应待验证（C） | 200 但正文过短判 `UNEXPECTED_RESPONSE`，不判过期；是否误伤需真机确认（C） |
| 10 | 静默重登 | `index.html:2145-2179` | 5 分钟缓存；重试原请求一次 | 只在 `INITIALIZED` 后启用 | 单测用假 Auth + 单测状态机 | 首启误用会违反显式登录（必须用测试锁死） |
| 11 | 首页解析 | `index.html:2203-2223` | 3 次重试；`teach-week` 块优先 | `HomeParser` 纯函数 | 手工构造样本单测（3a）+ 真机登录后对拍（C） | 解析为空时旧实现会兜底旧数据，新库没有兜底 → 必须判核心失败（C） |
| 12 | 学期列表 | `index.html:2231-2247` | option 过滤学年+春秋 | `SemesterParser` + 归一化匹配 | 手工构造样本单测（3a） | 匹配失败导致空 semId（C） |
| 13 | 课表 ids | `index.html:2522-2527` | `addInput(form,"ids",...)` 前两个 | `StudentIds` 解析 | 手工构造样本单测（3a） | 页面表单结构变化（C） |
| 14 | 课表请求 | `index.html:2528-2530` | 7 个参数；成功判据仅为正文含 `TaskActivity` | `AcademicClient.postForm` | MockWebServer 单测（2a/3a）+ 真机（3c 后） | 该判据对空课表偏弱，新实现以解析条数为准（C） |
| 15 | 课表解析 | `parse.js:84-162` | TaskActivity + title 校正 | `GridParser` 迁移同一套规则 | 手工构造样本 + 旧 JS 输出对拍（3a）；真机后再用真实页面复验（C） | 正则脆弱，换版即失效（C） |
| 16 | 周次与 week1 | `index.html:2540-2545` | `week1 = 本周周一 -(week-1)*7`；总周数夹 16–26 | `Term.week1` 计算放 domain | 单测固定日期 | 跨年/时区边界 |
| 17 | 成绩 | `index.html:2284-2299` | 11 列起收；列序固定 | `GradeParser` → `GradeRow` → `replaceTerm` | 手工构造样本单测（3a） + 真机比对旧版页面 | 列序、最终分列含义（C） |
| 18 | 考试 | `index.html:3422-3436` | 批次优先期末+学年+季节 | `ExamParser` | 手工构造样本单测（3a） | 批次命名变化（C） |
| 19 | 限流 | `index.html:2286,2093` | 文案「请不要过快点击」 | 映射 `RATE_LIMITED`，指数退避 | 真机连续触发 | 阈值未知（C） |
| 20 | 超时 | `Bridge.java:141-142` | 20s/45s，JS 60s | 20s/45s/60s（2a 已实现） | 2a 已用短超时客户端单测 `Timeout`；弱网表现待真机 | 与旧值一致，但真机弱网仍需观察 |
| 21 | 错误映射 | `index.html:1962-1968` | `{"error": ...}` → JS Error | `sealed` 结果类型，不抛裸字符串 | 单测各分支 | 用户文案要与旧版一致，避免「更新后不会用」 |
| 22 | 首启清旧凭据 | `Bridge.java:205-218` | 旧版会迁移明文 jar | `clearForFirstLaunch()` 删除 `jar`/`jar_v2`/`pwd` | 真机覆盖安装：确认不自动登录 | 若 SecureStore 读取抛错要吞掉并继续 |
| 23 | 退出登录 | `Bridge.java:245-257` | 清全部 WebView Cookie | 定向清 `ids`/`jwxt` | 真机 + 单测断言其它域 Cookie 保留 | WebView 与新客户端 Cookie 是否共享需确认（C） |
| 24 | 明文流量 | `network_security_config.xml` | 仅两域 + 回环 | 不变；新客户端不得放开 base-config | 真机访问非白名单 http 域名应失败 | OkHttp 是否遵循该配置需实测（通常遵循） |

## 7. 风险清单

| 风险 | 等级 | 影响 | 对策 |
| --- | --- | --- | --- |
| 教务页面结构/字段变化 | 高 | 登录或解析直接失败 | 解析器全部「缺字段即失败」而不是静默给空；真实结构等新版登录界面完成后由用户真机手动登录确认 |
| 首启误用静默登录 | 高 | 违反「首次显式登录」，旧凭据可能绕过 | 用状态机单测锁死：`NOT_INITIALIZED/INCOMPLETE` 下 `resume()` 不得调用 saved password |
| 0 门课被当成成功 | 高 | 写入空课表，用户看到空白且状态 `INITIALIZED` | 解析 0 条 → `INCOMPLETE`；核心写入要求 `courses.isNotEmpty()` |
| 学期匹配失败导致空 semId | 中 | 课表请求参数为空，结果不可预测 | 匹配失败直接 `markCoreFailed(TIMETABLE)` |
| 成绩列序误读 | 中 | GPA 全部算错，且难发现 | 入库前校验「学分可解析、分数非空」；真机与旧版逐行比对 |
| Keystore 无法在 JVM 测 | 中 | Cookie/密码持久化没有自动化覆盖 | SecureStore 抽象成接口，JVM 用内存实现；真机做一次冒烟 |
| OkHttp 引入 cleartext 限制 | 中 | 请求被平台拦截，表现为 `CLEARTEXT not permitted` | 保持现有 network-security-config；第二轮首日验证一次 GET |
| 重定向跨域 | 中 | Cookie 泄露或跳转到非教务页面 | 2a 已实现：`RedirectPolicy` 精确匹配 `ids.neuq.edu.cn` / `jwxt.neuq.edu.cn`，跨域即失败且不发 Cookie |
| 请求日志泄密 | 高 | 密码密文、Cookie、ticket 入日志 | 日志只记 method/host/path/状态/耗时；禁止 body 与 header 值 |
| 事务中途被杀 | 中 | 学期写入但课程未写入 | 单事务 + 先库后标记；`INCOMPLETE` 续跑覆盖写 |
| 并发同步 | 中 | 重复写库、Cookie 竞态 | 同步入口互斥（Mutex），UI 只触发不直接并发 |
| 时间/时区 | 低 | week1 偏差一周 | 用 `java.time.LocalDate`，固定 Asia/Shanghai，单测跨年 |
| 与旧 H5 并存 | 中 | 两套数据被误认为同一份 | 文档与设置页明确「原生数据在 Room，旧版在 localStorage」；不互相读写 |

## 8. 建议实施顺序（第二至第五轮）

| 轮次 | 内容 | 退出条件 |
| --- | --- | --- |
| 2a | 网络底座：`AcademicClient`、`RedirectPolicy`、`PersistentCookieJar`、`CasCrypto`、`SecureStoreCookieStorage` | **已完成**：MockWebServer 覆盖重定向/Cookie/超时/跨域；Crypto 与旧 JS 向量逐字节一致；Debug 构建通过 |
| 2b | 认证：`CasLogin`、`AuthManager`、`AuthRepositoryImpl` | **已完成**：解析/提交/六类失败；`homeExt.action` 探测三态；MockWebServer 覆盖成功、密码错、验证码、限流、结构变化、网络、Cookie 保存失败；当时未实现首启清理与静默重登，首启清理已在 3c 修正补齐 |
| 3a | 解析器：`HomeParser`、`SemesterParser`、`GridParser`、`GradeParser`、`ExamParser` | **已完成**：五个纯函数解析器与四个中间模型；合成 HTML 单测覆盖正常、空列表、缺字段、限流、登录页与异常结构；所有 HTML 入口统一登录页检测；`GridParser` / `ExamParser` 用 Node 执行旧版 `parse.js` 对拍；未发起真实教务请求 |
| 3b | 原生登录 UI：`feature/auth/LoginScreen`、`LoginViewModel`、`LoginUiState`，`ShellActivity` 接入 | **已完成**：输入校验、密码显隐、加载防重复、六类中文失败提示与独立意外异常提示；不持久化密码 |
| 3c | 首轮初始化与课表主线：`InitRepositoryImpl`、`BootstrapViewModel`、`InitScreen`、`TimetableScreen` | **已完成**：核心链（home / 学期 / 课表）单事务写 Room，失败分类不覆盖旧数据；冷启动读 Room、手动刷新、防并发；七天纵向课表主页与根状态闸门；修正停课标记持久化，补齐首次认证一次性清理；全量 278 条通过 |
| 4 | 接入 UI 闸门与可选重试；Debug 真机走一次真实登录 | 真实账号完成核心同步；成绩失败仍能进主界面；杀进程重启不重复登录 |

每轮结束统一跑：`node --test tools/test/*.test.js`、`bash tools/check-structure.sh`、`ARCH_STRICT=1 bash tools/arch-check.sh`、`:app:assembleDebug`，并记录未完成项。

## 9. 实施状态与未验证边界

- **2a 已实施**：新增 `core/network` 五个文件与四个测试类；未改业务代码、数据库、Manifest、构建配置（仅加 OkHttp 依赖，并把 `SecureStore` 的对外方法改为 public 以便复用）。
- **2b 已实施**：新增 `core/network/CasLogin.kt`（纯解析/表单/分类）、`core/network/AuthManager.kt`（登录与探测门面）、`domain/model/AuthResult.kt`、`domain/repository/AuthRepository.kt`、`data/repository/AuthRepositoryImpl.kt`，并在 `AppGraph` 中装配 `authRepository`（懒加载，不触发网络）。`CasLoginTest` 20 条、`AuthManagerTest` 13 条，覆盖字段解析、HTML 实体单次解码、表单、成功/已有会话/密码错/验证码/限流/协议变化/网络/存储失败、会话三态（含 403 区分）、认证跳转 Cookie 与日志脱敏。
- 2b 未实现：密码记忆、静默重登、初始化状态机、登录 UI；这些明确留给 3b 及后续轮次。首启清理已由 3c 修正补齐。
- **3a 已实施**：新增 `data/remote` 的 `AcademicParseException.kt`、`HtmlText.kt`、五个解析器，以及 `domain/model/{HomeInfo,Semester,StudentIds,GradeRow}.kt`。所有接收 HTML 的入口（`HomeParser.parse`、`SemesterParser.parse`、`GridParser.parse`、`GridParser.parseStudentIds`、`GradeParser.parse`、`ExamParser.parseTable`、`ExamParser.parseBatches`）在解析前统一经 `HtmlText.rejectLoginPage` 抛 `LOGIN_PAGE`，不把 CAS 登录页当成空课表、空成绩或空考试。新增 6 个测试类共 56 条：`HomeParserTest` 7、`SemesterParserTest` 9、`GridParserTest` 14、`GradeParserTest` 10、`ExamParserTest` 14、`ParserParityTest` 2；其中对拍测试实际启动 Node，用 `android/assets/js/parse.js` 的 `parseGrid` / `parseExamTable` 比较同输入输出。全量 JVM 232 条通过（24 个测试类，0 失败 0 跳过）。
- 3a 未做：空教室 `RoomParser`、`AcademicRepository`、初始化编排、真实教务样本对拍；`GridParser` 保留每条 `TaskActivity`，不按 `name|code` 合并；`ExamParser` 的批次选择是纯函数，不发起请求。
- 3a 仍未验证：真实教务首页、课表、成绩列序、考试批次与页面结构；只证明合成样本与旧 JS 语义一致。
- 3a 未发起真实教务请求，未使用真实账号、密码或 Cookie；未发起真实 CAS 请求，未在设备上登录。
- **3b 已实施**：新增 `feature/auth` 的 `LoginScreen.kt`、`LoginViewModel.kt`、`LoginUiState.kt`，`ShellActivity` 启动后直接进入原生登录页；ViewModel 只依赖 `AuthRepository` 与 `SettingsRepository`，经 `AppGraph.authRepository` 调用 `AuthRepository.login()`，网络线程切换仍在 `AuthRepositoryImpl`。界面提供学号 / 密码、密码显隐、回车提交、空值校验、加载禁用与重复提交保护；`LoginFailureKind` 六类分别显示中文提示，成功后清空密码并显示“登录成功”，不伪造课表 / 成绩 / 考试已同步；仓储契约之外的意外异常显示独立通用提示，不伪装成网络错误。新增 `LoginViewModelTest` 14 条；全量 JVM 246 条通过（25 个测试类，0 失败 0 跳过）。浅色 / 深色预览使用同一 `NeuqTheme` 与设计令牌。
- 3b 未实现（当时）：`InitRepository` / `InitCoordinator` / 初始化状态机、课表成绩考试同步、静默重登、密码持久化、退出登录与主界面切换；这些在原计划中留给后续轮次。
- **3c 已实施**：新增 `domain/model/InitState.kt`、`domain/repository/InitRepository.kt`、`data/repository/InitRepositoryImpl.kt`、`feature/init/{BootstrapViewModel,InitScreen}.kt`；`InitRepositoryImpl` 在 `AuthManager.probe()` 为 `Valid` 后依次 GET `homeExt.action`、学期列表、课表表单，POST 课表；课程非空才在 `AppDatabase.replaceActiveTerm` 单事务内 upsert 学期、清 active、激活新学期并覆盖课程，成功后写 `init.completedAt` / `init.state=INITIALIZED` / `sync.lastAt` / `week.selected`。失败分类为 `SESSION_EXPIRED` / `NETWORK` / `STORAGE` / `RATE_LIMITED` / `PROTOCOL_CHANGED` / `EMPTY_TIMETABLE` / `DATABASE`，失败不写库、不覆盖旧课表。`InitRepository.state` 由 `SettingsStore` 标记与 Room active term + courses 复算；`BootstrapViewModel` 管理 SPLASH / LOGIN / INITIALIZE / TIMETABLE，`TimetableViewModel` 冷启动只读 Room，手动刷新失败保留快照，`TimetableScreen` 为七天纵向卡片。
- 3c 新增测试：`InitRepositoryTest` 10 条、`BootstrapViewModelTest` 7 条，`TimetableViewModelTest` 11 条，`LoginViewModelTest` 增加 `Reset` 1 条，`AppDatabaseTest` 6 条，`FirstAuthCleanupTest` 7 条；全量 JVM 278 条通过（28 个测试类，0 失败 0 跳过）。本轮修正新增停课标记往返、部分 / 全部周次停课、v2→v3 迁移与首次认证清理用例。
- 3c 未实现：成绩 / 考试同步、空教室、提醒、Widget 完整接入、记住密码、自动重登、学期切换和完整设置迁移；首次安装旧凭据清理已在本轮修正实现。
- 3c 未做真实教务请求前，不能声称已验证 `homeExt.action` / 学期列表 / 课表页面的真实现行结构；只证明合成样本与旧 JS 语义一致。
- 自动化测试证明「按旧语义实现正确」，不证明「教务现在仍这么返回」；真实结构等用户真机登录确认后再核对。
- 不把抓包/HAR 作为开发前置，也未创建 `tools/parity/fixtures/`；后续需要真实页面时，以用户真机登录结果为准。
