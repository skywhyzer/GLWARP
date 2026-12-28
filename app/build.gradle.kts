import java.io.File
import java.util.Properties
import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputDirectory
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction

abstract class BundleInstallScriptAssetTask : DefaultTask() {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val scriptFile: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copyScript() {
        val src = scriptFile.get().asFile
        val dst = File(outputDir.get().asFile, "install-awg31.sh")
        dst.parentFile.mkdirs()
        src.copyTo(dst, overwrite = true)
    }
}

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}
val hasReleaseKeystore = keystorePropertiesFile.exists()
val appVersionName = "0.0.1"
val buildUniversalApk = providers.gradleProperty("universalApk").orNull.equals("true", ignoreCase = true)

android {
    namespace = "com.glwarp.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.glwarp.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = appVersionName
        if (!buildUniversalApk) {
            ndk {
                abiFilters += listOf("arm64-v8a", "armeabi-v7a")
            }
        }
    }

    signingConfigs {
        create("release") {
            if (hasReleaseKeystore) {
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile"))
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
            enableV1Signing = true
            enableV2Signing = true
            enableV3Signing = true
        }
    }

    buildTypes {
        release {
            if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        aidl = true
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
            excludes += "/META-INF/*.kotlin_module"
            excludes += "/META-INF/*.version"
            excludes += "/META-INF/native-image/**"
            excludes += "DebugProbesKt.bin"
        }
    }
}

androidComponents {
    onVariants { variant ->
        val taskProvider = tasks.register<BundleInstallScriptAssetTask>(
            "bundleInstallScriptAsset${variant.name.replaceFirstChar { it.uppercase() }}"
        ) {
            scriptFile.set(rootProject.file("scripts/install-awg31.sh"))
        }
        variant.sources.assets?.addGeneratedSourceDirectory(
            taskProvider,
            BundleInstallScriptAssetTask::outputDir
        )
    }
}

tasks.configureEach {
    if (name == "assembleRelease") {
        doLast {
            val outputDir = layout.buildDirectory.dir("outputs/apk/release").get().asFile
            val builtApk = File(outputDir, "app-release.apk")
            if (builtApk.isFile) {
                val targetName = if (buildUniversalApk) {
                    "GLWARP-v$appVersionName-universal.apk"
                } else {
                    "GLWARP v$appVersionName.apk"
                }
                builtApk.copyTo(
                    File(outputDir, targetName),
                    overwrite = true
                )
            }
        }
    }
}

configurations.all {
    resolutionStrategy {
        force("androidx.core:core:1.15.0", "androidx.core:core-ktx:1.15.0")
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.activity:activity-compose:1.10.0")

    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation(project(":tunnel"))
    implementation("com.squareup.okhttp3:okhttp:5.3.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    implementation("com.github.mwiede:jsch:2.28.9")

    debugImplementation("androidx.compose.ui:ui-tooling")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
}
