package com.siteplain.domain.model;

import java.util.Arrays;
import java.util.Optional;

/**
 * EPA's sitewide protectiveness determination from a five-year review. The codes are the values the
 * review file carries; the labels are what a site page shows.
 */
public enum Protectiveness {
    PROTECTIVE("Protective", "EPA found the cleanup protects people and the environment."),
    SHORT_TERM_PROTECTIVE("Protective in the short term",
            "EPA found the cleanup protects people now, but said more work is needed for it to stay that way."),
    WILL_BE_PROTECTIVE("Will be protective",
            "EPA expects the cleanup to protect people once it is finished; for now, it found exposure is under control."),
    DEFERRED("Protectiveness deferred",
            "EPA could not decide yet, usually because it was waiting on more information."),
    NOT_PROTECTIVE("Not protective", "EPA found the cleanup does not protect people and the environment.");

    private final String label;
    private final String explanation;

    Protectiveness(String label, String explanation) {
        this.label = label;
        this.explanation = explanation;
    }

    public String label() {
        return label;
    }

    public String explanation() {
        return explanation;
    }

    public static Optional<Protectiveness> fromCode(String code) {
        if (code == null) {
            return Optional.empty();
        }
        return Arrays.stream(values()).filter(value -> value.name().equals(code)).findFirst();
    }
}
