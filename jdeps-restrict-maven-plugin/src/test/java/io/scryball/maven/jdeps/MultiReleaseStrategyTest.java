package io.scryball.maven.jdeps;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MultiReleaseStrategyTest {

    @Test
    void allValuesShouldExist() {
        assertThat(MultiReleaseStrategy.values()).containsExactlyInAnyOrder(
                MultiReleaseStrategy.RUNTIME,
                MultiReleaseStrategy.ALL,
                MultiReleaseStrategy.SPECIFIC
        );
    }

    @Test
    void valueOfShouldWork() {
        assertThat(MultiReleaseStrategy.valueOf("RUNTIME")).isEqualTo(MultiReleaseStrategy.RUNTIME);
        assertThat(MultiReleaseStrategy.valueOf("ALL")).isEqualTo(MultiReleaseStrategy.ALL);
        assertThat(MultiReleaseStrategy.valueOf("SPECIFIC")).isEqualTo(MultiReleaseStrategy.SPECIFIC);
    }
}
