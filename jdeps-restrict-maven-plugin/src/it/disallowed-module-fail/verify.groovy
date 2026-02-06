File buildLog = new File(basedir, "build.log")
assert buildLog.exists()

String log = buildLog.text
assert log.contains("Module dependency violations found")
assert log.contains("java.sql")
assert log.contains("BUILD FAILURE")
