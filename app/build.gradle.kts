import com.android.build.api.artifact.SingleArtifact

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}
android {
    namespace = "com.qurangarden.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.qurangarden.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.0.1-phase0"
    }
    buildFeatures { compose = true }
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
    debugImplementation(libs.compose.ui.tooling)
    testImplementation(libs.junit)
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
    if (name == "preReleaseBuild" || name.matches(Regex("(?:package|bundle).*Release.*"))) {
        dependsOn(rootProject.tasks.named("verifyProductionContent"))
    }
}
