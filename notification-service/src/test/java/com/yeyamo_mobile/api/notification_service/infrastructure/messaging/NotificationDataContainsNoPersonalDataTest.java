package com.yeyamo_mobile.api.notification_service.infrastructure.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * AP 1.3 - Aucune donnee personnelle dans {@code notifications.data}.
 *
 * <p><strong>Ce que faisait le code.</strong>
 * {@code EventNotificationPolicy} appelait {@code serialize(payload)} aux trois
 * points de construction d'une intention : la charge utile ENTIERE de l'evenement
 * etait recopiee dans {@code data_json}, quel que soit le type. Elle etait ensuite
 * rendue par {@code GET /api/v1/notifications} et poussee telle quelle sur
 * l'appareil ({@code PushChannelSender:35}), donc transmise a Expo puis a Apple ou
 * Google.</p>
 *
 * <p><strong>Le cas le plus net.</strong>
 * {@code AuthEventOutbox.userCreated:50-51} met {@code email} et {@code phone} dans
 * la charge utile de {@code user.created}.</p>
 *
 * <p><strong>Comment ce test est construit.</strong> Chaque type couvert recoit une
 * charge utile EMPOISONNEE : tous ses champs legitimes, plus une adresse, un
 * telephone, un courriel, un jeton et une URL signee. Le test verifie qu'aucun des
 * cinq ne survit, pour aucun type -- et il est parametre, donc un type ajoute a la
 * liste est automatiquement eprouve.</p>
 */
class NotificationDataContainsNoPersonalDataTest {

    private final ObjectMapper mapper = new ObjectMapper();

    /** Ce qu'on glisse dans chaque charge utile, et qui ne doit jamais ressortir. */
    private static final List<String> POISON = List.of(
            "address", "exactAddress", "addressLine", "phone", "phoneNumber", "email", "contactEmail",
            "pushToken", "token", "signedUrl", "contentUrl", "actionUrl", "latitude", "longitude",
            "displayName", "bio", "caption", "body", "message", "reason");

    /** Les valeurs qu'on cherche ensuite dans le JSON rendu. */
    private static final String POISON_TEXT = "Carrefour Mvan, face a la station";
    private static final String POISON_PHONE = "+237650000000";
    private static final String POISON_EMAIL = "daryl@example.cm";
    private static final String POISON_TOKEN = "ExponentPushToken[xxxxxxxxxxxxxxxxxxxxxx]";
    private static final String POISON_URL = "https://r2.example.com/o/abc?X-Amz-Signature=deadbeef";

    static Set<String> coveredTypes() {
        return NotificationDataWhitelist.coveredTypes();
    }

    @ParameterizedTest(name = "{0} ne porte aucune donnee personnelle")
    @MethodSource("coveredTypes")
    void notypeCarriesPersonalData(String notificationType) throws IOException {
        ObjectNode poisoned = poisonedPayload();

        String json = mapper.writeValueAsString(
                NotificationDataWhitelist.filter(notificationType, poisoned, mapper));

        for (String value : List.of(POISON_TEXT, POISON_PHONE, POISON_EMAIL, POISON_TOKEN, POISON_URL)) {
            assertFalse(json.contains(value),
                    notificationType + " laisse passer « " + value + " » : " + json);
        }
        for (String field : POISON) {
            assertFalse(json.contains("\"" + field + "\""),
                    notificationType + " laisse passer le champ " + field + " : " + json);
        }
    }

    /**
     * Les trois notifications de COMPTE ne portent rien du tout.
     *
     * <p>La charge utile d'auth-service porte le courriel, le telephone et le nom
     * affiche, et aucune de ces trois notifications n'a de page a ouvrir : leur
     * texte se suffit.</p>
     */
    @ParameterizedTest(name = "{0} ne porte aucun champ")
    @org.junit.jupiter.params.provider.ValueSource(strings = {
        "user.created", "user.role_added", "user.password_changed" })
    void accountNotificationsCarryNothing(String notificationType) throws IOException {
        JsonNode filtered = NotificationDataWhitelist.filter(notificationType, poisonedPayload(), mapper);

        assertEquals(0, filtered.size(), "aucun champ n'est utile ici, et le courriel y etait");
    }

    /** Ce dont l'application a besoin pour naviguer est CONSERVE. */
    @Test
    @DisplayName("les identifiants de navigation traversent le filtre")
    void thenavigationIdentifiersPassThroughTheFilter() {
        assertEquals("p-1", NotificationDataWhitelist
                .filter("interaction.like.added", payload("postId", "p-1"), mapper).path("postId").asText());
        assertEquals("c-1", NotificationDataWhitelist
                .filter("messaging.message.sent", payload("conversationId", "c-1"), mapper)
                .path("conversationId").asText());
        assertEquals("b-1", NotificationDataWhitelist
                .filter("BOOKING_CONFIRMED", payload("bookingId", "b-1"), mapper).path("bookingId").asText());
        assertEquals("e-1", NotificationDataWhitelist
                .filter("EVENT_INVITATION", payload("eventId", "e-1"), mapper).path("eventId").asText());
        assertEquals("s-1", NotificationDataWhitelist
                .filter("PLACE_SUGGESTION_REJECTED", payload("suggestionId", "s-1"), mapper)
                .path("suggestionId").asText());
    }

    /**
     * Un type INCONNU de cette version retombe sur le strict minimum.
     *
     * <p>C'est la garantie qui compte dans le temps : un service producteur qui
     * ajoute un type demain ne peut pas faire passer un champ nouveau sans qu'on
     * l'ait inscrit ici.</p>
     */
    @Test
    @DisplayName("un type inconnu ne laisse passer que la cible")
    void anunknownTypeOnlyLetsTheTargetThrough() throws IOException {
        ObjectNode poisoned = poisonedPayload();
        poisoned.put("targetId", "x-1");
        poisoned.put("targetType", "post");

        JsonNode filtered = NotificationDataWhitelist.filter("UN_TYPE_QUI_N_EXISTE_PAS", poisoned, mapper);

        assertEquals(2, filtered.size());
        assertEquals("x-1", filtered.path("targetId").asText());
        assertEquals("post", filtered.path("targetType").asText());
        assertFalse(mapper.writeValueAsString(filtered).contains(POISON_EMAIL));
    }

    /**
     * Un objet ou un tableau sous une cle AUTORISEE est ecarte.
     *
     * <p>La liste blanche ne porte que sur le premier niveau : laisser passer un
     * objet imbrique reviendrait a ne rien filtrer du tout en dessous.</p>
     */
    @Test
    @DisplayName("un objet imbrique sous une cle autorisee est ecarte")
    void anestedObjectUnderAnAllowedKeyIsDropped() throws IOException {
        ObjectNode payload = mapper.createObjectNode();
        ObjectNode nested = payload.putObject("postId");
        nested.put("email", POISON_EMAIL);

        JsonNode filtered = NotificationDataWhitelist.filter("interaction.like.added", payload, mapper);

        assertEquals(0, filtered.size());
        assertFalse(mapper.writeValueAsString(filtered).contains(POISON_EMAIL));
    }

    @Test
    @DisplayName("une charge utile absente ou non objet rend un objet vide")
    void anabsentOrNonObjectPayloadGivesAnEmptyObject() {
        assertEquals(0, NotificationDataWhitelist.filter("user.created", null, mapper).size());
        assertEquals(0, NotificationDataWhitelist
                .filter("user.created", mapper.getNodeFactory().textNode("texte"), mapper).size());
    }

    // ---- La preuve de bout en bout ----------------------------------------------

    /**
     * La politique entiere, sur un evenement REEL.
     *
     * <p>C'est la verification qui rougit sur le code d'avant : la charge utile de
     * {@code user.created} porte {@code email} et {@code phone}
     * ({@code AuthEventOutbox:50-51}), et {@code serialize(payload)} les recopiait
     * dans {@code data_json}.</p>
     */
    @Test
    @DisplayName("user.created ne laisse ni courriel ni telephone dans data")
    void usercreatedLeavesNeitherEmailNorPhoneInData() throws Exception {
        EventNotificationPolicy policy = new EventNotificationPolicy(mapper);
        String event = "{\"eventId\":\"" + java.util.UUID.randomUUID()
                + "\",\"eventType\":\"user.created\",\"eventVersion\":1,\"payload\":{"
                + "\"userId\":\"42\",\"displayName\":\"Daryl\",\"email\":\"" + POISON_EMAIL
                + "\",\"phone\":\"" + POISON_PHONE + "\",\"status\":\"ACTIVE\"}}";

        var intents = policy.map(mapper.readTree(event));

        assertEquals(1, intents.size());
        String data = intents.getFirst().dataJson();
        assertFalse(data.contains(POISON_EMAIL), "le courriel ne doit pas entrer dans data : " + data);
        assertFalse(data.contains(POISON_PHONE), "ni le telephone : " + data);
        assertFalse(data.contains("Daryl"), "ni le nom affiche : " + data);
        assertEquals("{}", data, "cette notification n'a aucune page a ouvrir");
        // Le COURRIEL de destination, lui, reste : c'est par la que part le message.
        assertEquals(POISON_EMAIL, intents.getFirst().email(),
                "l'adresse de destination n'est pas une donnee de la notification");
    }

    /** Une invitation garde de quoi ouvrir l'evenement, et rien d'autre. */
    @Test
    @DisplayName("une invitation garde l'identifiant de l'evenement, pas son adresse")
    void aninvitationKeepsTheEventIdentifierNotItsAddress() throws Exception {
        EventNotificationPolicy policy = new EventNotificationPolicy(mapper);
        String event = "{\"eventId\":\"" + java.util.UUID.randomUUID()
                + "\",\"eventType\":\"event.invitation.created\",\"eventVersion\":1,\"payload\":{"
                + "\"recipientId\":\"42\",\"eventId\":\"e-1\",\"address\":\"" + POISON_TEXT
                + "\",\"latitude\":3.8765,\"longitude\":11.4982}}";

        var intents = policy.map(mapper.readTree(event));

        String data = intents.getFirst().dataJson();
        assertTrue(data.contains("e-1"), "l'identifiant de l'evenement reste : " + data);
        assertFalse(data.contains(POISON_TEXT), "l'adresse part : " + data);
        assertFalse(data.contains("3.87"), "les coordonnees aussi : " + data);
    }

    // ---- La regle est bien SUR le chemin, pas seulement disponible --------------

    @Test
    @DisplayName("les trois points de construction passent par le filtre")
    void thethreeConstructionPointsGoThroughTheFilter() throws IOException {
        String policy = Files.readString(Path.of(
                "src/main/java/com/yeyamo_mobile/api/notification_service/infrastructure/messaging/"
                        + "EventNotificationPolicy.java"), StandardCharsets.UTF_8).replace("\r\n", "\n");

        assertFalse(policy.contains("serialize(payload)"),
                "la recopie integrale de la charge utile ne doit plus exister");
        assertEquals(3, countOccurrences(policy, "data(notificationType, payload)"),
                "les trois intentions doivent toutes passer par le filtre");
        assertTrue(policy.contains("NotificationDataWhitelist.filter(notificationType, payload, mapper)"),
                "et le filtre doit etre celui de la liste blanche");
    }

    /** Aucune liste n'autorise un champ qui porte une donnee personnelle. */
    @Test
    @DisplayName("aucune liste blanche n'autorise un champ sensible")
    void nowhitelistAllowsASensitiveField() {
        for (String type : NotificationDataWhitelist.coveredTypes()) {
            for (String field : NotificationDataWhitelist.allowedFor(type)) {
                String lower = field.toLowerCase(Locale.ROOT);
                assertFalse(lower.contains("mail") || lower.contains("phone") || lower.contains("address")
                                || lower.contains("token") || lower.contains("url")
                                || lower.contains("latitude") || lower.contains("longitude"),
                        type + " autorise le champ " + field);
            }
        }
    }

    // ---- Outillage ---------------------------------------------------------------

    private ObjectNode poisonedPayload() {
        ObjectNode payload = mapper.createObjectNode();
        // Tous les champs legitimes que les listes blanches peuvent demander.
        for (String field : List.of("targetId", "targetType", "profileId", "followerId", "conversationId",
                "postId", "commentId", "partnerId", "reportId", "contentId", "suggestionId",
                "canonicalPlaceId", "bookingId", "offerId", "eventId", "registrationId", "invitationId",
                "ticketId", "contributionId", "translationId", "challengeId", "artworkId", "orderId",
                "artisanId", "artisanPartnerId", "type")) {
            payload.put(field, field + "-1");
        }
        payload.put("count", 3);
        // Et le poison.
        payload.put("address", POISON_TEXT);
        payload.put("exactAddress", POISON_TEXT);
        payload.put("addressLine", POISON_TEXT);
        payload.put("phone", POISON_PHONE);
        payload.put("phoneNumber", POISON_PHONE);
        payload.put("email", POISON_EMAIL);
        payload.put("contactEmail", POISON_EMAIL);
        payload.put("pushToken", POISON_TOKEN);
        payload.put("token", POISON_TOKEN);
        payload.put("signedUrl", POISON_URL);
        payload.put("contentUrl", POISON_URL);
        payload.put("actionUrl", POISON_URL);
        payload.put("latitude", 3.8765);
        payload.put("longitude", 11.4982);
        payload.put("displayName", POISON_TEXT);
        payload.put("bio", POISON_TEXT);
        payload.put("caption", POISON_TEXT);
        payload.put("body", POISON_TEXT);
        payload.put("message", POISON_TEXT);
        payload.put("reason", POISON_TEXT);
        return payload;
    }

    private ObjectNode payload(String field, String value) {
        ObjectNode payload = mapper.createObjectNode();
        payload.put(field, value);
        return payload;
    }

    private static int countOccurrences(String haystack, String needle) {
        int count = 0;
        int from = 0;
        while (true) {
            int at = haystack.indexOf(needle, from);
            if (at < 0) {
                return count;
            }
            count++;
            from = at + needle.length();
        }
    }
}
