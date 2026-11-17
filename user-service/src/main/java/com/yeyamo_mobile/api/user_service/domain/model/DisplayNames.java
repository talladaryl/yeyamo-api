package com.yeyamo_mobile.api.user_service.domain.model;

import java.util.regex.Pattern;

/**
 * The rule that decides what a profile's display name may be.
 *
 * <p>user-service does not trust the producer of {@code user.created}: a name
 * arriving through Kafka is validated here exactly as auth-service validated
 * the form, and a name that fails is replaced by {@link #FALLBACK} rather than
 * refused — refusing would leave the account without a profile.</p>
 *
 * <p>The e-mail address, or any part of it, is never a fallback. That used to
 * be the behaviour in three places: the Kafka consumer's
 * {@code firstOptional(payload, "displayName", "name", "email")}, the
 * {@code GET /users/me} bootstrap, which read the token's {@code email} claim,
 * and {@link UserProfile}'s own {@code "Utilisateur " + authUserId}. All three
 * now end here.</p>
 *
 * <p>The same rule exists in auth-service ({@code service.DisplayNameRule}) and
 * in the mobile client ({@code src/utils/validation.ts}); any change belongs in
 * all three.</p>
 */
public final class DisplayNames {
    /** Shown when nothing usable was supplied. Neutral, and never an e-mail. */
    public static final String FALLBACK = "Explorateur";
    public static final int MIN_LENGTH = 2;
    public static final int MAX_LENGTH = 50;
    private static final Pattern ALLOWED = Pattern.compile("[\\p{L}\\p{N} .'-]+");
    private static final Pattern CONTAINS_LETTER = Pattern.compile(".*\\p{L}.*", Pattern.DOTALL);

    private DisplayNames() {
    }

    /** The trimmed name when it satisfies the rule, {@code null} otherwise. */
    public static String sanitize(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        if (trimmed.length() < MIN_LENGTH || trimmed.length() > MAX_LENGTH) return null;
        if (trimmed.indexOf('@') >= 0) return null;
        if (!CONTAINS_LETTER.matcher(trimmed).matches()) return null;
        if (!ALLOWED.matcher(trimmed).matches()) return null;
        return trimmed;
    }

    /** The trimmed name, or {@link #FALLBACK}. Never returns {@code null}. */
    public static String sanitizeOrFallback(String value) {
        String sanitized = sanitize(value);
        return sanitized == null ? FALLBACK : sanitized;
    }
}
