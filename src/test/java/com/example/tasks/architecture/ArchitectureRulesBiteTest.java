package com.example.tasks.architecture;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.lang.ArchRule;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Minimal proof that the rules are not vacuous: the structural rules fail on the deliberately
 * violating classes in {@code archfixtures} and name the culprit. One-line rules (package-private
 * entities and Spring Data interfaces, framework-free status enum, ...) are visible in {@link
 * ArchitectureRules} and not re-proved.
 */
class ArchitectureRulesBiteTest {

    private static final JavaClasses FIXTURES =
            new ClassFileImporter().importPackages("archfixtures");

    static Stream<Arguments> violations() {
        return Stream.of(
                Arguments.of(ArchitectureRules.LAYERS, "LeakyController"),
                Arguments.of(ArchitectureRules.LAYERS, "WebAwareService"),
                Arguments.of(ArchitectureRules.NO_WEB_TYPES_BELOW_API, "WebAwareService"),
                Arguments.of(
                        ArchitectureRules.REPOSITORY_DOES_NOT_DEPEND_ON_ERRORS,
                        "ThrowingRepository"),
                Arguments.of(
                        ArchitectureRules.SPRING_DATA_PAGING_STAYS_IN_REPOSITORY,
                        "PageAwareService"),
                Arguments.of(
                        ArchitectureRules.IDEMPOTENCY_IS_TASK_AGNOSTIC, "TaskAwareIdempotency"));
    }

    @ParameterizedTest(name = "rule fails on {1}")
    @MethodSource("violations")
    void ruleFailsOnTheViolatingFixture(ArchRule rule, String culprit) {
        assertThatThrownBy(() -> rule.check(FIXTURES))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining(culprit);
    }
}
