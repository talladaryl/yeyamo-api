package com.yeyamo.security.hardening;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.JwtException;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;

class StrictJwtDecodersTests {
    private static final String CURRENT = "current-secret-key-012345678901234567890123";
    private static final String PREVIOUS = "previous-secret-key-01234567890123456789012";
    private static final String ISSUER = "https://auth.yeyamo.test";
    private static final String AUDIENCE = "yeyamo-api";

    @Test
    void acceptsCurrentAndPreviousRotationKeys() throws Exception {
        var decoder = StrictJwtDecoders.create(CURRENT, PREVIOUS, "", ISSUER, AUDIENCE);

        assertEquals("42", decoder.decode(token(CURRENT, ISSUER, AUDIENCE, Instant.now().plusSeconds(60))).getSubject());
        assertEquals("42", decoder.decode(token(PREVIOUS, ISSUER, AUDIENCE, Instant.now().plusSeconds(60))).getSubject());
    }

    @Test
    void rejectsWrongAudienceAndExpiredTokens() throws Exception {
        var decoder = StrictJwtDecoders.create(CURRENT, "", "", ISSUER, AUDIENCE);

        assertThrows(JwtException.class,
                () -> decoder.decode(token(CURRENT, ISSUER, "another-api", Instant.now().plusSeconds(60))));
        assertThrows(JwtException.class,
                () -> decoder.decode(token(CURRENT, "https://attacker.example", AUDIENCE, Instant.now().plusSeconds(60))));
        assertThrows(JwtException.class,
                () -> decoder.decode(token(CURRENT, ISSUER, AUDIENCE, Instant.now().minusSeconds(120))));
    }

    @Test
    void rejectsMissingSubjectAndRequiredTrustClaims() throws Exception {
        var decoder = StrictJwtDecoders.create(CURRENT, "", "", ISSUER, AUDIENCE);

        assertThrows(JwtException.class,
                () -> decoder.decode(tokenWithoutSubject(CURRENT, ISSUER, AUDIENCE)));
        assertThrows(JwtException.class,
                () -> decoder.decode(tokenWithoutIssuer(CURRENT, AUDIENCE)));
    }

    @Test
    void rejectsUnsignedTokensAndUnexpectedAlgorithms() throws Exception {
        var decoder = StrictJwtDecoders.create(CURRENT, "", "", ISSUER, AUDIENCE);
        String unsigned = "eyJhbGciOiJub25lIn0.eyJzdWIiOiI0MiIsImlzcyI6Imh0dHBzOi8vYXV0aC55ZXlhbW8udGVzdCIsImF1ZCI6InlleWFtby1hcGkifQ.";

        assertThrows(JwtException.class, () -> decoder.decode(unsigned));
        assertThrows(JwtException.class,
                () -> decoder.decode(token(CURRENT + CURRENT, JWSAlgorithm.HS512, ISSUER, AUDIENCE,
                        Instant.now().plusSeconds(60))));
    }

    /**
     * H1.3 - Un jeton SANS revendication « aud » est refuse, pas une panne.
     *
     * <p><strong>Ce que ce test manquait.</strong>
     * {@link #rejectsWrongAudienceAndExpiredTokens} verifiait une MAUVAISE
     * audience, jamais une audience ABSENTE. Or {@code Jwt.getAudience()} rend
     * {@code null} dans ce cas, et non une liste vide : le validateur levait une
     * {@code NullPointerException}, qui n'est ni une {@code JwtException} ni une
     * {@code AuthenticationException} et traversait donc toute la chaine de
     * securite -- 500 au lieu de 401, sur n'importe quelle route authentifiee de
     * n'importe quel service, puisque ce decodeur est pose sur tous.</p>
     *
     * <p>L'assertion porte sur {@code JwtException} precisement parce que c'est
     * ce qui distingue un refus d'une panne : {@code assertThrows} aurait passe
     * avec la {@code NullPointerException} si le type attendu etait
     * {@code RuntimeException}.</p>
     */
    @Test
    void rejectsATokenWithoutAnyAudience() throws Exception {
        var decoder = StrictJwtDecoders.create(CURRENT, "", "", ISSUER, AUDIENCE);

        assertThrows(JwtException.class, () -> decoder.decode(tokenWithoutAudience(CURRENT, ISSUER)));
    }

    @Test
    void refusesWeakSecretsAndIncompleteTrustConfiguration() {
        assertThrows(IllegalArgumentException.class,
                () -> StrictJwtDecoders.create("too-short", "", "", ISSUER, AUDIENCE));
        assertThrows(IllegalArgumentException.class,
                () -> StrictJwtDecoders.create(CURRENT, "", "", "", AUDIENCE));
        assertThrows(IllegalArgumentException.class,
                () -> StrictJwtDecoders.create(CURRENT, "", "", ISSUER, ""));
    }

    private String token(String secret, String issuer, String audience, Instant expiration) throws Exception {
        return token(secret, JWSAlgorithm.HS256, issuer, audience, expiration);
    }

    private String token(String secret, JWSAlgorithm algorithm, String issuer, String audience,
            Instant expiration) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject("42")
                .issuer(issuer)
                .audience(List.of(audience))
                .issueTime(Date.from(Instant.now().minusSeconds(1)))
                .expirationTime(Date.from(expiration))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(algorithm), claims);
        jwt.sign(new MACSigner(secret.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }

    private String tokenWithoutSubject(String secret, String issuer, String audience) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(issuer)
                .audience(List.of(audience))
                .issueTime(Date.from(Instant.now().minusSeconds(1)))
                .expirationTime(Date.from(Instant.now().plusSeconds(60)))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(secret.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }

    /** Un jeton complet, sauf la revendication « aud » (H1.3). */
    private String tokenWithoutAudience(String secret, String issuer) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject("42")
                .issuer(issuer)
                .issueTime(Date.from(Instant.now().minusSeconds(1)))
                .expirationTime(Date.from(Instant.now().plusSeconds(60)))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(secret.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }

    private String tokenWithoutIssuer(String secret, String audience) throws Exception {
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject("42")
                .audience(List.of(audience))
                .issueTime(Date.from(Instant.now().minusSeconds(1)))
                .expirationTime(Date.from(Instant.now().plusSeconds(60)))
                .build();
        SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
        jwt.sign(new MACSigner(secret.getBytes(StandardCharsets.UTF_8)));
        return jwt.serialize();
    }
}
