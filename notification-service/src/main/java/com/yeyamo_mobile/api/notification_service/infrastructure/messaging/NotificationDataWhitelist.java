package com.yeyamo_mobile.api.notification_service.infrastructure.messaging;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Les champs qu'une notification a le droit de porter, type par type (AP 1.3).
 *
 * <p><strong>Ce que faisait le code.</strong>
 * {@code EventNotificationPolicy} appelait {@code serialize(payload)} aux trois
 * points de construction d'une intention ({@code :128}, {@code :148},
 * {@code :179}) : la charge utile ENTIERE de l'evenement etait recopiee dans
 * {@code notifications.data_json}, sans filtre, quel que soit le type. Tout ce
 * qu'un service producteur mettait dans son evenement se retrouvait donc dans la
 * notification -- rendue par {@code GET /api/v1/notifications}, et poussee telle
 * quelle sur l'appareil par {@code PushChannelSender:35}.</p>
 *
 * <p><strong>Le cas le plus net.</strong> {@code AuthEventOutbox.userCreated:50-51}
 * met {@code email} et {@code phone} dans la charge utile de {@code user.created}.
 * Les deux arrivaient donc en clair dans la ligne de notification de bienvenue, et
 * dans la charge utile de la poussee -- c'est-a-dire chez Expo, puis chez Apple ou
 * Google.</p>
 *
 * <p><strong>Pourquoi une liste BLANCHE et non une liste noire.</strong> Une liste
 * noire doit etre mise a jour chaque fois qu'un service producteur ajoute un champ
 * a son evenement, et personne ne le fera : le defaut reviendrait en silence, et
 * c'est exactement ainsi qu'il est arrive. Une liste blanche se trompe dans l'autre
 * sens -- un champ oublie manque a la navigation, ce qui se voit tout de suite et
 * ne divulgue rien.</p>
 *
 * <p><strong>Ce qui decide du contenu de chaque liste.</strong> Ce que
 * l'application LIT reellement : {@code notifications.api.ts:41-72} resout la cible
 * d'une notification a partir de {@code targetId}, {@code targetType},
 * {@code profileId}, {@code followerId}, {@code conversationId}, {@code postId},
 * {@code suggestionId}, {@code canonicalPlaceId}, {@code bookingId} et
 * {@code eventId}. Rien d'autre n'est utilise pour naviguer. Le TEXTE affiche vient
 * du titre et du corps rendus par le modele, jamais de {@code data}.</p>
 *
 * <p><strong>{@code actionUrl} n'est pas dans la liste</strong>, et ce n'est pas un
 * oubli : l'application le lit ({@code notifications.api.ts:86}) mais AUCUN service
 * ne le produit. L'autoriser ouvrirait un champ d'URL libre dans une charge utile
 * de poussee, pour un usage qui n'existe pas.</p>
 */
final class NotificationDataWhitelist {

    /**
     * Le minimum : de quoi ouvrir la bonne page, et rien de plus.
     *
     * <p>C'est aussi la liste d'un type INCONNU de cette version : un type ajoute
     * demain cote producteur ne peut donc pas faire passer un champ nouveau.</p>
     */
    private static final Set<String> MINIMUM = Set.of("targetId", "targetType");

    /**
     * Les champs autorises par type de notification.
     *
     * <p>Les cles sont celles de {@code EventNotificationPolicy.notificationType} :
     * certaines sont le type d'evenement lui-meme (les {@code user.*},
     * {@code social.*}, {@code interaction.*}, {@code partner.*},
     * {@code moderation.*}), les autres un nom de modele en majuscules.</p>
     */
    private static final Map<String, Set<String>> ALLOWED = allowed();

    private NotificationDataWhitelist() {
    }

    private static Map<String, Set<String>> allowed() {
        Map<String, Set<String>> map = new LinkedHashMap<>();

        /*
         * Compte et securite. La charge utile d'auth-service porte `email`,
         * `phone` et `displayName` : RIEN n'est garde. Ces trois notifications
         * n'ont aucune page a ouvrir -- leur texte se suffit.
         */
        map.put("user.created", Set.of());
        map.put("user.role_added", Set.of());
        map.put("user.password_changed", Set.of());

        // Social : le profil a ouvrir.
        map.put("social.followed", Set.of("profileId", "followerId"));

        // Messagerie : la conversation a ouvrir, jamais le texte du message.
        map.put("messaging.message.sent", Set.of("conversationId"));
        map.put("messaging.group.message.sent", Set.of("conversationId"));

        // Interactions : la publication, et le commentaire quand il y en a un.
        map.put("interaction.like.added", Set.of("postId"));
        /*
         * `parentCommentId` ouvre le fil a la bonne reponse. Ce n'est pas une
         * donnee personnelle, et `InteractionNotificationPolicyTest` l'exige
         * depuis avant ce lot -- c'est lui qui a rattrape l'oubli.
         */
        map.put("interaction.comment.created", Set.of("postId", "commentId", "parentCommentId"));
        map.put("interaction.post.shared", Set.of("postId"));

        /*
         * Partenaire. La charge utile porte le dossier complet selon l'etape --
         * raison du refus, informations demandees -- et l'application n'ouvre que
         * la page du partenaire.
         */
        for (String type : new String[] { "partner.submitted", "partner.approved", "partner.rejected",
                "partner.needs_info", "partner.requires_changes", "partner.suspended", "partner.reinstated" }) {
            map.put(type, Set.of("partnerId"));
        }

        // Moderation : le signalement et le contenu vise.
        map.put("moderation.report.approved", Set.of("reportId", "contentId"));
        map.put("moderation.report.rejected", Set.of("reportId", "contentId"));

        /*
         * Suggestion de lieu. La charge utile porte le NOM du lieu propose et,
         * selon le producteur, son adresse : seuls les identifiants restent.
         */
        map.put("PLACE_SUGGESTION_APPROVED", Set.of("suggestionId", "canonicalPlaceId"));
        map.put("PLACE_SUGGESTION_REJECTED", Set.of("suggestionId"));

        // Reservations.
        map.put("BOOKING_CONFIRMED", Set.of("bookingId", "offerId"));
        map.put("BOOKING_CANCELLED", Set.of("bookingId", "offerId"));
        map.put("BOOKING_COMPLETED", Set.of("bookingId", "offerId"));

        /*
         * Evenements et billets. La charge utile d'event-service porte l'adresse
         * exacte et les coordonnees du lieu ({@code EventPublisher:119-123}) :
         * aucune des deux n'entre ici.
         */
        map.put("EVENT_REGISTRATION_RECEIVED", Set.of("eventId", "registrationId"));
        map.put("EVENT_REGISTRATION_CANCELLED", Set.of("eventId", "registrationId"));
        map.put("EVENT_INVITATION", Set.of("eventId", "invitationId"));
        map.put("EVENT_CANCELLED", Set.of("eventId"));
        map.put("EVENT_COMPLETED", Set.of("eventId"));
        map.put("EVENT_STAFF_INVITED", Set.of("eventId", "invitationId"));
        map.put("EVENT_STAFF_INVITATION_PENDING", Set.of("eventId", "invitationId"));
        map.put("TICKET_REMINDER", Set.of("eventId", "ticketId"));

        // Culture et artisanat.
        map.put("CULTURE_CONTRIBUTION_APPROVED", Set.of("contentId", "contributionId"));
        map.put("CULTURE_CONTRIBUTION_REJECTED", Set.of("contentId", "contributionId"));
        map.put("TRANSLATION_VERIFIED", Set.of("contentId", "translationId"));
        map.put("CHALLENGE_STARTED", Set.of("challengeId"));
        map.put("CHALLENGE_RESULT", Set.of("challengeId"));
        map.put("ARTWORK_LIKED", Set.of("artworkId"));
        map.put("ARTWORK_SOLD", Set.of("artworkId", "orderId"));
        map.put("ARTWORK_ORDER_CREATED", Set.of("artworkId", "orderId"));
        map.put("ARTWORK_ORDER_UPDATED", Set.of("artworkId", "orderId"));
        map.put("ARTISAN_FOLLOWED", Set.of("artisanId", "artisanPartnerId"));
        map.put("AUTHENTICITY_VERIFIED", Set.of("artworkId", "artisanId"));

        // Resume de reactivation : construit par ReengagementDigestService, deja
        // reduit a un type et un compte. Passe par la meme regle, par uniformite.
        map.put("REENGAGEMENT_DIGEST", Set.of("type", "count"));

        return Map.copyOf(map);
    }

    /**
     * La charge utile reduite aux champs autorises pour ce type.
     *
     * <p>Les valeurs qui ne sont ni un texte, ni un nombre, ni un booleen sont
     * ecartees : un objet ou un tableau pourrait contenir n'importe quoi sous une
     * cle autorisee, et la liste blanche ne porte que sur le premier niveau.</p>
     *
     * @param notificationType le type, tel que {@code notificationType(eventType)} le rend
     * @param payload          la charge utile de l'evenement, telle qu'elle arrive
     * @return un objet JSON ne portant que les champs autorises ; jamais {@code null}
     */
    static ObjectNode filter(String notificationType, JsonNode payload, com.fasterxml.jackson.databind.ObjectMapper mapper) {
        ObjectNode result = mapper.createObjectNode();
        if (payload == null || !payload.isObject()) {
            return result;
        }
        Set<String> allowed = ALLOWED.getOrDefault(notificationType, MINIMUM);
        for (String field : allowed) {
            JsonNode value = payload.get(field);
            if (value == null || value.isNull()) {
                continue;
            }
            if (value.isTextual()) {
                result.put(field, value.asText());
            } else if (value.isNumber()) {
                result.set(field, value);
            } else if (value.isBoolean()) {
                result.put(field, value.asBoolean());
            }
            // Objets et tableaux : ecartes, voir le javadoc.
        }
        return result;
    }

    /** Les types couverts, pour que le test puisse les parcourir tous. */
    static Set<String> coveredTypes() {
        return ALLOWED.keySet();
    }

    /** Les champs autorises pour ce type, ou le minimum. Visible pour le test. */
    static Set<String> allowedFor(String notificationType) {
        return ALLOWED.getOrDefault(notificationType, MINIMUM);
    }
}
