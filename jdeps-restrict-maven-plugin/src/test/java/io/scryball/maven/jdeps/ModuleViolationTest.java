package io.scryball.maven.jdeps;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class ModuleViolationTest {

    @Test
    void toStringShouldShowModuleNameOnly_whenSourceIsNull() {
        ModuleViolation violation = new ModuleViolation("java.sql", null);

        assertThat(violation.toString()).isEqualTo("Module 'java.sql'");
    }

    @Test
    void toStringShouldShowModuleNameOnly_whenSourceIsEmpty() {
        ModuleViolation violation = new ModuleViolation("java.sql", "");

        assertThat(violation.toString()).isEqualTo("Module 'java.sql'");
    }

    @Test
    void toStringShouldIncludeSource_whenSourceIsProvided() {
        ModuleViolation violation = new ModuleViolation("java.sql", "my-library.jar");

        assertThat(violation.toString()).isEqualTo("Module 'java.sql' (required by my-library.jar)");
    }

    @Test
    void recordAccessorsShouldWork() {
        ModuleViolation violation = new ModuleViolation("java.logging", "some-source");

        assertThat(violation.moduleName()).isEqualTo("java.logging");
        assertThat(violation.source()).isEqualTo("some-source");
    }

    @Test
    void recordEqualityShouldWork() {
        ModuleViolation violation1 = new ModuleViolation("java.sql", null);
        ModuleViolation violation2 = new ModuleViolation("java.sql", null);
        ModuleViolation violation3 = new ModuleViolation("java.logging", null);

        assertThat(violation1).isEqualTo(violation2);
        assertThat(violation1).isNotEqualTo(violation3);
    }
}
