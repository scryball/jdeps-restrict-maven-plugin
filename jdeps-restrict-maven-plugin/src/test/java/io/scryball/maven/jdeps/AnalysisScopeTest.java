package io.scryball.maven.jdeps;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class AnalysisScopeTest {

    @Test
    void allValuesShouldExist() {
        assertThat(AnalysisScope.values()).containsExactlyInAnyOrder(
                AnalysisScope.PROJECT_ONLY,
                AnalysisScope.DIRECT_DEPS,
                AnalysisScope.ALL
        );
    }

    @Test
    void valueOfShouldWork() {
        assertThat(AnalysisScope.valueOf("PROJECT_ONLY")).isEqualTo(AnalysisScope.PROJECT_ONLY);
        assertThat(AnalysisScope.valueOf("DIRECT_DEPS")).isEqualTo(AnalysisScope.DIRECT_DEPS);
        assertThat(AnalysisScope.valueOf("ALL")).isEqualTo(AnalysisScope.ALL);
    }
}
