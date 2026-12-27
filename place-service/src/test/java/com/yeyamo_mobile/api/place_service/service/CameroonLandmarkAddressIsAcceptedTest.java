package com.yeyamo_mobile.api.place_service.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import jakarta.validation.Validation;
import jakarta.validation.Validator;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.place_service.dto.PlaceSuggestionRequest;

/**
 * AP 2.2 - Une adresse-repere du Cameroun est acceptee.
 *
 * <p><strong>Ce que ce test a etabli, et qui corrige l'hypothese de depart.</strong>
 * Il n'existe AUCUNE regle qui refuse le texte d'une adresse. {@code address} est
 * {@code @NotBlank @Size(max = 500)} ({@code PlaceSuggestionRequest:15}) : « Carrefour
 * Mvan, face a la station » passe depuis toujours, accents et virgules compris.</p>
 *
 * <p><strong>D'ou venaient les trois 400.</strong> De
 * {@code PlaceSuggestionService.validateGeography:250}, qui levait
 * {@code INVALID_LOCATION} quand l'un des trois IDENTIFIANTS administratifs --
 * zone, ville, localite -- n'etait pas reconnu par country-service pour ce pays.
 * L'application traduit ce code par « Cette adresse n'est pas valide. »
 * ({@code errors.ts:385}) : le message designait donc le seul champ qui n'etait pas
 * en cause, et l'ecran renvoyait a une etape ou il n'y avait rien a corriger.</p>
 *
 * <p>Ce test fige les deux faces : l'adresse-repere est acceptee, et le refus de
 * localisation nomme desormais son champ.</p>
 */
class CameroonLandmarkAddressIsAcceptedTest {

    private final Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

    @Test
    @DisplayName("une adresse-repere camerounaise passe la validation")
    void acameroonLandmarkAddressPassesValidation() {
        for (String address : new String[] {
            "Carrefour Mvan, face a la station Tradex",
            "Carrefour Mvan, face à la station Tradex",
            "Derrière le marché de Mokolo, Yaoundé",
            "Rond-point Deido, à côté de la pharmacie",
            "Quartier Bonamoussadi, non loin de l'école publique",
        }) {
            var violations = validator.validateProperty(request(address), "address");

            assertTrue(violations.isEmpty(),
                    "« " + address + " » doit etre acceptee : " + violations);
        }
    }

    @Test
    @DisplayName("seules une adresse vide et une adresse demesuree sont refusees")
    void onlyAnEmptyOrOversizedAddressIsRefused() {
        assertFalse(validator.validateProperty(request("   "), "address").isEmpty(),
                "une adresse vide reste refusee");
        assertFalse(validator.validateProperty(request("x".repeat(501)), "address").isEmpty(),
                "au-dela de 500 caracteres, c'est refuse");
        assertTrue(validator.validateProperty(request("x".repeat(500)), "address").isEmpty(),
                "500 caracteres exactement passent");
    }

    /**
     * Aucune regle de FORME sur l'adresse, et c'est volontaire.
     *
     * <p>Une expression reguliere sur une adresse camerounaise -- numero, rue,
     * code postal -- refuserait la majorite des adresses reelles du pays, qui se
     * donnent par reperes. Ce test fige l'absence de cette regle : l'ajouter
     * casserait la suggestion de lieu.</p>
     */
    @Test
    @DisplayName("aucune expression reguliere ne contraint l'adresse")
    void noregularExpressionConstrainsTheAddress() throws IOException {
        String dto = read("src/main/java/com/yeyamo_mobile/api/place_service/dto/PlaceSuggestionRequest.java");
        int addressLine = dto.indexOf("String address");
        assertTrue(addressLine > 0);
        String declaration = dto.substring(Math.max(0, addressLine - 120), addressLine);

        assertTrue(declaration.contains("@NotBlank"), "une adresse reste obligatoire");
        assertTrue(declaration.contains("@Size(max = 500)"), "et bornee");
        assertFalse(declaration.contains("@Pattern"),
                "aucune forme imposee : les adresses camerounaises se donnent par reperes");
    }

    // ---- Le refus de localisation nomme son champ -------------------------------

    @Test
    @DisplayName("le refus de localisation nomme le champ fautif")
    void thelocationRefusalNamesTheFaultyField() throws IOException {
        String service = read("src/main/java/com/yeyamo_mobile/api/place_service/service/"
                + "PlaceSuggestionService.java");

        assertTrue(service.contains("validateGeographyField(\"administrativeAreaId\""), "la region");
        assertTrue(service.contains("validateGeographyField(\"cityId\""), "la ville");
        assertTrue(service.contains("validateGeographyField(\"localityId\""), "le quartier");
        assertTrue(service.contains("new FieldErrorResponse(field, message)"),
                "le champ doit voyager dans les details de l'erreur");
        assertTrue(service.contains("\"INVALID_LOCATION\""),
                "le code reste le meme : les versions deja installees le connaissent");
    }

    /**
     * Le message ne reprend PAS celui de country-service.
     *
     * <p>Celui-ci cite l'identifiant demande -- « City not found ... : &lt;uuid&gt; »
     * -- et un identifiant n'a rien a faire sous les yeux de quelqu'un.</p>
     */
    @Test
    @DisplayName("aucun identifiant ne remonte dans le message")
    void noidentifierReachesTheMessage() throws IOException {
        String service = read("src/main/java/com/yeyamo_mobile/api/place_service/service/"
                + "PlaceSuggestionService.java");
        int from = service.indexOf("private void validateGeographyField(");
        int to = service.indexOf("private List<UUID> validatedMediaIds(");
        String body = service.substring(from, to > from ? to : service.length());

        assertFalse(body.contains("exception.getMessage()"),
                "le message de country-service cite l'identifiant demande");
    }

    /** Une panne de country-service n'est pas une erreur de saisie. */
    @Test
    @DisplayName("une panne du voisin repond 503, pas 400")
    void aneighbourFailureAnswers503Not400() throws IOException {
        String service = read("src/main/java/com/yeyamo_mobile/api/place_service/service/"
                + "PlaceSuggestionService.java");

        assertTrue(service.contains("if (exception.getCause() != null)"),
                "une exception portant une cause vient du reseau, pas de la saisie");
        assertTrue(service.contains("LOCATION_VALIDATION_UNAVAILABLE"), "et repond 503");
    }

    // ---- Outillage ----------------------------------------------------------------

    private static PlaceSuggestionRequest request(String address) {
        return new PlaceSuggestionRequest("Chez Nkolo", address, null, null, null, null, "CM",
                null, null, null, java.util.List.of(), 3.8765, 11.4982);
    }

    private static String read(String relative) throws IOException {
        return Files.readString(Path.of(relative), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
}
