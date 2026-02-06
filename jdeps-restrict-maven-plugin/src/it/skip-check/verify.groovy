File buildLog = new File(basedir, "build.log")
assert buildLog.exists()

String log = buildLog.text
assert log.contains("Skipping jdeps-restrict check")
assert log.contains("BUILD SUCCESS")
