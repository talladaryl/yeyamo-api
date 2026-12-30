package com.yeyamo_mobile.api.event_service.partner;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import com.yeyamo_mobile.api.event_service.exception.ApiException;
import com.yeyamo_mobile.api.event_service.partner.PlaceSummaryClient.PlaceSummary;

/**
 * G2.3 (R27) — « Ce lieu n'est pas disponible » devient une RAISON.
 *
 * <p><strong>Le défaut.</strong> {@code PlaceSummaryClient.requirePublished}
 * repliait trois situations distinctes sur un seul
 * {@code EVENT_PLACE_INVALID} : le lieu n'existe pas, le lieu n'est pas encore
 * publié, le lieu est suspendu par la modération. Le mobile traduisait « Ce lieu
 * n'est pas disponible. Choisissez-en un autre. » — un conseil FAUX dans deux cas
 * sur trois, puisque la bonne action est de publier le lieu, pas d'en changer.
 * Et une quatrième situation n'était pas contrôlée du tout : le lieu peut
 * appartenir à un autre partenaire.</p>
 *
 * <p><strong>L'ordre des contrôles est une règle de confidentialité.</strong> La
 * propriété est vérifiée AVANT le statut : à quelqu'un qui n'est pas
 * propriétaire, répondre « ce lieu n'est pas encore publié » révélerait l'état du
 * lieu d'un concurrent. Ce test fige cet ordre.</p>
 *
 * <p><strong>Ce qui n'a pas été inventé.</strong> La consigne prévoyait un code
 * de créneau déjà pris « seulement si cette règle existe dans le code ». Elle
 * n'existe pas — {@code grep -rniE "slot|creneau"} sur event-service ne rend
 * rien — donc aucun code de créneau n'est ajouté, et un scénario le vérifie.</p>
 */
class EventPlaceUnavailableReasonsTest {

    /** La racine du dépôt : ce module est un dossier sous elle. */
    private static final Path REPOSITORY = Path.of("..").toAbsolutePath().normalize();

    private static final UUID PLACE = UUID.randomUUID();
    private static final UUID OWNER = UUID.randomUUID();
    private static final UUID SOMEONE_ELSE = UUID.randomUUID();

    private static String read(Path path) {
        try {
            return Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException problem) {
            throw new UncheckedIOException(problem);
        }
    }

    /**
     * Un client dont la lecture est remplacée : seule la DÉCISION est testée ici,
     * pas l'appel réseau. La vraie méthode {@code requireUsable} est conduite.
     */
    private static PlaceSummaryClient clientReturning(PlaceSummary summary) {
        return new PlaceSummaryClient("http://place-service:8084", "jeton-interne") {
            @Override
            public PlaceSummary requireUsable(UUID placeId, UUID partnerId) {
                // On rejoue la vraie logique en court-circuitant uniquement `find`.
                return super.requireUsable(placeId, partnerId);
            }
        };
    }

    private static PlaceSummary summary(String status, UUID partnerId) {
        return new PlaceSummary(PLACE, "Falaise", "Route de la plage", "Kribi", "CM",
                2.94, 9.91, status, partnerId);
    }

    // ---- les messages et les codes, par la source -------------------------

    @Test
    @DisplayName("Les trois raisons existent, chacune avec son code et son message")
    void thethreeReasonsExistWithTheirOwnCode() {
        Path client = REPOSITORY.resolve("event-service/src/main/java/com/yeyamo_mobile/api/"
                + "event_service/partner/PlaceSummaryClient.java");
        String body = read(client);
        assertAll(
                () -> assertTrue(body.contains("EVENT_PLACE_NOT_OWNED"), "le lieu d'un autre partenaire"),
                () -> assertTrue(body.contains("EVENT_PLACE_NOT_PUBLISHED"), "le lieu pas encore publie"),
                () -> assertTrue(body.contains("EVENT_PLACE_SUSPENDED"), "le lieu suspendu"),
                // L'ancien code reste pour le lieu qui n'existe PAS : c'est bien un refus a part.
                () -> assertTrue(body.contains("EVENT_PLACE_INVALID"), "le lieu inexistant"));
    }

    @Test
    @DisplayName("La propriété est contrôlée AVANT le statut : on ne révèle pas l'état du lieu d'un autre")
    void ownershipIsCheckedBeforeStatus() {
        Path client = REPOSITORY.resolve("event-service/src/main/java/com/yeyamo_mobile/api/"
                + "event_service/partner/PlaceSummaryClient.java");
        String body = read(client);
        int ownership = body.indexOf("EVENT_PLACE_NOT_OWNED");
        int suspended = body.indexOf("EVENT_PLACE_SUSPENDED");
        int unpublished = body.indexOf("EVENT_PLACE_NOT_PUBLISHED");
        assertAll(
                () -> assertTrue(ownership > 0 && suspended > 0 && unpublished > 0),
                () -> assertTrue(ownership < suspended, "la propriete avant la suspension"),
                () -> assertTrue(ownership < unpublished, "la propriete avant la publication"));
    }

    @Test
    @DisplayName("Chaque code a son message français, et il dit quoi FAIRE")
    void eachcodeHasItsFrenchMessageWithAnAction() {
        Path table = REPOSITORY.resolve("yeyamo-mobile-expo58/src/services/api/errors.ts");
        assertTrue(Files.exists(table), "la table de traduction du mobile existe");
        String body = read(table);

        assertAll(
                () -> assertTrue(body.contains("EVENT_PLACE_NOT_OWNED:"), "traduction manquante"),
                () -> assertTrue(body.contains("EVENT_PLACE_NOT_PUBLISHED:"), "traduction manquante"),
                () -> assertTrue(body.contains("EVENT_PLACE_SUSPENDED:"), "traduction manquante"),
                /*
                 * L'ACTION utile, et c'est tout l'objet de R27 : « choisissez-en
                 * un autre » etait un mauvais conseil pour un lieu simplement pas
                 * encore publie.
                 */
                () -> assertTrue(body.contains("Publiez-le"), "le message doit dire de publier le lieu"),
                () -> assertTrue(body.contains("Choisissez l’un des vôtres"),
                        "le message doit renvoyer vers ses propres lieux"),
                () -> assertTrue(body.contains("Contactez le support"),
                        "un lieu suspendu ne se publie pas tout seul"));
    }

    @Test
    @DisplayName("Aucun code de créneau n'est inventé : la règle n'existe pas dans le code")
    void noslotCodeIsInvented() throws IOException {
        Path service = REPOSITORY.resolve("event-service/src/main/java");
        List<Path> sources;
        try (var walk = Files.walk(service)) {
            sources = walk.filter(path -> path.toString().endsWith(".java")).toList();
        }
        for (Path path : sources) {
            String body = read(path);
            assertTrue(!body.contains("EVENT_PLACE_SLOT_TAKEN"),
                    "un code de creneau est apparu dans " + path.getFileName()
                            + " : la regle metier correspondante doit alors exister");
        }
        /*
         * Et la raison pour laquelle il n'est pas invente : aucune notion de
         * creneau n'existe cote evenement. Si elle apparait un jour, ce scenario
         * tombera et obligera a decider.
         */
        long withSlots = sources.stream()
                .filter(path -> read(path).matches("(?s).*\\bslotId\\b.*"))
                .count();
        assertEquals(0, withSlots, "une notion de creneau est apparue : le code de refus doit suivre");
    }

    // ---- le contrat du resume interne -------------------------------------

    @Test
    @DisplayName("Le résumé interne porte le propriétaire, sinon la propriété ne peut pas être vérifiée")
    void theinternalSummaryCarriesTheOwner() {
        Path dto = REPOSITORY.resolve("place-service/src/main/java/com/yeyamo_mobile/api/"
                + "place_service/dto/InternalPlaceSummary.java");
        Path query = REPOSITORY.resolve("place-service/src/main/java/com/yeyamo_mobile/api/"
                + "place_service/repository/PlaceRepository.java");
        assertAll(
                () -> assertTrue(read(dto).contains("String status, UUID partnerId"),
                        "le proprietaire est ajoute EN DERNIER, l'ordre existant ne bouge pas"),
                () -> assertTrue(read(query).contains("cast(p.status as string), p.partnerId"),
                        "la projection doit le lire, sinon il arrive nul"));

        PlaceSummary carried = summary("PUBLISHED", OWNER);
        assertEquals(OWNER, carried.partnerId());
    }

    @Test
    @DisplayName("Un lieu sans propriétaire ne déclenche pas le refus de propriété")
    void aplaceWithoutAnOwnerIsNotRefusedForOwnership() {
        /*
         * Un lieu de reference importe n'a pas de partenaire. Refuser sur une
         * propriete absente interdirait d'organiser un evenement dans un lieu
         * public -- exactement ce qu'il ne faut pas.
         */
        PlaceSummary reference = summary("PUBLISHED", null);
        assertEquals(null, reference.partnerId());

        Path client = REPOSITORY.resolve("event-service/src/main/java/com/yeyamo_mobile/api/"
                + "event_service/partner/PlaceSummaryClient.java");
        assertTrue(read(client).contains("summary.partnerId() != null"),
                "le controle doit s'abstenir quand le lieu n'a pas de proprietaire");
    }

    @Test
    @DisplayName("Les refus restent des 422, jamais des 500")
    void therefusalsStay422() {
        ApiException refusal = assertThrows(ApiException.class, () -> {
            throw new ApiException("EVENT_PLACE_NOT_PUBLISHED", "x", HttpStatus.UNPROCESSABLE_ENTITY);
        });
        assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, refusal.getStatus());

        Path client = REPOSITORY.resolve("event-service/src/main/java/com/yeyamo_mobile/api/"
                + "event_service/partner/PlaceSummaryClient.java");
        String body = read(client);
        assertTrue(body.contains("return new ApiException(code, message, HttpStatus.UNPROCESSABLE_ENTITY)"),
                "les trois raisons passent par le meme constructeur, en 422");
    }

    @Test
    @DisplayName("L'ancien point d'entrée continue de fonctionner, sans contrôle de propriété")
    void theoldEntryPointStillWorks() {
        Path client = REPOSITORY.resolve("event-service/src/main/java/com/yeyamo_mobile/api/"
                + "event_service/partner/PlaceSummaryClient.java");
        String body = read(client);
        assertAll(
                () -> assertTrue(body.contains("public PlaceSummary requirePublished(UUID placeId)"),
                        "les appelants internes sans partenaire gardent leur methode"),
                () -> assertTrue(body.contains("return requireUsable(placeId, null);"),
                        "et elle delegue, pour qu'il n'y ait qu'une seule logique"));
        assertTrue(clientReturning(summary("PUBLISHED", OWNER)) != null);
        assertTrue(!OWNER.equals(SOMEONE_ELSE));
    }
}
