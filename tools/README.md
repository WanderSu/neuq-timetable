# tools

构建脚本（`android/build.sh`）依赖的第三方工具放在这里。

## ecj.jar

- 组件：Eclipse Compiler for Java (ECJ)，`org.eclipse.jdt.core.compiler.batch`
- 版本：`3.26.0.v20210609-0549`（Build-Jdk-Spec 11，Manifest 内 `Bundle-Vendor: Eclipse.org`）
- 来源：<https://www.eclipse.org/jdt/>（Eclipse JDT 官方发行）
- 许可：Eclipse Public License 2.0（<https://www.eclipse.org/legal/epl-2.0/>），**不受本项目 MIT 许可覆盖**
- 用途：`build.sh` 编译 `android/java` 源码时调用，不进入 APK

替换版本时请同步更新本文件中的版本号与许可信息。
