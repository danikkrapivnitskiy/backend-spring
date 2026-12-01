package com.example.tasks.task;

/**
 * Outcome of reading an {@code If-Match} header, decided at the HTTP edge; the version comparison
 * itself happens in the service. {@code Unmatchable} covers weak tags, lists and garbage: they
 * never match.
 */
public sealed interface VersionPrecondition {

    boolean isSatisfiedBy(long currentVersion);

    /** No header, or {@code *}: any existing version is acceptable. */
    record Any() implements VersionPrecondition {
        @Override
        public boolean isSatisfiedBy(long currentVersion) {
            return true;
        }
    }

    record Exactly(long version) implements VersionPrecondition {
        @Override
        public boolean isSatisfiedBy(long currentVersion) {
            return currentVersion == version;
        }
    }

    record Unmatchable() implements VersionPrecondition {
        @Override
        public boolean isSatisfiedBy(long currentVersion) {
            return false;
        }
    }
}
