import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    /* Kotlin 2.0 起 Compose 编译器随 Kotlin 版本走，不再单独指定 compilerExtensionVersion */
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.neuq.tt"
    compileSdk = 35
    buildToolsVersion = "34.0.0"

    defaultConfig {
        applicationId = "com.neuq.tt"
        minSdk = 31
        targetSdk = 35

        /* 更新通道的配置从构建脚本注入，Java 与 JS 都不再各写一份：
           换镜像、换仓库只改这里（或 -PupdateMirrors=... / -PupdateRepo=...）。 */
        val mirrors = (project.findProperty("updateMirrors") as String?)
            ?: "https://gh-proxy.com/,https://gh-proxy.org/,https://ghfast.top/"
        val repo = (project.findProperty("updateRepo") as String?)
            ?: "WanderSu/neuq-timetable"
        buildConfigField("String", "UPDATE_MIRRORS", "\"$mirrors\"")
        buildConfigField("String", "UPDATE_REPO", "\"$repo\"")
    }

    buildFeatures {
        /* AGP 8 默认关掉 BuildConfig，这里显式打开供上面的字段使用 */
        buildConfig = true
        /* 阶段 1：Compose 骨架，旧 WebView 页面仍由 assets 提供，两条路并存 */
        compose = true
    }

    /* 签名库不进仓库：路径/口令都从环境变量读，缺省指向仓库根的 buildenv（沿用 build.sh 的习惯） */
    signingConfigs {
        create("release") {
            /* KS_PATH 由 CI 注入绝对路径；本机默认值按「仓库根/buildenv」解析——
               file() 是相对 app 模块目录的，所以要走 rootProject 再退一级。 */
            val fromEnv = System.getenv("KS_PATH")
            val ks = if (!fromEnv.isNullOrBlank()) {
                file(fromEnv)
            } else {
                rootProject.file("../buildenv/keystore/debug.jks")
            }
            storeFile = ks
            storePassword = System.getenv("KS_PASS") ?: "neuq123"
            keyAlias = System.getenv("KS_ALIAS") ?: "neuq"
            keyPassword = System.getenv("KS_PASS") ?: "neuq123"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            signingConfig = signingConfigs.getByName("release")
        }
    }

    /* 源码保持原目录不动：java/ res/ assets/ AndroidManifest.xml 都在 android/ 下 */
    sourceSets["main"].manifest.srcFile("../AndroidManifest.xml")
    sourceSets["main"].java.srcDirs("../java")
    sourceSets["main"].res.srcDirs("../res")
    sourceSets["main"].assets.srcDirs("../assets")

    lint {
        baseline = file("lint-baseline.xml")
        abortOnError = true
        checkReleaseBuilds = false
    }

    /* 单测里 android.* 只返回默认值，不抛 "Stub!"。
       没有它的话，任何走到 Log.i / SharedPreferences 的代码路径都会在测试里炸，
       而我们要测的恰恰是这些异常分支有没有被兜住。 */
    testOptions {
        unitTests.isReturnDefaultValues = true
        /* Room 的建库 / 迁移测试要真的读 android.database，需要 Robolectric 提供资源与运行时 */
        unitTests.isIncludeAndroidResources = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
}

/* 与 compileOptions 对齐：Kotlin 2.0 不再从 java.toolchain 推断 jvmTarget */
kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_1_8)
    }
}

dependencies {
    /* 阶段 1 骨架：Compose + Material3 + Navigation + Room + DataStore。
       旧 WebView 链路不依赖这些库，仍然是零第三方运行时依赖的 Java 壳。 */
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.runtime)
    /* 底部导航用 material-icons-core 里的默认图标；material3 只保证编译期可见，这里显式声明版本由 BOM 管 */
    implementation("androidx.compose.material:material-icons-core")
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    /* 阶段 3 网络底座：手动重定向 + 自建 CookieJar，仅这一层依赖 OkHttp */
    implementation(libs.okhttp)

    debugImplementation(libs.androidx.compose.ui.tooling)

    testImplementation(libs.junit)
    testImplementation(libs.truth)
    testImplementation(libs.kotlinx.coroutines.test)
    /* 仅测试：假教务服务器；不进正式 APK */
    testImplementation(libs.okhttp.mockwebserver)
    /* Room 建库 / 迁移在 JVM 上跑：Robolectric 提供 android.database 实现 */
    testImplementation("org.robolectric:robolectric:4.13")
    testImplementation("androidx.test:core:1.6.1")
    /* Android 的 org.json 在单测里是 stub，换真实实现才能跑 JSON 相关用例 */
    testImplementation("org.json:json:20240303")
}
