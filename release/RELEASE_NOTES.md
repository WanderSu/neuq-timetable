## 东秦课表 v5.6-security（候选版）

> **这是安全整改候选版，不是「安全整改完成」版。** 代码整改、资源校验与 APK 构建已完成；真实 Android 设备上的 Keystore、Autofill/Bitwarden、launcher 组件与备份恢复验证**尚未进行**。

- versionCode 33 / versionName 5.6-security
- minSdk 21 · targetSdk 33 · compileSdk 35
- 包名 `com.neuq.tt`
- APK 大小 171,393 字节，MD5 `49285524fe1a25252f74688259cfe007`

### 本次整改

**P0 · 口令与 Cookie 不再明文落盘**
- 撤销 H5 侧 `localStorage('neuq_pwd')` 与 `DB.pwd` 三处明文持久化，改为登录成功后经原生桥写入 Android Keystore（RSA 包裹随机 AES-128 会话密钥，AES-GCM 密文落盘）；加密失败返回 false，不降级写明文。
- 启动时迁移旧明文口令与旧 `neuq_cookies` jar，迁移后删除明文键。
- 新增 `CookieJar`：保留 Domain / Path / Expires / Secure / HttpOnly，按 host、path、HTTPS 过滤，支持 `Max-Age` 与 GMT `Expires`；HttpOnly Cookie 不写回 WebView。
- `logout` / `clearAllLocalData` 清理 WebView Cookie 与旧明文键。

**P0 · 备份暴露面收紧**
- 新增 `backup_rules.xml`（API 23–30）与 `data_extraction_rules.xml`（API 31+），排除 `neuq_cookies`、`neuq_secure`、`neuq_reminders`、`neuq_widget_log` 以及 WebView Cookie 数据库；云备份设 `disableIfNoEncryptionCapabilities`。
- 保留正常课表的备份能力，未用「关闭 allowBackup」一刀切。

**P1 · 分级清理**
- 清理动作区分「退出登录 / 清数据 / 清缓存」，一并取消提醒、清理桌面组件、Cookie 与配置。

### 已知待办

- 迁移路径存在原子性问题：`migrateLegacySecrets` 与 `Bridge.loadJar` 未检查加密写入返回值，加密失败时仍会删除明文。
- 旧机型（API 21/22）Keystore 生成与解密未在真机验证。

完整审计内容见仓库 [`SECURITY_FIX_REPORT.md`](https://github.com/WanderSu/neuq-timetable/blob/main/SECURITY_FIX_REPORT.md)。
