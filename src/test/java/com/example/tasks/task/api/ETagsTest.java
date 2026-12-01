package com.example.tasks.task.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.tasks.task.VersionPrecondition;
import org.junit.jupiter.api.Test;

class ETagsTest {

    @Test
    void formatsStrongQuotedVersion() {
        assertThat(ETags.format(3)).isEqualTo("\"3\"");
    }

    @Test
    void matchesOnlyExactStrongValueOrStar() {
        assertThat(ETags.matches("\"3\"", 3)).isTrue();
        assertThat(ETags.matches("*", 3)).isTrue();
        assertThat(ETags.matches(null, 3)).isFalse();
        assertThat(ETags.matches("\"4\"", 3)).isFalse();
        assertThat(ETags.matches("W/\"3\"", 3)).isFalse();
        assertThat(ETags.matches("\"3\",\"4\"", 3)).isFalse();
        assertThat(ETags.matches("\"03\"", 3)).isFalse();
    }

    @Test
    void ifMatchParsesIntoPreconditions() {
        assertThat(ETags.ifMatch(null)).isEqualTo(new VersionPrecondition.Any());
        assertThat(ETags.ifMatch("*")).isEqualTo(new VersionPrecondition.Any());
        assertThat(ETags.ifMatch(" \"3\" ")).isEqualTo(new VersionPrecondition.Exactly(3));
        for (String bad :
                new String[] {
                    "W/\"3\"",
                    "\"3\", \"4\"",
                    "3",
                    "\"03\"",
                    "\"-1\"",
                    "\"99999999999999999999\"",
                    ""
                }) {
            assertThat(ETags.ifMatch(bad)).as(bad).isEqualTo(new VersionPrecondition.Unmatchable());
        }
    }
}
