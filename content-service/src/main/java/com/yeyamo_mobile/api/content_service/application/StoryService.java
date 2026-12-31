package com.yeyamo_mobile.api.content_service.application;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.beans.factory.annotation.Autowired;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.yeyamo_mobile.api.content_service.infrastructure.client.UserServiceClient;
import com.yeyamo_mobile.api.content_service.infrastructure.outbox.ContentOutboxPort;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.*;
import com.yeyamo_mobile.api.content_service.domain.model.PostReferenceType;
import com.yeyamo_mobile.api.content_service.interfaces.rest.StoryCaptionStyleRequest;
import com.yeyamo_mobile.shared.country.CountryConfigClient;
import com.yeyamo_mobile.shared.country.CountryConfigClient.CountryFeature;
import com.yeyamo_mobile.shared.geography.GeographicFields;

@Service
public class StoryService {
    private static final Logger log = LoggerFactory.getLogger(StoryService.class);
    
    private final SpringDataStoryRepository storyRepository;
    private final SpringDataStoryViewRepository viewRepository;
    private final UserServiceClient userServiceClient;
    private final ContentOutboxPort outbox;
    private final CountryConfigClient countries;
    private final StoryCreateIdempotencyRepository idempotencyRecords;

    public StoryService(
            SpringDataStoryRepository storyRepository,
            SpringDataStoryViewRepository viewRepository,
            UserServiceClient userServiceClient,
            ContentOutboxPort outbox) {
        this(storyRepository, viewRepository, userServiceClient, outbox, null, null);
    }

    @Autowired
    public StoryService(
            SpringDataStoryRepository storyRepository,
            SpringDataStoryViewRepository viewRepository,
            UserServiceClient userServiceClient,
            ContentOutboxPort outbox,
            CountryConfigClient countries,
            @Autowired(required = false) StoryCreateIdempotencyRepository idempotencyRecords) {
        this.storyRepository = storyRepository;
        this.viewRepository = viewRepository;
        this.userServiceClient = userServiceClient;
        this.outbox = outbox;
        this.countries = countries;
        this.idempotencyRecords = idempotencyRecords;
    }

    /**
     * Les publications, pour verifier une story partagee (C6c P4).
     *
     * <p>Injecte par mutateur et {@code required = false}, comme
     * {@code PostApplicationService.idempotencyRecords} : plusieurs tests
     * construisent ce service positionnellement, et un parametre de plus les
     * casserait. Absent, seules les stories AVEC {@code sharedPostId} sont
     * refusees -- jamais acceptees sans verification.</p>
     */
    private com.yeyamo_mobile.api.content_service.domain.port.PostRepository posts;

    @Autowired(required = false)
    public void setPosts(com.yeyamo_mobile.api.content_service.domain.port.PostRepository value) { this.posts = value; }

    /**
     * AP 1.2. La verification de propriete d'un media.
     *
     * <p>Injectee par mutateur et {@code required = false}, comme les autres
     * collaborateurs facultatifs de ce service : les tests le construisent
     * positionnellement.</p>
     */
    private com.yeyamo_mobile.api.content_service.infrastructure.client.MediaOwnershipClient mediaOwnership;

    @Autowired(required = false)
    public void setMediaOwnership(
            com.yeyamo_mobile.api.content_service.infrastructure.client.MediaOwnershipClient value) {
        this.mediaOwnership = value;
    }

    // ─── CRÉATION ───────────────────────────────────────────────────────────────

    @Transactional
    public StoryEntity create(String authorId, UUID mediaId, String caption, int durationSeconds, String correlationId) {
        return create(authorId, mediaId, caption, durationSeconds, null, correlationId, null);
    }

    @Transactional
    public StoryEntity create(String authorId, UUID mediaId, String caption, int durationSeconds,
            GeographicFields geography, String correlationId) {
        return create(authorId, mediaId, caption, durationSeconds, geography, PostReferenceType.NONE, null, correlationId, null);
    }

    @Transactional
    public StoryEntity create(String authorId, UUID mediaId, String caption, int durationSeconds,
            GeographicFields geography, String correlationId, String idempotencyKey) {
        return create(authorId, mediaId, caption, durationSeconds, geography, PostReferenceType.NONE, null, correlationId, idempotencyKey, null);
    }

    public StoryEntity create(String authorId, UUID mediaId, String caption, int durationSeconds,
            GeographicFields geography, String correlationId, String idempotencyKey, StoryCaptionStyleRequest captionStyle) {
        return create(authorId, mediaId, caption, durationSeconds, geography, PostReferenceType.NONE, null, correlationId, idempotencyKey, captionStyle);
    }

    /** Creates a Story with a generic Content reference when one is available. */
    @Transactional
    public StoryEntity create(String authorId, UUID mediaId, String caption, int durationSeconds,
            GeographicFields geography, PostReferenceType referenceType, String referenceId, String correlationId) {
        return create(authorId, mediaId, caption, durationSeconds, geography, referenceType, referenceId, correlationId, null, null);
    }

    /** Retry protection is scoped to (author, key), never to the media id. */
    @Transactional
    public StoryEntity create(String authorId, UUID mediaId, String caption, int durationSeconds,
            GeographicFields geography, PostReferenceType referenceType, String referenceId, String correlationId,
            String idempotencyKey) {
        return create(authorId, mediaId, caption, durationSeconds, geography, referenceType, referenceId, correlationId, idempotencyKey, null);
    }

    public StoryEntity create(String authorId, UUID mediaId, String caption, int durationSeconds,
            GeographicFields geography, PostReferenceType referenceType, String referenceId, String correlationId,
            String idempotencyKey, StoryCaptionStyleRequest captionStyle) {
        return create(authorId, mediaId, caption, durationSeconds, geography, referenceType, referenceId,
                correlationId, idempotencyKey, captionStyle, null);
    }

    /**
     * Cree une story, eventuellement a partir d'une publication (C6c P4).
     *
     * <p>Quand {@code sharedPostId} est fourni, la publication doit exister et
     * {@code mediaId} doit etre l'un de ses medias. Ce controle est ici, et non
     * dans l'interface : sans lui, une story pourrait annoncer « Voir la
     * publication » en montrant une image qui n'en vient pas.</p>
     *
     * <p>Aucun media n'est envoye a nouveau : la story porte le meme
     * {@code media_id} que la publication, donc le meme fichier.</p>
     */
    @Transactional
    public StoryEntity create(String authorId, UUID mediaId, String caption, int durationSeconds,
            GeographicFields geography, PostReferenceType referenceType, String referenceId, String correlationId,
            String idempotencyKey, StoryCaptionStyleRequest captionStyle, UUID sharedPostId) {
        String normalizedKey = idempotencyKey == null ? null : idempotencyKey.trim();
        if (idempotencyRecords != null && normalizedKey != null && !normalizedKey.isEmpty()) {
            StoryEntity existing = idempotencyRecords.findByAuthorIdAndIdempotencyKey(authorId, normalizedKey)
                    .flatMap(record -> storyRepository.findById(record.getStoryId()))
                    .orElse(null);
            if (existing != null) {
                log.info("event=STORY_CREATE_IDEMPOTENT_REPLAY storyId={} authorId={} correlationId={}", existing.getId(), authorId, correlationId);
                return existing;
            }
        }
        validateGeography(geography);
        /*
         * AP 1.2. Le media doit appartenir a l'auteur de la story.
         *
         * <p>{@code mediaId} arrivait du client et partait tel quel : n'importe
         * qui pouvait publier en story la photo de n'importe qui, en citant son
         * identifiant -- qu'il suffisait d'avoir vu dans une URL de contenu.</p>
         *
         * <p>Le controle vient APRES le rejeu idempotent : une story deja creee
         * ne doit pas etre refusee par une verification qui a deja eu lieu.</p>
         */
        if (mediaOwnership != null) {
            mediaOwnership.requireOwnedMedia(java.util.List.of(mediaId), authorId);
        }
        validateSharedPost(sharedPostId, mediaId);
        Instant now = Instant.now();
        Instant expiresAt = now.plus(24, ChronoUnit.HOURS); // Stories expirent après 24h

        StoryEntity story = new StoryEntity();
        story.setId(UUID.randomUUID());
        story.setAuthorId(authorId);
        story.setMediaId(mediaId);
        story.setCaption(caption);
        applyCaptionStyle(story, captionStyle);
        story.setDurationSeconds(durationSeconds > 0 ? durationSeconds : 15);
        story.setCreatedAt(now);
        story.setExpiresAt(expiresAt);
        story.setGeography(geography);
        story.setReferenceType(referenceType);
        story.setReferenceId(referenceId);
        story.setSharedPostId(sharedPostId);

        StoryEntity saved = storyRepository.save(story);
        if (idempotencyRecords != null && normalizedKey != null && !normalizedKey.isEmpty()) {
            idempotencyRecords.save(StoryCreateIdempotencyEntity.of(authorId, normalizedKey, saved.getId()));
        }

        // Événement Kafka
        java.util.Map<String, String> eventPayload = new java.util.LinkedHashMap<>();
        eventPayload.put("storyId", saved.getId().toString()); eventPayload.put("authorId", authorId);
        eventPayload.put("mediaId", mediaId.toString()); eventPayload.put("countryCode", geography == null ? null : geography.getCountryCode());
        eventPayload.put("languageCode", geography == null ? null : geography.getLanguageCode());
        eventPayload.put("referenceType", story.getReferenceType().name());
        eventPayload.put("referenceId", story.getReferenceId());
        eventPayload.put("sharedPostId", sharedPostId == null ? null : sharedPostId.toString());
        outbox.append("content.story.created", saved.getId().toString(), authorId, correlationId, eventPayload);
        log.info("event=STORY_CREATED storyId={} authorId={} mediaId={} correlationId={}", saved.getId(), authorId, mediaId, correlationId);

        return saved;
    }

    // ─── LECTURE ────────────────────────────────────────────────────────────────

    @Transactional(readOnly = true)
    public List<StoryWithViews> getActiveStoriesForUser(String userId) {
        return getActiveStoriesForUser(userId, null);
    }

    public List<StoryWithViews> getActiveStoriesForUser(String userId, String bearerToken) {
        // 1. Récupérer la liste des comptes suivis depuis user-service
        java.util.LinkedHashSet<String> authorIds = new java.util.LinkedHashSet<>();
        authorIds.add(userId);
        authorIds.addAll(bearerToken == null
                ? userServiceClient.getFollowingIds(userId)
                : userServiceClient.getFollowingIds(userId, bearerToken));

        // 2. Récupérer les stories actives de ces auteurs
        Instant now = Instant.now();
        List<StoryEntity> stories = storyRepository.findActiveStoriesByAuthors(List.copyOf(authorIds), now);
        log.info("event=STORY_ACTIVE_RESOLVED viewerId={} authorCount={} storyCount={}", userId, authorIds.size(), stories.size());

        // 3. Pour chaque story, récupérer le nombre de vues
        return stories.stream()
                .map(story -> {
                    /*
                     * G3 R52. Le comptage EXCLUT l'auteur, par la requete.
                     *
                     * <p>`countByStoryId` comptait tout, sa propre vue comprise :
                     * une story jamais regardee par personne affichait « 1 vue »
                     * des que son auteur l'ouvrait. `countViewers` porte deja la
                     * clause `NOT IN` qu'il faut, et elle sert deja a la liste
                     * « qui a vu ma story » -- une seule regle pour les deux.</p>
                     *
                     * <p><strong>Pourquoi pas `COUNT(DISTINCT viewer_id)`.</strong>
                     * La cle primaire de `story_views` est COMPOSITE
                     * `(story_id, viewer_id)` : un meme spectateur ne peut
                     * physiquement pas avoir deux lignes sur la meme story. Le
                     * `DISTINCT` serait donc sans effet, et il couterait un tri.
                     * « Chaque spectateur compte une seule fois » est garanti par
                     * le schema, pas par la requete.</p>
                     */
                    long viewCount = viewRepository.countViewers(story.getId(),
                            List.of(story.getAuthorId()));
                    boolean viewedByMe = viewRepository.existsByStoryIdAndViewerId(story.getId(), userId);
                    return new StoryWithViews(story, viewCount, viewedByMe);
                })
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public StoryEntity getActiveStory(UUID storyId) {
        Instant now = Instant.now();
        StoryEntity story = storyRepository.findActiveById(storyId, now);
        
        if (story == null) {
            throw new ContentException("STORY_NOT_FOUND", "Story introuvable ou expirée");
        }
        
        return story;
    }

    // ─── VUES ───────────────────────────────────────────────────────────────────

    @Transactional
    public void recordView(UUID storyId, String viewerId, String correlationId) {
        // Vérifier que la story existe et est active
        StoryEntity story = getActiveStory(storyId);

        /*
         * G3 R52 — l'auteur ne compte pas dans ses propres vues.
         *
         * <p>Sa vue n'est pas enregistree du tout, plutot que filtree au
         * comptage. Deux raisons : une ligne qu'on n'ecrit pas ne peut pas etre
         * oubliee par un futur comptage, et « qui a vu ma story » n'a pas a
         * contenir son auteur. Le filtre au comptage reste quand meme en place --
         * les lignes DEJA enregistrees avant cette correction ne sont pas
         * supprimees, la consigne l'interdit.</p>
         *
         * <p>Un succes silencieux, pas un refus : l'anneau de story declenche
         * l'enregistrement a l'ouverture, y compris sur sa propre story. Un 4xx
         * ferait echouer une action parfaitement normale.</p>
         */
        if (viewerId != null && viewerId.equals(story.getAuthorId())) {
            log.info("event=STORY_VIEW_SKIPPED_AUTHOR storyId={}", storyId);
            return;
        }

        // Idempotence : ne pas dupliquer si déjà vu
        StoryViewEntity.StoryViewId viewId = new StoryViewEntity.StoryViewId(storyId, viewerId);
        
        if (viewRepository.existsById(viewId)) {
            return; // Déjà vu, succès silencieux
        }

        // Enregistrer la vue
        StoryViewEntity view = new StoryViewEntity();
        view.setStoryId(storyId);
        view.setViewerId(viewerId);
        view.setViewedAt(Instant.now());
        try {
            viewRepository.save(view);
        } catch (org.springframework.dao.DataIntegrityViolationException alreadyViewed) {
            // C3 M5. Deux vues simultanees de la MEME story par la MEME personne.
            //
            // Le `existsById` ci-dessus ne protege de rien entre deux requetes
            // concurrentes, et le mobile en envoie bien deux : l'anneau de story
            // declenche l'enregistrement a l'ouverture et le lecteur le refait a la
            // premiere image. La seconde heurtait la cle primaire composite et
            // sortait en 500, alors que cette route PROMET d'etre idempotente.
            //
            // Ce n'est pas un masquage : la vue est deja enregistree, donc le
            // resultat voulu est atteint. Le cas est trace, et aucun autre echec
            // d'integrite n'emprunte ce chemin -- la cle primaire est la seule
            // contrainte de `story_views`.
            log.info("event=STORY_VIEW_ALREADY_RECORDED storyId={} reason=concurrent-insert", storyId);
            return;
        }

        // Événement Kafka.
        //
        // C3 M5. Un evenement sortant qui echoue ne doit pas annuler la vue : elle
        // est deja en base, et c'est elle que la personne a demandee. Sans ce
        // garde-fou, une boite d'envoi indisponible transformait une vue reussie en
        // 500 -- et le lecteur de stories le refaisait a chaque image.
        try {
            outbox.append("content.story.viewed", storyId.toString(), viewerId, correlationId,
                    java.util.Map.of("storyId", storyId.toString(), "viewerId", viewerId, "authorId", story.getAuthorId()));
        } catch (RuntimeException failure) {
            log.warn("event=STORY_VIEW_OUTBOX_FAILED storyId={} cause={}", storyId, failure.getMessage());
        }
    }

    /** Le nombre de vues, SANS celle de l'auteur (G3 R52). */
    @Transactional(readOnly = true)
    public long getViewCount(UUID storyId) {
        StoryEntity story = getActiveStory(storyId);
        return viewRepository.countViewers(storyId, List.of(story.getAuthorId()));
    }

    // ─── C5 K4 : qui a vu ma story ──────────────────────────────────────────────

    /** Taille de page par defaut, et plafond : le lot d'identites de user-service s'arrete a 50. */
    static final int VIEWERS_DEFAULT_PAGE_SIZE = 20;
    static final int VIEWERS_MAX_PAGE_SIZE = 50;

    /**
     * La liste des vues d'une story, reservee a son auteur.
     *
     * <p>Les plus recentes d'abord, paginees par curseur : un simple numero de page
     * se decalerait a chaque vue nouvelle, et la feuille affiche justement une
     * story en cours de diffusion.</p>
     *
     * <p>L'auteur ne figure pas dans sa propre liste, et les comptes bloques --
     * dans les deux sens -- en sont retires, du compte total comme des pages.</p>
     */
    @Transactional(readOnly = true)
    public StoryViewersPage viewers(UUID storyId, String callerAuthId, String cursor, Integer requestedLimit) {
        StoryEntity story = storyRepository.findById(storyId)
                .filter(candidate -> candidate.getDeletedAt() == null)
                .orElseThrow(() -> new ContentException("STORY_NOT_FOUND", "Story introuvable"));
        if (callerAuthId == null || !callerAuthId.equals(story.getAuthorId())) {
            // Un refus de droit, pas un 404 : la story existe, et son auteur le sait.
            throw new ContentException("STORY_VIEWERS_FORBIDDEN",
                    "Seul l'auteur d'une story voit qui l'a vue");
        }
        int limit = requestedLimit == null || requestedLimit <= 0
                ? VIEWERS_DEFAULT_PAGE_SIZE
                : Math.min(requestedLimit, VIEWERS_MAX_PAGE_SIZE);

        // L'auteur est toujours exclu : la liste ne doit jamais etre vide, sans quoi
        // la clause `NOT IN` de la requete serait invalide.
        java.util.Set<String> excluded = new java.util.LinkedHashSet<>();
        excluded.add(story.getAuthorId());
        excluded.addAll(userServiceClient.getHiddenAccountIds(callerAuthId));

        Cursor position = Cursor.decode(cursor);
        var page = org.springframework.data.domain.PageRequest.of(0, limit + 1);
        List<StoryViewEntity> rows = position == null
                ? viewRepository.findViewers(storyId, excluded, page)
                : viewRepository.findViewersAfterCursor(storyId, excluded, position.viewedAt(),
                        position.viewerId(), page);
        boolean hasMore = rows.size() > limit;
        List<StoryViewEntity> visible = hasMore ? rows.subList(0, limit) : rows;
        String nextCursor = hasMore
                ? new Cursor(visible.get(visible.size() - 1).getViewedAt(),
                        visible.get(visible.size() - 1).getViewerId()).encode()
                : null;
        long total = viewRepository.countViewers(storyId, excluded);
        log.info("event=STORY_VIEWERS_LISTED storyId={} returned={} total={} hasMore={}",
                storyId, visible.size(), total, hasMore);
        return new StoryViewersPage(
                visible.stream().map(row -> new StoryViewer(row.getViewerId(), row.getViewedAt())).toList(),
                nextCursor, total);
    }

    /** Une vue, telle que l'auteur la voit : qui, et quand. */
    public record StoryViewer(String viewerId, Instant viewedAt) {}

    public record StoryViewersPage(List<StoryViewer> viewers, String nextCursor, long totalCount) {}

    /**
     * La position dans la liste, rendue opaque au client.
     *
     * <p>Encodee en base64 url-safe pour qu'elle traverse une URL sans echappement,
     * et pour qu'aucun client ne se mette a la fabriquer lui-meme.</p>
     */
    record Cursor(Instant viewedAt, String viewerId) {
        String encode() {
            String raw = viewedAt.toEpochMilli() + "|" + viewerId;
            return java.util.Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }

        static Cursor decode(String encoded) {
            if (encoded == null || encoded.isBlank()) return null;
            try {
                String raw = new String(java.util.Base64.getUrlDecoder().decode(encoded.trim()),
                        java.nio.charset.StandardCharsets.UTF_8);
                int separator = raw.indexOf('|');
                if (separator <= 0 || separator == raw.length() - 1) throw new IllegalArgumentException();
                return new Cursor(Instant.ofEpochMilli(Long.parseLong(raw.substring(0, separator))),
                        raw.substring(separator + 1));
            } catch (RuntimeException invalid) {
                // Le curseur vient de nous : s'il est illisible, la requete est fautive.
                throw new ContentException("INVALID_CURSOR", "Curseur de pagination invalide");
            }
        }
    }

    // ─── SUPPRESSION ────────────────────────────────────────────────────────────

    @Transactional
    public void delete(UUID storyId, String authorId, String correlationId) {
        StoryEntity story = storyRepository.findById(storyId)
                .orElseThrow(() -> new ContentException("STORY_NOT_FOUND", "Story introuvable"));

        // C6b-2 S2. Une story deja supprimee est introuvable, pas re-supprimable.
        // Sans ce garde, un second appel repondait 204 et reecrivait `deleted_at` :
        // le mobile, qui enchaine les suppressions depuis la visionneuse, pouvait
        // le faire sans s'en rendre compte, et l'evenement partait deux fois.
        if (story.getDeletedAt() != null) {
            throw new ContentException("STORY_NOT_FOUND", "Story introuvable");
        }

        // Vérifier la propriété
        if (!story.getAuthorId().equals(authorId)) {
            throw new ContentException("STORY_FORBIDDEN", "Vous n'êtes pas l'auteur de cette story");
        }

        // Soft delete
        story.setDeletedAt(Instant.now());
        storyRepository.save(story);

        // Événement Kafka
        outbox.append("content.story.deleted", storyId.toString(), authorId, correlationId,
                java.util.Map.of("storyId", storyId.toString(), "authorId", authorId));
    }

    // ─── NETTOYAGE (appelé par le scheduler) ───────────────────────────────────

    @Transactional
    public int markExpiredStories() {
        Instant now = Instant.now();
        List<StoryEntity> expiredStories = storyRepository.findExpiredStories(now);
        
        for (StoryEntity story : expiredStories) {
            story.setDeletedAt(now);
            storyRepository.save(story);
        }
        
        return expiredStories.size();
    }

    /**
     * Verifie qu'une story partagee renvoie bien a une publication reelle et
     * montre bien l'un de ses medias (C6c P4).
     */
    private void validateSharedPost(UUID sharedPostId, UUID mediaId) {
        if (sharedPostId == null) return;
        if (posts == null) {
            throw new ContentException("SHARED_POST_UNAVAILABLE",
                    "Le partage en story est momentanément indisponible");
        }
        var post = posts.findById(sharedPostId)
                .filter(candidate -> candidate.getStatus() != com.yeyamo_mobile.api.content_service.domain.model.PostStatus.DELETED)
                .orElseThrow(() -> new ContentException("POST_NOT_FOUND", "Post not found"));
        if (!post.getMediaIds().contains(mediaId)) {
            throw new ContentException("SHARED_POST_MEDIA_MISMATCH",
                    "Ce média n'appartient pas à la publication partagée");
        }
    }

    private void validateGeography(GeographicFields geography) {
        if (geography == null) return;
        if (countries == null) throw new ContentException("COUNTRY_CONFIGURATION_UNAVAILABLE", "Country validation is required for geolocated content");
        try {
            countries.validateFeature(geography.getCountryCode(), CountryFeature.CONTENT_PUBLISHING);
            countries.validateCity(geography.getCountryCode(), geography.getCityId());
        } catch (CountryConfigClient.CountryConfigException exception) {
            throw new ContentException("COUNTRY_CONFIGURATION_REJECTED", exception.getMessage());
        }
    }

    private void applyCaptionStyle(StoryEntity story, StoryCaptionStyleRequest captionStyle) {
        StoryCaptionStyleRequest style = captionStyle == null
                ? new StoryCaptionStyleRequest(StoryCaptionStyleRequest.DEFAULT_FONT, false, false, false, false)
                : captionStyle;
        story.setCaptionFontFamily(style.normalizedFontFamily());
        story.setCaptionBold(style.isBold());
        story.setCaptionItalic(style.isItalic());
        story.setCaptionUnderline(style.isUnderline());
        story.setCaptionStrikethrough(style.isStrikethrough());
    }

    // ─── NESTED CLASSES ─────────────────────────────────────────────────────────

    public record StoryWithViews(StoryEntity story, long viewCount, boolean viewedByMe) {}
}
