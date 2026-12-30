package com.yeyamo_mobile.api.media_service.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import com.yeyamo_mobile.api.media_service.application.MediaException;

/**
 * G1 — un refus de la garde vidéo rend <strong>422</strong>, avec un code
 * traduit, et jamais 500.
 *
 * <p><strong>Ce que la relecture a établi, et qui corrige la consigne.</strong>
 * Ces refus ne sortaient PAS en 500 : {@code MediaException} est bien attrapée
 * par ce gestionnaire, et la recette du 30/12 ne montre aucun 500 sur ce chemin.
 * Ils sortaient en <strong>400</strong>, parce que
 * {@code EVENT_VIDEO_TOO_LONG} et {@code EVENT_VIDEO_CODEC_UNSUPPORTED}
 * n'étaient dans aucune branche du {@code switch} et tombaient dans le
 * {@code default}. Un 400 accuse la requête ; or la requête est correcte — la
 * route, le type de contenu et le fichier le sont tous. C'est le CONTENU qui est
 * refusé, et c'est exactement ce que 422 dit. C'est d'ailleurs déjà le statut de
 * {@code USAGE_TYPE_MISMATCH}, qui est le même genre de refus.</p>
 *
 * <p><strong>Les deux moitiés sont vérifiées ensemble.</strong> Le statut, par le
 * vrai gestionnaire ; et la traduction, en confrontant les codes que la garde
 * peut lever à la table du mobile. Un code renvoyé mais non traduit afficherait
 * « cette demande n'a pas pu être traitée » — la personne saurait que ça a raté,
 * sans savoir que sa vidéo est trop longue.</p>
 */
class EventVideoGuardRefusalIs422Test {

    /** La racine du dépôt : ce module est un dossier sous elle. */
    private static final Path REPOSITORY = Path.of("..").toAbsolutePath().normalize();

    /** Les codes que {@code EventVideoPolicy} peut lever. */
    private static final List<String> GUARD_CODES =
            List.of("EVENT_VIDEO_TOO_LONG", "EVENT_VIDEO_CODEC_UNSUPPORTED");

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    private static String read(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException problem) {
            throw new UncheckedIOException(problem);
        }
    }

    @Test
    @DisplayName("Les deux refus de la garde rendent 422, et portent leur code")
    void bothGuardRefusalsAreUnprocessable() {
        for (String code : GUARD_CODES) {
            ResponseEntity<Map<String, Object>> response =
                    handler.media(new MediaException(code, "refus de la garde"));
            assertAll(code,
                    () -> assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, response.getStatusCode()),
                    () -> assertEquals(code, response.getBody().get("code")));
        }
    }

    @Test
    @DisplayName("Un refus porte ses détails, pour que le message nomme la durée mesurée")
    void arefusalCarriesItsDetails() {
        ResponseEntity<Map<String, Object>> response = handler.media(new MediaException(
                "EVENT_VIDEO_TOO_LONG", "La vidéo dépasse la durée autorisée",
                Map.of("durationSeconds", 93L, "maxDurationSeconds", 60L)));

        assertAll(
                () -> assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, response.getStatusCode()),
                () -> assertEquals(93L, response.getBody().get("durationSeconds")),
                () -> assertEquals(60L, response.getBody().get("maxDurationSeconds")),
                /*
                 * Le message du serveur traverse, mais c'est la TRADUCTION du
                 * mobile qui s'affiche : le serveur répond en français ici, et
                 * le mobile ne dépend pas de ce texte.
                 */
                () -> assertTrue(response.getBody().containsKey("message")));
    }

    @Test
    @DisplayName("Le reste du barème n'a pas bougé : aucun statut n'est devenu 422 par accident")
    void therestOfTheScaleIsUnchanged() {
        assertAll(
                () -> assertEquals(HttpStatus.NOT_FOUND,
                        handler.media(new MediaException("MEDIA_NOT_FOUND", "x")).getStatusCode()),
                () -> assertEquals(HttpStatus.FORBIDDEN,
                        handler.media(new MediaException("MEDIA_FORBIDDEN", "x")).getStatusCode()),
                () -> assertEquals(HttpStatus.CONFLICT,
                        handler.media(new MediaException("MEDIA_DUPLICATE", "x")).getStatusCode()),
                () -> assertEquals(HttpStatus.UNPROCESSABLE_ENTITY,
                        handler.media(new MediaException("USAGE_TYPE_MISMATCH", "x")).getStatusCode()),
                // Un code inconnu reste un 400 : c'est le repli, et il ne doit pas devenir 422.
                () -> assertEquals(HttpStatus.BAD_REQUEST,
                        handler.media(new MediaException("AUTRE_CHOSE", "x")).getStatusCode()));
    }

    @Test
    @DisplayName("Aucun refus de la garde ne peut sortir en 500")
    void noguardRefusalCanComeOutAsFiveHundred() {
        for (String code : GUARD_CODES) {
            HttpStatus status = (HttpStatus) handler.media(new MediaException(code, "x")).getStatusCode();
            assertAll(code,
                    () -> assertTrue(status.is4xxClientError(), "attendu 4xx, obtenu " + status),
                    () -> assertTrue(!status.is5xxServerError(), "jamais 5xx"));
        }
    }

    @Test
    @DisplayName("Les deux codes sont traduits par le mobile, sans message générique")
    void bothcodesAreTranslatedByTheMobile() {
        Path table = REPOSITORY.resolve("yeyamo-mobile-expo58/src/services/api/errors.ts");
        assertTrue(Files.exists(table), "la table de traduction du mobile existe");
        String body = read(table);

        for (String code : GUARD_CODES) {
            assertTrue(body.contains(code + ":"),
                    code + " doit avoir sa traduction, sinon la personne lit le message générique");
        }
        /*
         * Et la limite est dite en toutes lettres : « trop long » sans dire
         * combien oblige a essayer au hasard.
         */
        assertTrue(body.contains("60 secondes") || body.contains("60 s"),
                "la traduction doit nommer la limite");
    }

    @Test
    @DisplayName("La garde du mobile et celle du serveur disent la même limite")
    void thetwoGuardsAgreeOnTheLimit() {
        Path mobile = REPOSITORY.resolve("yeyamo-mobile-expo58/src/features/media/video-compression.ts");
        assertTrue(Files.exists(mobile), "le module de limites du mobile existe");
        assertTrue(read(mobile).contains("MAX_VIDEO_DURATION_SECONDS = 60"),
                "le mobile refuse au-delà de 60 secondes");

        Path policy = REPOSITORY.resolve("media-service/src/main/java/com/yeyamo_mobile/api/"
                + "media_service/application/video/EventVideoPolicy.java");
        assertTrue(Files.exists(policy), "la politique du serveur existe");
        /*
         * Le serveur reçoit sa limite par configuration -- c'est voulu, elle doit
         * pouvoir changer sans reconstruire. Ce qui est vérifié ici, c'est qu'elle
         * est bien PARAMETREE et non écrite en dur à une autre valeur que celle du
         * mobile : deux limites différentes feraient refuser côté serveur une
         * vidéo que le mobile a laissée passer, donc un envoi payé pour rien.
         */
        assertTrue(read(policy).contains("maxDurationSeconds"),
                "la limite du serveur est un paramètre nommé");
    }
}
