import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

/**
 * 发布签名配置：**不把口令写进仓库**。
 *
 * 优先级：`keystore.properties`（已被 .gitignore 忽略）→ 环境变量（给 CI 传 secret 用）。
 * 两者都没有、或指向的 keystore 不存在时，不创建 signingConfig，
 * `assembleRelease` 会产出未签名的 `app-release-unsigned.apk` ——
 * 这样贡献者和 CI 也能构建 release 验证混淆，而不需要私钥。
 */
val signingPropsFile = rootProject.file("keystore.properties")
val signingProps = Properties().apply {
    signingPropsFile.takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

fun secret(prop: String, env: String): String? =
    (signingProps.getProperty(prop) ?: System.getenv(env))?.trim()?.takeIf { it.isNotEmpty() }

val releaseStoreFile = secret("storeFile", "TSUKIYO_STORE_FILE")?.let { rootProject.file(it) }
val releaseStorePassword = secret("storePassword", "TSUKIYO_STORE_PASSWORD")
val releaseKeyAlias = secret("keyAlias", "TSUKIYO_KEY_ALIAS")
val releaseKeyPassword = secret("keyPassword", "TSUKIYO_KEY_PASSWORD")

val hasReleaseSigning = releaseStoreFile?.exists() == true &&
        releaseStorePassword != null &&
        releaseKeyAlias != null &&
        releaseKeyPassword != null

// 配置文件在、但填得不完整时别静默降级：明确告诉用户 release 会不带签名
if (signingPropsFile.exists() && !hasReleaseSigning) {
    logger.warn(
        "keystore.properties 已存在，但配置不完整（storeFile 指向的文件不存在，或口令/别名留空）；" +
                "本次 assembleRelease 将产出未签名的 app-release-unsigned.apk"
    )
}

android {
    namespace = "io.github.zyakusen.tsukiyo"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.zyakusen.tsukiyo"
        minSdk = 24
        targetSdk = 36
        versionCode = 13
        versionName = "1.5.0"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // 没有签名配置时保持 null，AGP 会产出 unsigned 包而不是报错
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.common)
    implementation(libs.androidx.work.runtime.ktx)
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation(libs.retrofit)
    implementation(libs.retrofit.gson)
    implementation(libs.okhttp)
    implementation(libs.okhttp.logging)
    implementation(libs.gson)
    implementation(libs.coil.compose)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.jaudiotagger)
    testImplementation(libs.junit)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
