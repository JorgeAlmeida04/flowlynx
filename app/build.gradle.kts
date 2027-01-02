import com.android.build.api.instrumentation.FramesComputationMode
import com.android.build.api.instrumentation.InstrumentationScope
import com.android.build.api.instrumentation.AsmClassVisitorFactory
import com.android.build.api.instrumentation.InstrumentationParameters
import com.android.build.api.instrumentation.ClassContext
import com.android.build.api.instrumentation.ClassData
import com.flowlynx.build.StripGeckoDebugLogs
import org.objectweb.asm.ClassVisitor
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.isFile) {
        file.inputStream().use { load(it) }
    }
}

fun signingProp(envName: String, propName: String): String? =
    System.getenv(envName)?.takeIf { it.isNotBlank() }
        ?: localProperties.getProperty(propName)?.takeIf { it.isNotBlank() }

val releaseKeystorePath = signingProp("FLOWLYNX_KEYSTORE_PATH", "flowlynx.keystore.path")
val releaseKeystorePassword = signingProp("FLOWLYNX_KEYSTORE_PASSWORD", "flowlynx.keystore.password")
val releaseKeyAlias = signingProp("FLOWLYNX_KEY_ALIAS", "flowlynx.key.alias")
val releaseKeyPassword = signingProp("FLOWLYNX_KEY_PASSWORD", "flowlynx.key.password")
val hasReleaseSigning = !releaseKeystorePath.isNullOrBlank() &&
    !releaseKeystorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank()

val enableDirectApkUpdater = (findProperty("flowlynx.enableDirectApkUpdater") as? String)
    ?.toBooleanStrictOrNull() ?: true

abstract class GeckoDebugLogFactory : AsmClassVisitorFactory<InstrumentationParameters.None> {
    override fun isInstrumentable(classData: ClassData) = StripGeckoDebugLogs.targets(classData.className)
    override fun createClassVisitor(classContext: ClassContext, nextClassVisitor: ClassVisitor): ClassVisitor =
        StripGeckoDebugLogs.visitor(nextClassVisitor)
}

androidComponents {
    onVariants(selector().all()) { variant ->
        variant.instrumentation.transformClassesWith(
            GeckoDebugLogFactory::class.java, InstrumentationScope.ALL,
        ) {}
        variant.instrumentation.setAsmFramesComputationMode(FramesComputationMode.COPY_FRAMES)
    }
}

val releaseArm64ApkName = if (hasReleaseSigning) {
    "app-arm64-v8a-release.apk"
} else {
    "app-arm64-v8a-release-unsigned.apk"
}

val verifyPackagedGeckoLogs = tasks.register<Exec>("verifyPackagedGeckoLogs") {
    group = "verification"
    description = "Verify packaged Gecko dependency classes emit no Android verbose/debug logs."
    dependsOn("assembleDebug", "assembleRelease")
    commandLine(
        "python3", rootProject.file("buildSrc/verify_packaged_gecko_logs.py").absolutePath,
        "--sdk", androidComponents.sdkComponents.sdkDirectory.get().asFile.absolutePath,
        "--output", layout.buildDirectory.file("reports/gecko-logging.json").get().asFile.absolutePath,
        layout.buildDirectory.file("outputs/apk/debug/app-arm64-v8a-debug.apk").get().asFile.absolutePath,
        layout.buildDirectory.file("outputs/apk/release/$releaseArm64ApkName").get().asFile.absolutePath,
    )
}
tasks.named("check") { dependsOn(verifyPackagedGeckoLogs) }

android {
    namespace = "com.flowlynx"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.flowlynx.browser"
        minSdk = 30
        targetSdk = 36
        versionCode = 10
        versionName = "1.5.4"

        buildConfigField("boolean", "ENABLE_DIRECT_APK_UPDATER", enableDirectApkUpdater.toString())
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseKeystorePath!!)
                storePassword = releaseKeystorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
        create("benchmark") {
            initWith(buildTypes.getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
            isDebuggable = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += setOf(
                "DebugProbesKt.bin",
                "META-INF/*.kotlin_module",
                "play-services-*.properties",
            )
        }
    }
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }
    sourceSets.getByName("androidTest").resources.directories.add("src/test/resources")
}

dependencies {
    if (enableDirectApkUpdater) {
        implementation(project(":direct-updater"))
    }
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.window)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.google.material)
    implementation(libs.mozilla.geckoview)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)
    ksp(libs.androidx.room.compiler)
    testImplementation(libs.junit)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
