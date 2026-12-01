package com.example.tasks.task.api;

import com.example.tasks.task.VersionPrecondition;
import java.util.regex.Pattern;

/**
 * Strong ETags derived from the entity version; the single place that knows the HTTP header format.
 */
final class ETags {

    // Canonical decimal only: "03" is not the tag we issue, so it must not match version 3
    private static final Pattern STRONG_VERSION = Pattern.compile("\"(0|[1-9][0-9]{0,17})\"");

    private ETags() {}

    static String format(long version) {
        return "\"" + version + "\"";
    }

    /**
     * {@code *} or one strong quoted version; anything else (weak tags, lists, garbage) can never
     * match.
     */
    static VersionPrecondition parse(String header) {
        String value = header.strip();
        if (value.equals("*")) {
            return new VersionPrecondition.Any();
        }
        var matcher = STRONG_VERSION.matcher(value);
        return matcher.matches()
                ? new VersionPrecondition.Exactly(Long.parseLong(matcher.group(1)))
                : new VersionPrecondition.Unmatchable();
    }

    /** The {@code If-Match} precondition: an absent header imposes nothing. */
    static VersionPrecondition ifMatch(String header) {
        return header == null ? new VersionPrecondition.Any() : parse(header);
    }

    /**
     * For {@code If-None-Match}: true when the header names the current version or is {@code *}.
     */
    static boolean matches(String header, long version) {
        return header != null && parse(header).isSatisfiedBy(version);
    }
}
