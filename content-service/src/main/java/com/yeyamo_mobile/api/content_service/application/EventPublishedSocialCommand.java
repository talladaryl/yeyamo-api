package com.yeyamo_mobile.api.content_service.application;

import java.time.Instant;
import java.util.UUID;

/** Validated command derived from a real event-service `event.published` event. */
public record EventPublishedSocialCommand(
        UUID sourceEventId,
        UUID eventId,
        String organizerUserId,
        String title,
        String description,
        Instant startAt,
        Instant endAt,
        boolean publicEvent,
        UUID coverMediaId,
        boolean publishToFeed,
        boolean publishToStory,
        String countryCode,
        String languageCode,
        String correlationId,
        /**
         * {@code OUTING} ou {@code EVENT}, tel qu'event-service le pose depuis T2-C.
         *
         * <p>Nul pour un message anterieur : la publication garde alors le libelle
         * d'avant, « Voir l'evenement ». Aucune regression.</p>
         */
        String activityKind,
        /**
         * TOUTE la galerie de l'evenement, dans l'ordre (F1.6).
         *
         * <p>Vide pour un message d'avant F1.6 : la publication retombe alors sur
         * la seule couverture, comme avant. Ajout en fin de record.</p>
         */
        java.util.List<UUID> mediaIds) {

    /** Forme sans le type d'activite, pour les appelants d'avant T2-C. */
    public EventPublishedSocialCommand(UUID sourceEventId, UUID eventId, String organizerUserId, String title,
            String description, Instant startAt, Instant endAt, boolean publicEvent, UUID coverMediaId,
            boolean publishToFeed, boolean publishToStory, String countryCode, String languageCode,
            String correlationId) {
        this(sourceEventId, eventId, organizerUserId, title, description, startAt, endAt, publicEvent,
                coverMediaId, publishToFeed, publishToStory, countryCode, languageCode, correlationId, null);
    }

    /** Forme sans la galerie, pour les appelants d'avant F1.6. */
    public EventPublishedSocialCommand(UUID sourceEventId, UUID eventId, String organizerUserId, String title,
            String description, Instant startAt, Instant endAt, boolean publicEvent, UUID coverMediaId,
            boolean publishToFeed, boolean publishToStory, String countryCode, String languageCode,
            String correlationId, String activityKind) {
        this(sourceEventId, eventId, organizerUserId, title, description, startAt, endAt, publicEvent,
                coverMediaId, publishToFeed, publishToStory, countryCode, languageCode, correlationId,
                activityKind, java.util.List.of());
    }

    /**
     * La galerie a attacher, couverture en premier et sans doublon (F1.6).
     *
     * <p>La couverture est remise en tete meme si le message ne l'a pas mise la :
     * c'est elle qui decide du cadre du carrousel, donc sa position n'est pas
     * negociable. Un message sans galerie rend la seule couverture.</p>
     */
    public java.util.List<UUID> orderedMediaIds() {
        java.util.LinkedHashSet<UUID> ordered = new java.util.LinkedHashSet<>();
        if (coverMediaId != null) {
            ordered.add(coverMediaId);
        }
        for (UUID mediaId : mediaIds == null ? java.util.List.<UUID>of() : mediaIds) {
            if (mediaId != null) {
                ordered.add(mediaId);
            }
        }
        return java.util.List.copyOf(ordered);
    }

    public boolean hasRequestedTarget() {
        return publishToFeed || publishToStory;
    }

    /**
     * La legende de la publication automatique, sans aucun lien (H2 2.2).
     *
     * <p><strong>Ce qui se passait.</strong> Une URL apparaissait en bas du texte
     * des publications d'evenement dans le fil. Aucun code ne l'AJOUTE -- ni ici,
     * ni a l'affichage : le fil rend {@code post.caption} tel quel. Elle vient
     * donc de la description meme de l'evenement, que l'organisateur a saisie --
     * billetterie externe, page Facebook, lien WhatsApp.</p>
     *
     * <p><strong>Pourquoi la retirer ici.</strong> Dans le fil, le bouton
     * d'action suffit : il mene a la page de l'evenement, d'ou l'on prend un
     * billet. Une URL en clair y est au mieux inutile, au pire une sortie de
     * l'application vers une billetterie que YeYamo ne controle pas -- sur une
     * surface ou rien ne la verifie.</p>
     *
     * <p><strong>Ce qui ne change PAS.</strong> La description de l'EVENEMENT
     * lui-meme n'est pas touchee : sa page continue de l'afficher en entier, lien
     * compris. Seule la copie publiee dans le fil est nettoyee, et seulement a sa
     * creation -- une legende corrigee a la main par la suite n'est pas filtree,
     * c'est alors un choix de son auteur.</p>
     *
     * <p>Le titre sert de repli quand la description ne laisse plus rien : une
     * publication sans legende du tout serait pire qu'un titre.</p>
     */
    public String socialCaption() {
        String fromDescription = withoutLinks(description);
        if (fromDescription != null && !fromDescription.isBlank()) {
            return fromDescription;
        }
        String fromTitle = withoutLinks(title);
        return fromTitle == null || fromTitle.isBlank() ? null : fromTitle;
    }

    /**
     * Les liens d'un texte, retires.
     *
     * <p>Trois formes, parce que les trois se tapent : {@code https://x.cm},
     * {@code www.x.cm} et {@code x.cm/page} -- cette derniere seulement avec un
     * chemin, sans quoi « Rendez-vous a 18h. Merci. » perdrait « 18h. Merci ».
     * Une adresse e-mail n'est pas un lien et reste intacte.</p>
     *
     * <p>Les espaces et les lignes vides que le retrait laisse derriere lui sont
     * refermes : une legende ne doit pas finir sur un blanc, ni garder le tiret
     * d'une puce dont le lien etait tout le contenu.</p>
     */
    static String withoutLinks(String text) {
        if (text == null || text.isBlank()) {
            return text == null ? null : text.trim();
        }
        String cleaned = text
                .replaceAll("(?i)\\b(?:https?|ftp)://\\S+", " ")
                .replaceAll("(?i)\\bwww\\.\\S+", " ")
                .replaceAll("(?i)(?<![\\w@.])[\\w-]+(?:\\.[\\w-]+)*\\.[a-z]{2,}/\\S*", " ");
        cleaned = cleaned.replaceAll("[ \\t]{2,}", " ");
        StringBuilder out = new StringBuilder();
        for (String line : cleaned.split("\\R", -1)) {
            String trimmed = line.strip();
            // Une ligne devenue une puce vide -- « - », « • », « * » -- n'est plus
            // une ligne : c'est le reste d'un lien efface.
            if (trimmed.matches("^[-*\u2022\u2013\u2014:]+$")) {
                trimmed = "";
            }
            out.append(trimmed).append('\n');
        }
        return out.toString().replaceAll("\n{3,}", "\n\n").strip();
    }
}
