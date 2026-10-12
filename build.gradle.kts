plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.jvm) apply false
}

tasks.register<Exec>("verifyBaseline") {
    group = "verification"
    description = "Checks startup, secrets, localization and WorkManager source safety."
    commandLine("python3", "tools/verify_baseline.py", "--root", rootDir.absolutePath)
}
tasks.register<Exec>("baselineGateTests") {
    group = "verification"
    description = "Runs adversarial fixtures for safety and content gates."
    commandLine("python3", "-m", "unittest", "discover", "-s", "tools/tests", "-v")
}
tasks.register<Exec>("verifyProductionContent") {
    group = "verification"
    description = "Fails closed when approved religious content or provenance is missing."
    commandLine("python3", "tools/verify_content.py", "--root", rootDir.absolutePath)
}

tasks.register<Exec>("verifyInternalContent") {
    group = "verification"
    description = "Verifies pinned official sources for internal preview without approving production."
    commandLine("python3", "tools/verify_internal_content.py", "--root", rootDir.absolutePath)
}
