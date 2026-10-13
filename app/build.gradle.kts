import com.android.build.api.artifact.SingleArtifact
import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Upload credentials stay outside the repository and are optional for ordinary source CI.
fun uploadSetting(name: String): String? = providers.gradleProperty(name)
    .orElse(providers.environmentVariable(name)).orNull?.takeIf { it.isNotBlank() }

val uploadStorePath = uploadSetting("QG_UPLOAD_STORE_FILE")
val uploadStorePassword = uploadSetting("QG_UPLOAD_STORE_PASSWORD")
val uploadKeyAlias = uploadSetting("QG_UPLOAD_KEY_ALIAS")
val uploadKeyPassword = uploadSetting("QG_UPLOAD_KEY_PASSWORD")
val externalUploadStore: File? = uploadStorePath?.let { path ->
    try {
        val candidate = File(path)
        val canonical = candidate.canonicalFile
        canonical.takeIf {
            candidate.isAbsolute && !it.toPath().startsWith(rootProject.projectDir.canonicalFile.toPath()) &&
                !it.name.equals("debug.keystore", ignoreCase = true)
        }
    } catch (_: Exception) { null }
}
val uploadSigningReady = externalUploadStore?.let { it.isFile && it.canRead() } == true &&
    uploadStorePassword != null && uploadKeyPassword != null && uploadKeyAlias != null &&
    !uploadKeyAlias.equals("androiddebugkey", ignoreCase = true)

val verifyUploadSigning = tasks.register("verifyUploadSigning") {
    group = "verification"
    description = "Requires a private external upload key before internal or release packaging."
    doLast {
        if (!uploadSigningReady) {
            throw GradleException("Upload signing is not configured safely. Set all QG_UPLOAD_* properties or environment variables using a readable upload keystore outside the repository. Debug signing is not allowed.")
        }
    }
}

android {
    namespace = "com.qurangarden.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.ajilika.qurangarden"
        minSdk = 26
        targetSdk = 36
        versionCode = 3
        versionName = "0.2.0-release-preparation"
        buildConfigField("boolean", "IS_INTERNAL_PREVIEW", "false")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        javaCompileOptions {
            annotationProcessorOptions {
                arguments["room.schemaLocation"] = file("schemas").absolutePath
            }
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    // Both languages must remain available for the offline in-app language switch.
    bundle { language { enableSplit = false } }
    testOptions { unitTests.isIncludeAndroidResources = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    signingConfigs {
        if (uploadSigningReady) {
            create("upload") {
                storeFile = externalUploadStore
                storePassword = uploadStorePassword
                keyAlias = uploadKeyAlias
                keyPassword = uploadKeyPassword
            }
        }
    }
    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (uploadSigningReady) signingConfig = signingConfigs.getByName("upload")
        }
        create("internal") {
            initWith(getByName("release"))
            isDebuggable = false
            // Source evidence is recorded by SHA256; this workspace's local Git HEAD is stale.
            vcsInfo { include = false }
            versionNameSuffix = "-internal-preview"
            matchingFallbacks += listOf("release")
            buildConfigField("boolean", "IS_INTERNAL_PREVIEW", "true")
        }
    }
    lint {
        abortOnError = true
        warningsAsErrors = true
        // Keep upgrade advisories visible. The API36 preview matrix is deliberate and tested;
        // AAR SDK compatibility, correctness, security and other lint checks still fail the build.
        informational += setOf("OldTargetApi", "AndroidGradlePluginVersion", "GradleDependency", "NewerVersionAvailable")
    }
}
dependencies {
    implementation(project(":core:model"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.activity.compose)
    implementation(libs.work.runtime)
    implementation(libs.coroutines.android)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    annotationProcessor(libs.room.compiler)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.datastore.preferences)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)
    debugImplementation(libs.compose.ui.tooling)
    debugImplementation(libs.compose.ui.test.manifest)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.room.testing)
    testImplementation(libs.coroutines.test)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation(libs.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.espresso.core)
}

androidComponents.onVariants { variant ->
    val manifest = variant.artifacts.get(SingleArtifact.MERGED_MANIFEST)
    val capitalized = variant.name.replaceFirstChar { it.uppercaseChar() }
    val manifestGate = tasks.register<Exec>("verify${capitalized}Startup") {
        group = "verification"
        inputs.file(manifest)
        dependsOn(rootProject.tasks.named("verifyBaseline"))
        doFirst {
            commandLine("python3", rootProject.file("tools/verify_baseline.py").absolutePath,
                "--root", rootProject.projectDir.absolutePath,
                "--merged-manifest", manifest.get().asFile.absolutePath)
        }
    }
    tasks.configureEach {
        if (name in setOf("assemble$capitalized", "bundle$capitalized", "lint$capitalized",
                "install$capitalized", "package$capitalized", "package${capitalized}Bundle",
                "assemble${capitalized}AndroidTest", "bundle${capitalized}AndroidTest",
                "install${capitalized}AndroidTest", "package${capitalized}AndroidTest")) {
            dependsOn(manifestGate, rootProject.tasks.named("baselineGateTests"))
        }
    }
}
tasks.configureEach {
    if (name == "testDebugUnitTest") {
        dependsOn(rootProject.tasks.named("verifyBaseline"), rootProject.tasks.named("baselineGateTests"), ":core:model:test")
    }
    // This prerequisite also covers packageRelease and installRelease, not just assemble/bundle.
    if (name.matches(Regex("(?:assemble|bundle|install)Release(?:AndroidTest)?")) ||
        name.matches(Regex("packageRelease(?:Bundle|AndroidTest)?"))) {
        dependsOn(rootProject.tasks.named("verifyProductionContent"))
    }
    val internalPackaging = name.matches(Regex("(?:assemble|bundle|install)Internal(?:AndroidTest)?")) ||
        name.matches(Regex("packageInternal(?:Bundle|AndroidTest)?"))
    val signedPackaging = name.matches(Regex("(?:assemble|bundle|install)(?:Release|Internal)(?:AndroidTest)?")) ||
        name.matches(Regex("package(?:Release|Internal)(?:Bundle|AndroidTest)?"))
    val signingStep = name.matches(Regex("(?:sign|validateSigning)(?:Release|Internal)(?:Bundle|AndroidTest)?"))
    if (internalPackaging) dependsOn(rootProject.tasks.named("verifyInternalContent"))
    if (signedPackaging || signingStep) dependsOn(verifyUploadSigning)
    // Content checks must finish before direct signing tasks too, not only their aggregate task.
    if (signingStep) {
        dependsOn(rootProject.tasks.named(if (name.contains("Internal")) "verifyInternalContent" else "verifyProductionContent"))
    }
}
