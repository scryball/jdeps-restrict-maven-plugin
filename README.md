# jdeps-restrict-maven-plugin

A Maven plugin that uses `jdeps` to analyze Java module dependencies and enforce an allow-list of permitted modules.

## Features

- Analyze project classes and dependencies for Java module usage
- Fail builds when disallowed modules are detected
- Configuration inheritance using Maven's `combine.children="append"` for multi-level hierarchies
- Configurable analysis scope (project only, direct deps, or all transitive deps)

## Requirements

- Java 17+
- Maven 3.9+

## Installation

Add the plugin to your `pom.xml`:

```xml
<plugin>
    <groupId>io.scryball</groupId>
    <artifactId>jdeps-restrict-maven-plugin</artifactId>
    <version>1.0.0-SNAPSHOT</version>
    <executions>
        <execution>
            <goals>
                <goal>check</goal>
            </goals>
        </execution>
    </executions>
    <configuration>
        <allowedModules>
            <module>java.base</module>
            <module>java.logging</module>
        </allowedModules>
    </configuration>
</plugin>
```

## Configuration

| Parameter | Property | Default | Description |
|-----------|----------|---------|-------------|
| `allowedModules` | `jdeps.allowedModules` | - | List of allowed modules |
| `scope` | `jdeps.scope` | `ALL` | Analysis scope: `PROJECT_ONLY`, `DIRECT_DEPS`, or `ALL` |
| `skip` | `jdeps.skip` | `false` | Skip the check |
| `multiReleaseStrategy` | `jdeps.multiReleaseStrategy` | `RUNTIME` | How to handle multi-release JARs: `RUNTIME`, `ALL`, or `SPECIFIC` |
| `multiReleaseVersion` | `jdeps.multiReleaseVersion` | - | Specific Java version (only for `SPECIFIC` strategy) |
| `failOnJdepsError` | `jdeps.failOnJdepsError` | `true` | Fail build if jdeps encounters errors (e.g., missing modules) |

### Analysis Scopes

- **PROJECT_ONLY**: Analyze only the project's compiled classes
- **DIRECT_DEPS**: Analyze project classes and direct dependencies
- **ALL**: Analyze project classes and all transitive dependencies

### Multi-Release JAR Strategies

Multi-release JARs contain version-specific classes under `META-INF/versions/<version>/`. The `multiReleaseStrategy` parameter controls how these are analyzed:

- **RUNTIME** (default): Use the current JDK's version. If running on JDK 21, analyzes the Java 21 variant of multi-release JARs. Problems with classes specific to other versions will be ignored. CI systems testing with all versions supported by the project should use this to avoid problems with JDK compatibilities; also feedback will be restricted to the set of supported JDKs which might be considered a practical choice.

- **ALL**: Scan all JARs for `META-INF/versions/` directories and analyze each version found. This ensures complete coverage but requires your JDK to be at least as new as the highest version found. If a JAR contains `META-INF/versions/21/` but you're on JDK 17, the build will fail.

- **SPECIFIC**: Use a specific Java version set via `multiReleaseVersion`. Useful for targeting a particular runtime version regardless of build JDK.

```xml
<configuration>
    <multiReleaseStrategy>ALL</multiReleaseStrategy>
</configuration>
```

```xml
<configuration>
    <multiReleaseStrategy>SPECIFIC</multiReleaseStrategy>
    <multiReleaseVersion>17</multiReleaseVersion>
</configuration>
```

## Multi-Module Configuration

Use Maven's `combine.children="append"` attribute to accumulate allowed modules across any number of hierarchy levels.

### Root Parent POM

```xml
<!-- root-parent/pom.xml -->
<plugin>
    <groupId>io.scryball</groupId>
    <artifactId>jdeps-restrict-maven-plugin</artifactId>
    <version>1.0.0-SNAPSHOT</version>
    <configuration>
        <allowedModules>
            <module>java.base</module>
            <module>java.logging</module>
        </allowedModules>
    </configuration>
</plugin>
```

### Intermediate Parent (e.g., database-parent)

```xml
<!-- database-parent/pom.xml -->
<plugin>
    <groupId>io.scryball</groupId>
    <artifactId>jdeps-restrict-maven-plugin</artifactId>
    <configuration>
        <allowedModules combine.children="append">
            <module>java.sql</module>
        </allowedModules>
    </configuration>
</plugin>
```

### Leaf Module

```xml
<!-- database-parent/reporting-module/pom.xml -->
<plugin>
    <groupId>io.scryball</groupId>
    <artifactId>jdeps-restrict-maven-plugin</artifactId>
    <configuration>
        <allowedModules combine.children="append">
            <module>java.xml</module>
        </allowedModules>
    </configuration>
</plugin>
```

The reporting-module will have `java.base`, `java.logging`, `java.sql`, and `java.xml` allowed.

## Command Line Usage

### Running on a Large Project

For large multi-module projects like [Quarkus](https://github.com/quarkusio/quarkus), you can run the check in several ways:

**Run on entire project during verify phase:**
```bash
mvn verify -DskipTests -DskipITs
```

**Run on a single module:**
```bash
cd core/runtime
mvn compile io.scryball:jdeps-restrict-maven-plugin:check
```

**Run on a subtree (e.g., all extensions):**
```bash
cd extensions
mvn verify -DskipTests
```

**Discover which modules are used (without failing):**
```bash
mvn compile io.scryball:jdeps-restrict-maven-plugin:check -Djdeps.allowedModules=
```
This runs with an empty allow-list so all detected modules show as "violations" - useful for initial discovery.

### Skipping the Check

Skip via property:
```bash
mvn verify -Djdeps.skip=true
```

For projects that integrate with a "quick build" profile (like Quarkus's `-Dquickly`), configure the skip property in that profile:
```xml
<profile>
    <id>quick-build</id>
    <activation>
        <property>
            <name>quickly</name>
        </property>
    </activation>
    <properties>
        <jdeps.skip>true</jdeps.skip>
    </properties>
</profile>
```

Then use:
```bash
mvn verify -Dquickly
```

## Development

### Building

```bash
cd jdeps-restrict-maven-plugin
mvn clean install
```

### Integration Tests

Integration tests use the `maven-invoker-plugin` and are located in `src/it/`. Run them with:

```bash
mvn verify
```

#### Directory Structure Convention

```
src/it/
├── settings.xml                    # Shared Maven settings for all tests
└── <test-name>/
    ├── pom.xml                     # Test project POM
    ├── src/main/java/...           # Test source code
    ├── invoker.properties          # Optional: test configuration
    └── verify.groovy               # Post-build verification script
```

#### How It Works

1. **invoker:install** - Installs the plugin to a local test repository
2. **invoker:run** - For each directory under `src/it/`:
   - Copies the test project to `target/it/<name>/`
   - Runs `mvn verify` on the test project
   - Executes `verify.groovy` to check the results

#### Key Files

| File | Purpose |
|------|---------|
| `pom.xml` | Test project POM. Use `@project.version@` placeholder for the plugin version. |
| `verify.groovy` | Groovy script that runs after the build. Has access to `basedir` (test project dir). Throw an exception or return `false` to fail the test. |
| `invoker.properties` | Optional configuration. Set `invoker.buildResult=failure` if the build is expected to fail. |

#### Example verify.groovy

```groovy
File buildLog = new File(basedir, "build.log")
assert buildLog.exists()

String log = buildLog.text
assert log.contains("jdeps-restrict check passed")
assert log.contains("BUILD SUCCESS")
```

## License

Apache License 2.0 - see [LICENSE](LICENSE)
