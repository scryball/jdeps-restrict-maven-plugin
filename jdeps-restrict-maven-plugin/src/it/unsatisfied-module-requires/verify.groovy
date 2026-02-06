File buildLog = new File(basedir, "build.log")
assert buildLog.exists()

String log = buildLog.text

// The plugin should NOT fail with a jdeps module resolution error
assert !log.contains("jdeps exited with code") : "jdeps should not have failed with module resolution error"

// Verify that the plugin detected and excluded JARs with unsatisfied requires
assert log.contains("Excluding from module-path (requires missing module") : "Should log exclusion of JARs with unsatisfied requires"

// The build should succeed (either check passed or violations found, but not jdeps crash)
if (log.contains("BUILD SUCCESS")) {
    assert log.contains("jdeps-restrict check passed") : "Expected check to pass"
} else {
    // If build failed, it should be due to module violations, not jdeps errors
    assert log.contains("Module dependency violations found") : "If build failed, should be due to violations not jdeps errors"
}
