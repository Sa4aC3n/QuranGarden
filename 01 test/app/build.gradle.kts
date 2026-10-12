import com.android.build.api.artifact.SingleArtifact

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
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
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        javaCompileOptions {
            annotationProcessorOptions {
                arguments["room.schemaLocation"] = file("schemas").absolutePath
            }
        }
    }
    buildFeatures { compose = true }
    // Both languages must remain available for the offline in-app language switch.
    bundle { language { enableSplit = false } }
    testOptions { unitTests.isIncludeAndroidResources = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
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
        if (name in setOf("assemble$capitalized", "bundle$capitalized", "lint$capitalized")) {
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
}
