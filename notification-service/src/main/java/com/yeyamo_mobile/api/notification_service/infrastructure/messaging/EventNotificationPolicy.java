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
    /**
     * CP 8.2. Resout le nom de la personne a l'origine de l'action.
     *
     * <p>Facultatif : les tests construisent cette politique sans lui, et le nom
     * retombe alors sur {@code ActorNameResolver.UNKNOWN_ACTOR}. C'est le meme
     * comportement qu'un service d'identites injoignable -- jamais un
     * identifiant.</p>
     */
    private final ActorNameResolver actorNames;

    public EventNotificationPolicy(ObjectMapper mapper) {
        this(mapper, null, null);
    }

    public EventNotificationPolicy(ObjectMapper mapper, ContentOwnerClient contentOwners) {
        this(mapper, contentOwners, null);
    }

    @Autowired
    public EventNotificationPolicy(ObjectMapper mapper, ContentOwnerClient contentOwners,
            @org.springframework.beans.factory.annotation.Autowired(required = false) ActorNameResolver actorNames) {
        this.mapper = mapper;
        this.contentOwners = contentOwners;
        this.actorNames = actorNames;
    }

    /**
     * Le champ qui porte l'AUTEUR de l'action, evenement par evenement (CP 8.1).
     *
     * <p>Chaque producteur le nomme a sa facon -- {@code senderId},
     * {@code followerAuthUserId}, {@code actorId} -- et c'est la premiere raison
     * pour laquelle les modeles affichaient un identifiant : il n'y avait aucun
     * endroit ou cette correspondance etait ecrite.</p>
     */
    private static String[] actorFieldsFor(String eventType) {
        return switch (eventType) {
            case "messaging.message.sent" -> new String[] { "senderId" };
            case "social.followed" -> new String[] { "followerAuthUserId" };
            // `interaction.like.added` et `interaction.post.shared` portent
            // `userId` ; `interaction.comment.created` porte `authorId`.
            case "interaction.like.added", "interaction.post.shared" -> new String[] { "userId", "authorId" };
            case "interaction.comment.created" -> new String[] { "authorId", "userId" };
            default -> null;
        };
    }

    /**
     * Le nom a afficher pour cette charge utile, ou {@code null} si l'evenement
     * n'a pas d'auteur a nommer.
     *
     * <p>Preference 1 : l'evenement porte deja un nom. Preference 2 : on le
     * resout. Repli : « Quelqu'un » -- jamais un identifiant, et la notification
     * part quand meme.</p>
     */
    private String actorNameFor(String eventType, JsonNode payload) {
        String carried = first(payload, "actorDisplayName", "senderDisplayName", "displayName");
        if (carried != null) return carried;
        String[] fields = actorFieldsFor(eventType);
        if (fields == null) return null;
        String actorId = first(payload, fields);
        if (actorId == null || actorId.isBlank()) return ActorNameResolver.UNKNOWN_ACTOR;
        return actorNames == null ? ActorNameResolver.UNKNOWN_ACTOR : actorNames.nameOf(actorId);
    }

    /**
     * Un evenement REJOUE ne notifie personne (CP 3, verification de Daryl).
     *
     * <p>Les rattrapages republient l'etat de tous les dossiers pour que les
     * projections -- role, certification, statut -- se remettent a jour. Ce sont
     * de vieux faits, pas des nouvelles : les rendre en notification enverrait un
     * message a chaque partenaire a chaque redeploiement portant un rattrapage.</p>
     *
     * <p>La regle est GENERALE, et non un correctif par type : tout producteur
     * qui marque un evenement {@code replay: true} est ignore ici, aujourd'hui
     * comme pour les rattrapages a venir. Les projections, elles, ne regardent pas
     * ce champ et continuent de s'appliquer -- c'est tout l'interet d'un marqueur
     * plutot que d'un evenement supprime.</p>
     */
    static boolean isReplay(JsonNode event) {
        return event.path("payload").path("replay").asBoolean(false)
                || event.path("replay").asBoolean(false);
    }

    public List<NotificationIntent> map(JsonNode event) {
        String eventType = required(event, "eventType");
        if (isReplay(event)) {
            return List.of();
        }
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
                text(payload, "email"), variables(eventType, notificationType, payload),
                data(notificationType, payload)));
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
                result.add(new NotificationIntent(eventId, notificationType, userId, null, variables,
                        data(notificationType, payload)));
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
        /*
         * CP 8.3. Un message de GROUPE a son propre libelle : « Daryl a ecrit
         * dans <nom du groupe> ». Le type de notification change donc, pour que
         * le modele du groupe soit choisi -- l'evenement, lui, reste le meme.
         * Sans titre de groupe, on retombe sur le libelle ordinaire : mieux vaut
         * « Daryl vous a envoye un message » qu'une phrase a trou.
         */
        boolean group = "GROUP".equals(text(payload, "conversationType"))
                && text(payload, "conversationTitle") != null
                && !text(payload, "conversationTitle").isBlank();
        String notificationType = group ? "messaging.group.message.sent" : "messaging.message.sent";
        Map<String, String> variables = variables("messaging.message.sent", notificationType, payload);
        List<NotificationIntent> result = new ArrayList<>();
        for (JsonNode recipient : recipients) {
            if (!recipient.asText().isBlank()) {
                result.add(new NotificationIntent(eventId, notificationType, recipient.asText(), null,
                        variables, data(notificationType, payload)));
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
            // T2-C 6.1 : ajout a l'equipe de controle d'un evenement.
            case "ticket.staff.invited" -> "EVENT_STAFF_INVITED";
            // T2-C 8.1 : le rappel J-2 d'un billet.
            case "ticket.reminder.due" -> "TICKET_REMINDER";
            // T2-D 5.1 : l'invitation adressee a quelqu'un qui n'a pas de compte.
            case "ticket.staff.invitation_pending" -> "EVENT_STAFF_INVITATION_PENDING";
            /*
             * F6.1. LE BILLET CONFIRME.
             *
             * <p>`ticket.issued` n'etait mappe NULLE PART : `notificationType`
             * rendait null, et aucune notification n'etait creee -- ni dans
             * l'application, ni par courriel. Obtenir un billet ne produisait
             * donc rien du tout.</p>
             *
             * <p>Le nom est TICKET_CONFIRMED, et non TICKET_PURCHASED : un billet
             * gratuit n'est pas achete. C'est aussi le nom deja inscrit dans
             * `EmailPolicy.IMMEDIATE`, qui autorise le courriel immediat.</p>
             */
            case "ticket.issued" -> "TICKET_CONFIRMED";
            default -> eventType.startsWith("ArtworkOrder") ? "ARTWORK_ORDER_UPDATED" : null;
        };
    }

    private String recipientFor(String eventType, JsonNode payload) {
        return switch (eventType) {
            case "user.created", "user.role_added", "user.password_changed" -> required(payload, "userId");
            // F6.1 : ticket-service porte desormais `userId` dans la charge utile.
            case "ticket.issued" -> required(payload, "userId");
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
            // Le destinataire est le compte ajoute, jamais le partenaire qui ajoute.
            case "ticket.staff.invited", "ticket.reminder.due" -> required(payload, "userId");
            /*
             * T2-D 5.1. Il n'y a PAS de compte : l'identifiant de l'invitation
             * tient lieu de destinataire, et c'est l'adresse portee par
             * l'evenement qui recoit le courriel -- `NotificationPreference.defaults`
             * la prend justement de la. La notification dans l'application qui en
             * resulte n'est lisible par personne, et c'est assume : le canal qui
             * compte ici est le courriel.
             */
            case "ticket.staff.invitation_pending" -> required(payload, "invitationId");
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
        /*
         * AP 3.1. Cette ligne posait `message = notificationType`. Comme le modele
         * de repli `default` a pour corps {{message}}, tout type sans modele
         * affichait son CODE a l'ecran -- c'est la cause exacte des captures
         * BOOKING_CONFIRMED et EVENT_REGISTRATION_RECEIVED. Pire, elle etait un
         * `putIfAbsent` POSE EN PREMIER : le repli bien meilleur de
         * `NotificationApplicationService` (le corps rendu dans l'application) ne
         * pouvait donc jamais s'appliquer. Le repli vit desormais la-bas, en texte
         * lisible. Ne pas la remettre.
         */
        /*
         * CP 8.2. `actorName` est la variable que les modeles utilisent desormais,
         * a la place de `senderId` et de `userId`. Elle vaut toujours un nom
         * lisible -- « Quelqu'un » au pire --, jamais un identifiant, pour qu'un
         * modele ne puisse plus en afficher un par inadvertance.
         */
        String actorName = actorNameFor(eventType, payload);
        if (actorName != null) variables.put("actorName", actorName);
        return variables;
    }

    /**
     * Ce que la notification a le droit de porter (AP 1.3).
     *
     * <p><strong>Ce que faisait cette methode.</strong> Elle s'appelait
     * {@code serialize} et recopiait la charge utile ENTIERE de l'evenement dans
     * {@code notifications.data_json}, quel que soit le type. Tout ce qu'un service
     * producteur y mettait arrivait donc dans la notification -- rendue par
     * {@code GET /api/v1/notifications} et poussee telle quelle sur l'appareil.
     * {@code AuthEventOutbox.userCreated:50-51} met {@code email} et {@code phone}
     * dans {@code user.created} : les deux partaient en clair chez Expo, puis chez
     * Apple ou Google.</p>
     *
     * <p>La liste blanche vit dans {@link NotificationDataWhitelist}, type par
     * type, et un type inconnu de cette version retombe sur le strict minimum.</p>
     */
    private String data(String notificationType, JsonNode payload) {
        try {
            return mapper.writeValueAsString(
                    NotificationDataWhitelist.filter(notificationType, payload, mapper));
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
