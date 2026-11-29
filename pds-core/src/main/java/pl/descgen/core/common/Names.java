package pl.descgen.core.common;

import java.util.regex.Pattern;

/** Validation for configuration names (endpoints, models, prompts): lower case, URL safe. */
public final class Names {

    private static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9._-]{0,63}");

    private Names() {
    }

    public static String requireValid(String kind, String value) {
        if (!NAME.matcher(value).matches()) {
            throw new InvalidInputException(kind + " name must match [a-z0-9][a-z0-9._-]{0,63}: " + value);
        }
        return value;
    }
}
