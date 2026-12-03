plugins { id("com.android.application") }

android {
    namespace = "com.neuq.tt"
    compileSdk = 35
    buildToolsVersion = "34.0.0"

    defaultConfig {
        applicationId = "com.neuq.tt"
        minSdk = 21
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
    }

    /* 签名库不进仓库：路径/口令都从环境变量读，缺省指向仓库根的 buildenv（沿用 build.sh 的习惯） */
    signingConfigs {
        create("release") {
            val ks = System.getenv("KS_PATH") ?: "../buildenv/keystore/debug.jks"
            storeFile = file(ks)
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
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("com.google.truth:truth:1.1.5")
    /* Android 的 org.json 在单测里是 stub，换真实实现才能跑 JSON 相关用例 */
    testImplementation("org.json:json:20240303")
}
