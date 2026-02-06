File buildLog = new File(basedir, "build.log")
assert buildLog.exists()

String log = buildLog.text

// The key assertion: jdeps should NOT fail with missing module errors
// This verifies that --module-path is working correctly for modular JARs
assert !log.contains("jdeps exited with code") : "jdeps should not have failed - module path should resolve dependencies"

// Either the check passed, or if there are violations, they should be about
// modules we didn't anticipate (not about jdeps failing)
if (log.contains("BUILD SUCCESS")) {
    assert log.contains("jdeps-restrict check passed") : "Expected check to pass"
} else {
    // If build failed, it should be due to module violations, not jdeps errors
    assert log.contains("Module dependency violations found") : "If build failed, should be due to violations not jdeps errors"
}
