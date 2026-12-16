package com.yeyamo_mobile.api.content_service.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.content_service.application.port.ReferenceVisibilityPort;
import com.yeyamo_mobile.api.content_service.domain.model.CulturalTargetType;
import com.yeyamo_mobile.api.content_service.domain.model.Post;
import com.yeyamo_mobile.api.content_service.domain.model.PostReferenceType;
import com.yeyamo_mobile.api.content_service.domain.model.PostVisibility;
import com.yeyamo_mobile.api.content_service.infrastructure.outbox.ContentOutboxPort;
import com.yeyamo_mobile.api.content_service.interfaces.rest.PostResponse;

/**
 * Le titre de l'element associe, copie a l'ecriture (C6c L2).
 *
 * <p>Ce qui compte ici : le titre vient de la MEME lecture que la verification
 * de la reference -- aucun appel de plus -- il est expose dans la reponse, et il
 * est fige : republier ou archiver ne le recalcule pas. Une publication sans
 * association n'en porte aucun, et un service qui n'expose pas de titre laisse
 * le champ nul plutot que d'en inventer un.</p>
 */
class PostReferenceTitleTests {

    private final PostApplicationServiceTests.MemoryPosts repository = new PostApplicationServiceTests.MemoryPosts();

    /** Les titres que rendraient place-service, event-service et culture-service. */
    private final Map<String, String> titles = new java.util.HashMap<>(Map.of(
            "PLACE:p-1", "Chutes de la Lobé",
            "EVENT:e-1", "Soirée Makossa",
            "CULTURE_CONTENT:c-1", "ndole-de-ma-grand-mere"));

    private final ReferenceVisibilityPort references = new ReferenceVisibilityPort() {
        public void requirePublic(PostReferenceType type, String id) {
            resolveTitle(type, id);
        }

        @Override
        public String resolveTitle(PostReferenceType type, String id) {
            if (type == null || type == PostReferenceType.NONE) return null;
            String title = titles.get(type.name() + ":" + id);
            if (title == null) throw new ContentException("REFERENCE_NOT_PUBLIC", "Referenced resource does not exist or is not public");
            return title;
        }

        @Override
        public String resolveCultureTargetTitle(CulturalTargetType type, UUID id) {
            return titles.get("CULTURE_CONTENT:" + id);
        }
    };

    private final PostApplicationService service = new PostApplicationService(repository, new ContentOutboxPort() {
        public void append(String eventType, Post post, String correlationId, String actorId) { }

        public void append(String eventType, String aggregate, String actor, String correlation,
                Map<String, String> payload) { }
    }, references);

    @Test
    @DisplayName("Le titre du lieu est copié à la création et exposé dans la réponse")
    void thePlaceTitleIsCopiedAndExposed() {
        Post post = service.createDraft("author", command(PostReferenceType.PLACE, "p-1"), null);

        assertThat(post.getReferenceTitle()).isEqualTo("Chutes de la Lobé");
        assertThat(PostResponse.from(post).referenceTitle()).isEqualTo("Chutes de la Lobé");
        assertThat(PostResponse.from(post).referenceType()).isEqualTo(PostReferenceType.PLACE);
        assertThat(PostResponse.from(post).referenceId()).isEqualTo("p-1");
    }

    @Test
    @DisplayName("Un événement aussi")
    void theEventTitleIsCopied() {
        Post post = service.createDraft("author", command(PostReferenceType.EVENT, "e-1"), null);

        assertThat(post.getReferenceTitle()).isEqualTo("Soirée Makossa");
    }

    @Test
    @DisplayName("Une cible culturelle porte le libellé rendu par culture-service")
    void theCulturalTargetTitleIsCopied() {
        UUID contentId = UUID.randomUUID();
        titles.put("CULTURE_CONTENT:" + contentId, "proverbe-du-palmier");

        Post post = service.createDraft("author", new PostCommand(null, PostVisibility.PUBLIC, null,
                List.of(UUID.randomUUID()), Set.of(), PostReferenceType.NONE, null,
                null, null, null, null, null, null, null, null, CulturalTargetType.PROVERB, contentId), null);

        assertThat(post.getReferenceTitle()).isEqualTo("proverbe-du-palmier");
        assertThat(post.getReferenceType()).isEqualTo(PostReferenceType.CULTURE_CONTENT);
    }

    @Test
    @DisplayName("Sans association, aucun titre")
    void noReferenceMeansNoTitle() {
        Post post = service.createDraft("author", new PostCommand("Bonjour", PostVisibility.PUBLIC, null,
                List.of(), Set.of()), null);

        assertThat(post.getReferenceTitle()).isNull();
        assertThat(PostResponse.from(post).referenceTitle()).isNull();
    }

    @Test
    @DisplayName("Le titre est figé : publier, archiver et corriger la légende n'y touchent pas")
    void theTitleIsFrozen() {
        Post post = service.createDraft("author", command(PostReferenceType.PLACE, "p-1"), null);
        service.publish(post.getId(), "author", false, null);

        // Le lieu est renommé après coup : la publication garde ce qu'elle annonçait.
        titles.put("PLACE:p-1", "Chutes de la Lobé (fermé)");

        service.editCaption(post.getId(), "author", false, "Nouvelle légende", null);
        service.archive(post.getId(), "author", false, null);

        assertThat(repository.findById(post.getId()).orElseThrow().getReferenceTitle())
                .isEqualTo("Chutes de la Lobé");
    }

    @Test
    @DisplayName("Un brouillon qui change de référence change de titre")
    void updatingADraftUpdatesTheTitle() {
        Post post = service.createDraft("author", command(PostReferenceType.PLACE, "p-1"), null);

        Post updated = service.updateDraft(post.getId(), "author", false,
                command(PostReferenceType.EVENT, "e-1"), null);

        assertThat(updated.getReferenceTitle()).isEqualTo("Soirée Makossa");
    }

    @Test
    @DisplayName("Un titre trop long est tronqué, jamais rejeté")
    void anOverlongTitleIsTruncated() {
        titles.put("PLACE:p-long", "x".repeat(400));

        Post post = service.createDraft("author", command(PostReferenceType.PLACE, "p-long"), null);

        assertThat(post.getReferenceTitle()).hasSize(200);
    }

    private PostCommand command(PostReferenceType type, String id) {
        return new PostCommand(null, PostVisibility.PUBLIC, null, List.of(UUID.randomUUID()), Set.of(),
                type, id, null, null, null, null, null, null, null, null, null, null);
    }
}
