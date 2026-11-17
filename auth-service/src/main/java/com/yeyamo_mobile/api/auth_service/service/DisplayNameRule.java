package com.yeyamo_mobile.api.auth_service.service;

import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;

import com.yeyamo_mobile.api.auth_service.exception.ApiException;

/**
 * The one rule that decides what a display name may be.
 *
 * <p>Registration used to accept {@code displayName} and then drop it: nothing
 * in {@code register()} read {@code request.displayName()}, so the name the
 * person typed never left auth-service and every downstream service had to
 * invent one from the e-mail address. The name is now validated here, stored in
 * the {@code user.created} payload, and the e-mail is never a fallback.</p>
 *
 * <p>The same rule is implemented twice more, on purpose and with no shared
 * artefact between the three: in {@code user-service}
 * ({@code domain.model.DisplayNames}), because it consumes the event and must
 * defend itself against any producer, and in the mobile client
 * ({@code src/utils/validation.ts}), so the viewer is told before the request
 * leaves the phone. Any change here belongs in all three.</p>
 */
public final class DisplayNameRule {
    public static final int MIN_LENGTH = 2;
    public static final int MAX_LENGTH = 50;
    /** Letters, digits, spaces and the few separators a real name carries. */
    private static final Pattern ALLOWED = Pattern.compile("[\\p{L}\\p{N} .'-]+");
    private static final Pattern CONTAINS_LETTER = Pattern.compile(".*\\p{L}.*", Pattern.DOTALL);

    private DisplayNameRule() {
    }

    /** The trimmed name when it satisfies the rule, {@code null} otherwise. */
    public static String sanitize(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        if (trimmed.length() < MIN_LENGTH || trimmed.length() > MAX_LENGTH) return null;
        // An e-mail address is never a display name, whatever its shape.
        if (trimmed.indexOf('@') >= 0) return null;
        if (!CONTAINS_LETTER.matcher(trimmed).matches()) return null;
        if (!ALLOWED.matcher(trimmed).matches()) return null;
        return trimmed;
    }

    /**
     * The trimmed name, or a 400 {@code DISPLAY_NAME_INVALID}.
     *
     * <p>Deliberately not a bean-validation constraint: {@code @Pattern} would
     * answer {@code VALIDATION_ERROR}, and the mobile client maps the precise
     * code to the precise sentence under the field.</p>
     */
    public static String require(String value) {
        String sanitized = sanitize(value);
        if (sanitized == null) {
            throw new ApiException("DISPLAY_NAME_INVALID",
                    "Le nom affiché doit contenir entre 2 et 50 caractères, au moins une lettre, et aucun « @ »",
                    HttpStatus.BAD_REQUEST);
        }
        return sanitized;
    }

    /**
     * The best name an OAuth provider offered, or {@code null}.
     *
     * <p>A provider is not a form: a {@code name} claim that breaks the rule is
     * dropped rather than refused, and the profile falls back to the neutral
     * placeholder user-service applies.</p>
     */
    public static String fromProviderClaim(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        if (trimmed.length() > MAX_LENGTH) trimmed = trimmed.substring(0, MAX_LENGTH).trim();
        return sanitize(trimmed);
    }
}
