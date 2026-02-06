File buildLog = new File(basedir, "build.log")
assert buildLog.exists()

String log = buildLog.text
assert log.contains("jdeps-restrict check passed")
assert log.contains("BUILD SUCCESS")
