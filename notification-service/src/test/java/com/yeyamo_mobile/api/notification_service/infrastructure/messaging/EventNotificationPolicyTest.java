package com.yeyamo_mobile.api.notification_service.infrastructure.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;

class EventNotificationPolicyTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private final EventNotificationPolicy policy = new EventNotificationPolicy(mapper);

    @Test
    void mapsUserCreatedRecipientAndEmail() throws Exception {
        UUID id = UUID.randomUUID();
        var result = policy.map(mapper.readTree("{\"eventId\":\"" + id
                + "\",\"eventType\":\"user.created\",\"eventVersion\":1,\"payload\":{\"userId\":\"42\",\"email\":\"u@test.io\"}}"));
        assertEquals(1, result.size());
        assertEquals("42", result.getFirst().recipientId());
        assertEquals("u@test.io", result.getFirst().email());
    }

    @Test
    void mapsPartnerDecisionToOwner() throws Exception {
        var result = policy.map(mapper.readTree("{\"eventId\":\"" + UUID.randomUUID()
                + "\",\"eventType\":\"partner.approved\",\"eventVersion\":1,\"payload\":{\"ownerUserId\":\"7\",\"legalName\":\"Travel Co\"}}"));
        assertEquals("7", result.getFirst().recipientId());
    }

    /**
     * Suspension et reintegration suivent le meme chemin que les autres decisions :
     * le destinataire est le responsable du dossier, et le motif voyage avec
     * l'evenement pour que le message puisse le citer.
     */
    @Test
    void mapsPartnerSuspensionToOwnerWithTheReason() throws Exception {
        var result = policy.map(mapper.readTree("{\"eventId\":\"" + UUID.randomUUID()
                + "\",\"eventType\":\"partner.suspended\",\"eventVersion\":1,\"payload\":{"
                + "\"ownerUserId\":\"7\",\"legalName\":\"Travel Co\",\"status\":\"SUSPENDED\","
                + "\"reason\":\"Documents expires\",\"link\":\"/partner/profile\"}}"));
        assertEquals(1, result.size());
        assertEquals("partner.suspended", result.getFirst().eventType());
        assertEquals("7", result.getFirst().recipientId());
        assertEquals("Documents expires", result.getFirst().variables().get("reason"));
        assertEquals("/partner/profile", result.getFirst().variables().get("link"));
    }

    @Test
    void mapsPartnerReinstatementToOwner() throws Exception {
        var result = policy.map(mapper.readTree("{\"eventId\":\"" + UUID.randomUUID()
                + "\",\"eventType\":\"partner.reinstated\",\"eventVersion\":1,\"payload\":{"
                + "\"ownerUserId\":\"7\",\"status\":\"APPROVED\",\"reason\":\"Dossier regularise\"}}"));
        assertEquals("partner.reinstated", result.getFirst().eventType());
        assertEquals("7", result.getFirst().recipientId());
    }

    /** Le changement de statut est consomme par les services, pas notifie deux fois. */
    @Test
    void doesNotNotifyOnTheStatusProjectionEvent() throws Exception {
        var result = policy.map(mapper.readTree("{\"eventId\":\"" + UUID.randomUUID()
                + "\",\"eventType\":\"partner.status_changed\",\"eventVersion\":1,\"payload\":{"
                + "\"partnerId\":\"" + UUID.randomUUID() + "\",\"ownerUserId\":\"7\",\"status\":\"SUSPENDED\"}}"));
        assertEquals(0, result.size());
    }

    @Test
    void mapsMessagingRecipientsIndividually() throws Exception {
        var result = policy.map(mapper.readTree("{\"eventId\":\"" + UUID.randomUUID()
                + "\",\"eventType\":\"messaging.message.sent\",\"eventVersion\":1,\"payload\":{\"recipientIds\":[\"bob\",\"carol\"],\"bodyPreview\":\"Bonjour\"}}"));
        assertEquals(2, result.size());
        assertEquals("bob", result.get(0).recipientId());
        assertEquals("carol", result.get(1).recipientId());
    }

    @Test
    void ignoresEventsWithoutNotificationRule() throws Exception {
        assertTrue(policy.map(mapper.readTree("{\"eventId\":\"" + UUID.randomUUID()
                + "\",\"eventType\":\"content.post.updated\",\"eventVersion\":1,\"payload\":{}}")).isEmpty());
    }

    @Test
    void rejectsUnsupportedVersion() throws Exception {
        var event = mapper.readTree("{\"eventId\":\"" + UUID.randomUUID()
                + "\",\"eventType\":\"user.created\",\"eventVersion\":2,\"payload\":{\"userId\":\"1\"}}");
        assertThrows(IllegalArgumentException.class, () -> policy.map(event));
    }

    @Test
    void mapsCultureAndArtworkEventsToThePublishedNotificationTypes() throws Exception {
        var culture = policy.map(mapper.readTree("{\"eventId\":\"" + UUID.randomUUID()
                + "\",\"eventType\":\"CultureContributionApproved\",\"eventVersion\":1,\"payload\":{\"contributorId\":\"creator-1\"}}"));
        var order = policy.map(mapper.readTree("{\"eventId\":\"" + UUID.randomUUID()
                + "\",\"eventType\":\"ArtworkOrderCreated\",\"eventVersion\":1,\"payload\":{\"artisanPartnerId\":\"artisan-1\"}}"));
        var follow = policy.map(mapper.readTree("{\"eventId\":\"" + UUID.randomUUID()
                + "\",\"eventType\":\"ArtisanFollowed\",\"eventVersion\":1,\"payload\":{\"targetId\":\"artisan-2\"}}"));

        assertEquals("CULTURE_CONTRIBUTION_APPROVED", culture.getFirst().eventType());
        assertEquals("ARTWORK_ORDER_CREATED", order.getFirst().eventType());
        assertEquals("ARTISAN_FOLLOWED", follow.getFirst().eventType());
    }

    @Test
    void mapsPlaceSuggestionDecisionToSubmittingUser() throws Exception {
        var result = policy.map(mapper.readTree("{\"eventId\":\"" + UUID.randomUUID()
                + "\",\"eventType\":\"place.suggestion.approved\",\"eventVersion\":1,\"payload\":{\"userId\":\"creator-1\",\"name\":\"Musée\"}}"));

        assertEquals(1, result.size());
        assertEquals("PLACE_SUGGESTION_APPROVED", result.getFirst().eventType());
        assertEquals("creator-1", result.getFirst().recipientId());
    }

    @Test
    void mapsBookingConfirmationToTheBookingOwner() throws Exception {
        var result = policy.map(mapper.readTree("{\"eventId\":\"" + UUID.randomUUID()
                + "\",\"eventType\":\"booking.confirmed\",\"eventVersion\":1,\"payload\":{\"userId\":\"traveller-1\",\"bookingId\":\"b-1\"}}"));

        assertEquals(1, result.size());
        assertEquals("BOOKING_CONFIRMED", result.getFirst().eventType());
        assertEquals("traveller-1", result.getFirst().recipientId());
    }

    @Test
    void mapsTargetedEventCancellationWithoutBroadcasting() throws Exception {
        var result = policy.map(mapper.readTree("{\"eventId\":\"" + UUID.randomUUID()
                + "\",\"eventType\":\"event.participants.cancelled\",\"eventVersion\":1,\"payload\":{\"recipientIds\":[\"one\",\"two\",\"one\"],\"title\":\"Sortie\"}}"));

        assertEquals(2, result.size());
        assertEquals("one", result.get(0).recipientId());
        assertEquals("two", result.get(1).recipientId());
    }
}
