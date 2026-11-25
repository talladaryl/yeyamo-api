package com.yeyamo_mobile.api.notification_service.infrastructure.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.notification_service.application.NotificationIntent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;

/** Maps versioned domain events to the user-facing notification vocabulary. */
@Component
public class EventNotificationPolicy {

    private final ObjectMapper mapper;
    private final ContentOwnerClient contentOwners;

    public EventNotificationPolicy(ObjectMapper mapper) {
        this(mapper, null);
    }

    @Autowired
    public EventNotificationPolicy(ObjectMapper mapper, ContentOwnerClient contentOwners) {
        this.mapper = mapper;
        this.contentOwners = contentOwners;
    }

    public List<NotificationIntent> map(JsonNode event) {
        String eventType = required(event, "eventType");
        if ("messaging.message.sent".equals(eventType)) {
            return messaging(event);
        }
        if (eventType.startsWith("event.participants.")) {
            return targetedEvent(event, eventType);
        }
        String notificationType = notificationType(eventType);
        if (notificationType == null) {
            return List.of();
        }
        UUID eventId = UUID.fromString(required(event, "eventId"));
        if (event.path("eventVersion").asInt(0) != 1) {
            throw new IllegalArgumentException("Unsupported event version");
        }
        JsonNode payload = event.path("payload");
        String recipient = recipientFor(eventType, payload);
        if (recipient == null) {
            return List.of();
        }
        return List.of(new NotificationIntent(eventId, notificationType, recipient,
                text(payload, "email"), variables(eventType, notificationType, payload), serialize(payload)));
    }

    private List<NotificationIntent> targetedEvent(JsonNode event, String eventType) {
        if (event.path("eventVersion").asInt(0) != 1) {
            throw new IllegalArgumentException("Unsupported event version");
        }
        JsonNode recipients = event.path("payload").path("recipientIds");
        if (!recipients.isArray()) {
            throw new IllegalArgumentException("recipientIds is required");
        }
        UUID eventId = UUID.fromString(required(event, "eventId"));
        String notificationType = "event.participants.cancelled".equals(eventType)
                ? "EVENT_CANCELLED" : "EVENT_COMPLETED";
        JsonNode payload = event.path("payload");
        Map<String, String> variables = variables(eventType, notificationType, payload);
        List<NotificationIntent> result = new ArrayList<>();
        for (JsonNode recipient : recipients) {
            String userId = recipient.asText();
            if (!userId.isBlank() && result.stream().noneMatch(intent -> userId.equals(intent.recipientId()))) {
                result.add(new NotificationIntent(eventId, notificationType, userId, null, variables, serialize(payload)));
            }
        }
        return result;
    }

    private List<NotificationIntent> messaging(JsonNode event) {
        UUID eventId = UUID.fromString(required(event, "eventId"));
        if (event.path("eventVersion").asInt(0) != 1) {
            throw new IllegalArgumentException("Unsupported event version");
        }
        JsonNode payload = event.path("payload");
        JsonNode recipients = payload.path("recipientIds");
        if (!recipients.isArray()) {
            throw new IllegalArgumentException("recipientIds is required");
        }
        Map<String, String> variables = variables("messaging.message.sent", "messaging.message.sent", payload);
        List<NotificationIntent> result = new ArrayList<>();
        for (JsonNode recipient : recipients) {
            if (!recipient.asText().isBlank()) {
                result.add(new NotificationIntent(eventId, "messaging.message.sent", recipient.asText(), null,
                        variables, serialize(payload)));
            }
        }
        return result;
    }

    private String notificationType(String eventType) {
        return switch (eventType) {
            case "user.created", "user.role_added", "user.password_changed", "social.followed",
                    "interaction.like.added", "interaction.comment.created", "interaction.post.shared",
                    "partner.submitted", "partner.approved", "partner.rejected", "partner.needs_info",
                    "partner.requires_changes", "partner.suspended", "partner.reinstated",
                    "moderation.report.approved", "moderation.report.rejected" -> eventType;
            case "place.suggestion.approved" -> "PLACE_SUGGESTION_APPROVED";
            case "place.suggestion.rejected" -> "PLACE_SUGGESTION_REJECTED";
            case "CultureContributionApproved", "CultureContentVerified" -> "CULTURE_CONTRIBUTION_APPROVED";
            case "CultureContributionRejected", "CultureContentRejected" -> "CULTURE_CONTRIBUTION_REJECTED";
            case "CultureTranslationVerified", "TranslationVerified" -> "TRANSLATION_VERIFIED";
            case "CultureChallengeJoined", "CultureChallengeStarted", "CultureChallengeSubmitted" -> "CHALLENGE_STARTED";
            case "CultureChallengeCompleted", "CultureChallengeResult", "CultureChallenge.result" -> "CHALLENGE_RESULT";
            case "ArtworkLiked" -> "ARTWORK_LIKED";
            case "ArtworkSold" -> "ARTWORK_SOLD";
            case "ArtworkOrderCreated" -> "ARTWORK_ORDER_CREATED";
            case "ArtisanFollowed" -> "ARTISAN_FOLLOWED";
            case "ArtworkAuthenticityVerified", "ArtisanVerified" -> "AUTHENTICITY_VERIFIED";
            case "booking.confirmed" -> "BOOKING_CONFIRMED";
            case "booking.cancelled" -> "BOOKING_CANCELLED";
            // P5 : une annulation hors delai est une annulation pour la personne
            // qui la recoit. La charge utile porte `amountRetained`, pour que le
            // message puisse dire que l'acompte reste acquis.
            case "booking.cancelled_late" -> "BOOKING_CANCELLED";
            case "booking.completed" -> "BOOKING_COMPLETED";
            case "event.registration.created" -> "EVENT_REGISTRATION_RECEIVED";
            case "event.registration.cancelled" -> "EVENT_REGISTRATION_CANCELLED";
            case "event.invitation.created" -> "EVENT_INVITATION";
            default -> eventType.startsWith("ArtworkOrder") ? "ARTWORK_ORDER_UPDATED" : null;
        };
    }

    private String recipientFor(String eventType, JsonNode payload) {
        return switch (eventType) {
            case "user.created", "user.role_added", "user.password_changed" -> required(payload, "userId");
            case "social.followed" -> required(payload, "followeeAuthUserId");
            case "interaction.like.added", "interaction.post.shared" -> postOwnerUnlessSelf(payload);
            case "interaction.comment.created" -> replyRecipient(payload);
            case "partner.submitted" -> required(payload, "requesterId");
            case "partner.approved", "partner.rejected", "partner.needs_info", "partner.requires_changes",
                    "partner.suspended", "partner.reinstated" -> required(payload, "ownerUserId");
            case "moderation.report.approved", "moderation.report.rejected" -> required(payload, "reporterId");
            case "place.suggestion.approved", "place.suggestion.rejected" -> required(payload, "userId");
            case "CultureContributionApproved", "CultureContributionRejected", "CultureContentVerified", "CultureContentRejected" -> requiredAny(payload, "contributorId", "authorId", "createdBy");
            case "CultureTranslationVerified", "TranslationVerified" -> requiredAny(payload, "translatorId", "proposerId", "authorId");
            case "CultureChallengeJoined", "CultureChallengeStarted", "CultureChallengeSubmitted", "CultureChallengeCompleted", "CultureChallengeResult", "CultureChallenge.result" -> required(payload, "userId");
            case "ArtworkLiked" -> first(payload, "artisanUserId", "artisanId", "artisanPartnerId", "ownerUserId");
            case "ArtworkSold", "ArtworkOrderCreated" -> requiredAny(payload, "artisanUserId", "artisanId", "artisanPartnerId", "ownerUserId");
            case "ArtworkAuthenticityVerified", "ArtisanVerified" -> requiredAny(payload, "artisanUserId", "artisanId", "artisanPartnerId", "partnerId", "claimantId");
            case "ArtisanFollowed" -> requiredAny(payload, "artisanUserId", "artisanId", "artisanPartnerId", "targetId");
            case "booking.confirmed", "booking.cancelled", "booking.cancelled_late", "booking.completed" -> required(payload, "userId");
            case "event.registration.created", "event.registration.cancelled" -> required(payload, "organizerUserId");
            case "event.invitation.created" -> requiredAny(payload, "recipientId", "inviteeUserId", "recipientIds");
            default -> requiredAny(payload, "buyerUserId", "buyerId", "artisanUserId", "artisanId", "artisanPartnerId");
        };
    }

    private String postOwnerUnlessSelf(JsonNode payload) {
        if (contentOwners == null) return null;
        String actor = requiredAny(payload, "userId", "authorId");
        String owner = contentOwners.postOwner(UUID.fromString(required(payload, "postId")));
        return actor.equals(owner) ? null : owner;
    }

    private String replyRecipient(JsonNode payload) {
        String parentAuthor = text(payload, "parentAuthorId");
        if (parentAuthor == null || parentAuthor.isBlank()) return null;
        String actor = required(payload, "authorId");
        return actor.equals(parentAuthor) ? null : parentAuthor;
    }

    private Map<String, String> variables(String eventType, String notificationType, JsonNode payload) {
        Map<String, String> variables = new HashMap<>();
        payload.fields().forEachRemaining(field -> {
            if (field.getValue().isValueNode()) {
                variables.put(field.getKey(), field.getValue().asText());
            }
        });
        variables.put("eventType", eventType);
        variables.put("notificationType", notificationType);
        variables.putIfAbsent("message", notificationType);
        return variables;
    }

    private String serialize(JsonNode payload) {
        try {
            return mapper.writeValueAsString(payload);
        } catch (Exception exception) {
            throw new IllegalArgumentException("Cannot serialize notification data", exception);
        }
    }

    private String requiredAny(JsonNode node, String... fields) {
        String value = first(node, fields);
        if (value != null) return value;
        throw new IllegalArgumentException(String.join(" or ", fields) + " is required");
    }

    private String first(JsonNode node, String... fields) {
        for (String field : fields) {
            String value = text(node, field);
            if (value != null && !value.isBlank()) return value;
        }
        return null;
    }

    private String required(JsonNode node, String field) {
        String value = text(node, field);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " is required");
        }
        return value;
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }
}
