"""Adversarial checks for the user's no-APK CI boundary."""

from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from check_no_apk_ci import forbidden_task, task_graph_errors, workflow_errors


class NoApkCiTests(unittest.TestCase):
    def test_compile_test_and_lint_are_allowed(self):
        self.assertEqual([], workflow_errors("""
      - name: Source verification
        run: ./gradlew --no-daemon :app:compileDebugKotlin :app:compileReleaseJavaWithJavac :app:testDebugUnitTest :app:lintRelease :core:model:test
      - name: Install Android SDK
        run: sdkmanager 'platforms;android-36' 'build-tools;36.0.0'
"""))

    def test_compile_android_test_sources_does_not_install_them(self):
        self.assertFalse(forbidden_task(":app:compileDebugAndroidTestKotlin"))
        self.assertFalse(forbidden_task(":app:compileDebugAndroidTestJavaWithJavac"))

    def test_all_variants_and_signed_bundle_are_rejected(self):
        for task in ("assembleDebug", "assembleRelease", "packageRelease", "bundleRelease", "installDebug", "connectedDebugAndroidTest", "deviceCheck"):
            with self.subTest(task=task):
                self.assertTrue(workflow_errors(f"run: ./gradlew :app:{task}"))

    def test_transitive_aggregate_build_is_rejected(self):
        for task in ("build", "check", "buildNeeded", "buildDependents"):
            with self.subTest(task=task):
                self.assertTrue(workflow_errors(f"run: ./gradlew {task}"))

    def test_shell_wrapped_packaging_cannot_escape(self):
        self.assertTrue(workflow_errors("script: bash -c './gradlew connectedDebugAndroidTest'"))

    def test_apk_artifact_export_is_rejected(self):
        self.assertTrue(workflow_errors("path: app/build/outputs/apk/debug/*.apk"))
        self.assertTrue(workflow_errors("path: release/app.aab"))

    def test_dynamic_task_name_requires_explicit_plan(self):
        self.assertTrue(workflow_errors("run: ./gradlew $BUILD_TASKS"))
        self.assertEqual([], workflow_errors('run: ./gradlew wrapper --gradle-distribution-sha256-sum "$wrapper_distribution_sha256"'))

    def test_task_graph_catches_packaging_dependency(self):
        self.assertTrue(task_graph_errors(":app:compileDebugKotlin SKIPPED\n:app:packageDebug SKIPPED\n"))

    def test_safe_task_graph_and_empty_graph(self):
        self.assertEqual([], task_graph_errors(":app:compileReleaseKotlin SKIPPED\n:app:minifyReleaseWithR8 SKIPPED\n"))
        self.assertTrue(task_graph_errors("BUILD SUCCESSFUL in 1s"))

    def test_known_resource_and_class_jar_intermediates_are_allowed(self):
        for task in ("packageDebugResources", "packageReleaseResources", "packageDebugAndroidTestResources", "packageDebugUnitTestForUnitTest", "packageReleaseUnitTestForUnitTest", "bundleLibCompileToJarDebug", "bundleLibRuntimeToDirRelease", "bundleDebugClassesToCompileJar", "bundleReleaseClassesToRuntimeJar"):
            with self.subTest(task=task):
                self.assertFalse(forbidden_task(":app:" + task))
                self.assertEqual([], task_graph_errors(":app:" + task + " SKIPPED"))
        for task in ("packageDebug", "packageDebugAndroidTest", "packageDebugUnitTest", "packageReleaseBundle", "bundleRelease", "bundleDebugClassesToCompileApk", "packageUnrecognizedResources"):
            with self.subTest(task=task):
                self.assertTrue(forbidden_task(":app:" + task))

    def test_emulator_install_action_and_comments(self):
        self.assertTrue(workflow_errors("uses: reactivecircus/android-emulator-runner@v2"))
        self.assertTrue(workflow_errors("run: adb install-multiple file.apk"))
        self.assertEqual([], workflow_errors("# Previous assembleDebug APK workflow removed"))

    def guarded_workflow(self, guard="github.event_name == 'workflow_dispatch' && inputs.build_apk", field_type="boolean", default="false"):
        return f"""on:
  push:
  workflow_dispatch:
    inputs:
      build_apk:
        description: Only at the user's request
        type: {field_type}
        default: {default}
jobs:
  verify:
    steps:
      - run: ./gradlew :app:compileDebugKotlin :app:testDebugUnitTest
  package_when_requested:
    if: ${{{{ {guard} }}}}
    steps:
      - run: ./gradlew assembleDebug
      - uses: actions/upload-artifact@v4
        with:
          path: app/build/outputs/apk/debug/*.apk
"""

    def test_explicit_opt_in_job_is_allowed(self):
        self.assertEqual([], workflow_errors(self.guarded_workflow()))

    def test_truthy_string_input_or_default_true_is_not_opt_in(self):
        self.assertTrue(workflow_errors(self.guarded_workflow(field_type="string")))
        self.assertTrue(workflow_errors(self.guarded_workflow(default="true")))

    def test_guard_must_check_dispatch_and_input(self):
        for guard in ("inputs.build_apk", "github.event_name == 'workflow_dispatch'", "github.event_name == 'workflow_dispatch' || inputs.build_apk", "github.event_name == 'push' && inputs.build_apk"):
            with self.subTest(guard=guard):
                self.assertTrue(workflow_errors(self.guarded_workflow(guard=guard)))

    def test_step_guard_does_not_protect_whole_job(self):
        source = self.guarded_workflow().replace("    if:", "        if:")
        self.assertTrue(workflow_errors(source))

    def test_opt_in_does_not_exempt_default_job(self):
        source = self.guarded_workflow().replace(":app:compileDebugKotlin", "assembleRelease")
        self.assertTrue(workflow_errors(source))


if __name__ == "__main__":
    unittest.main()
