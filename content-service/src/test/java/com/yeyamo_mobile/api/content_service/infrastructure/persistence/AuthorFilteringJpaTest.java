package com.yeyamo_mobile.api.content_service.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;

import com.yeyamo_mobile.api.content_service.application.ContentException;
import com.yeyamo_mobile.api.content_service.application.PostApplicationService;
import com.yeyamo_mobile.api.content_service.domain.model.Post;
import com.yeyamo_mobile.api.content_service.domain.model.PostReferenceType;
import com.yeyamo_mobile.api.content_service.domain.model.PostStatus;
import com.yeyamo_mobile.api.content_service.domain.model.PostVisibility;
import com.yeyamo_mobile.api.content_service.infrastructure.outbox.ContentOutboxPort;

/**
 * Le filtrage par auteur, exécuté contre une vraie base.
 *
 * <p>Les quatre requêtes porteuses du {@code NOT EXISTS} et {@code publicPost}
 * sont appelés pour de vrai, sur H2 en mode PostgreSQL : les tests unitaires de
 * {@code AuthorDeactivationTests} portent sur le comportement attendu, celui-ci
 * porte sur le SQL réellement produit par Hibernate.</p>
 *
 * <p><strong>Ce qu'il ne couvre pas.</strong> Le schéma vient d'Hibernate et non
 * de Flyway : {@code spring.flyway.enabled=false} et
 * {@code ddl-auto=create-drop} dans {@code src/test/resources/application.properties}.
 * Les migrations V11 et V12 ne sont donc pas jouées ici, et la correspondance
 * entre leurs colonnes et les entités n'est pas vérifiée par ce test. C'est
 * {@code AccountDeletionMigrationTest} d'auth-service qui tient ce rôle pour sa
 * propre migration ; content-service n'a pas d'équivalent.</p>
 */
@DataJpaTest
@Import({ JpaPostRepositoryAdapter.class, JpaDeactivatedAuthorAdapter.class })
class AuthorFilteringJpaTest {

    private static final String MASKED_AUTHOR = "author-masked";
    private static final String VISIBLE_AUTHOR = "author-visible";
    private static final String HASHTAG = "voyage";
    private static final UUID CATALOG_ASSET = UUID.randomUUID();

    @Autowired
    private SpringPostRepository posts;

    @Autowired
    private SpringDeactivatedAuthorRepository authors;

    @Autowired
    private JpaPostRepositoryAdapter postAdapter;

    @Autowired
    private JpaDeactivatedAuthorAdapter authorAdapter;

    private PostApplicationService service;
    private UUID maskedPostId;
    private UUID visiblePostId;

    @BeforeEach
    void setup() {
        service = new PostApplicationService(postAdapter, new ContentOutboxPort() {
            public void append(String eventType, Post post, String correlationId, String actorId) {
            }

            public void append(String eventType, String aggregate, String actor, String correlation,
                    Map<String, String> payload) {
            }
        }, (type, id) -> {
        });
        service.setDeactivatedAuthors(authorAdapter);

        maskedPostId = publish(MASKED_AUTHOR);
        visiblePostId = publish(VISIBLE_AUTHOR);
    }

    @Test
    void aMaskedAuthorDisappearsFromAllFivePublicReads() {
        authors.save(new DeactivatedAuthorEntity(MASKED_AUTHOR, true, false, Instant.now()));
        authors.flush();

        // 1. Par identifiants.
        assertThat(ids(posts.findByIdInAndStatusAndVisibility(
                List.of(maskedPostId, visiblePostId), PostStatus.PUBLISHED, PostVisibility.PUBLIC)))
                .containsExactly(visiblePostId);

        // 2. Par auteur.
        assertThat(posts.findByAuthorIdAndStatusAndVisibilityOrderByPublishedAtDesc(
                MASKED_AUTHOR, PostStatus.PUBLISHED, PostVisibility.PUBLIC, PageRequest.of(0, 50))).isEmpty();
        assertThat(ids(posts.findByAuthorIdAndStatusAndVisibilityOrderByPublishedAtDesc(
                VISIBLE_AUTHOR, PostStatus.PUBLISHED, PostVisibility.PUBLIC, PageRequest.of(0, 50))))
                .containsExactly(visiblePostId);

        // 3. Par mot-dièse.
        assertThat(ids(posts.byHashtag(HASHTAG, PostStatus.PUBLISHED, PostVisibility.PUBLIC,
                PageRequest.of(0, 50)))).containsExactly(visiblePostId);

        // 4. Par élément de catalogue.
        assertThat(ids(posts.findByCatalogAssetIdAndStatusAndVisibilityOrderByPublishedAtDesc(
                CATALOG_ASSET, PostStatus.PUBLISHED, PostVisibility.PUBLIC, PageRequest.of(0, 50))))
                .containsExactly(visiblePostId);

        // 5. Et la lecture d'une publication isolée, qui ne passe par aucune
        // des quatre requêtes.
        assertThatThrownBy(() -> service.publicPost(maskedPostId))
                .isInstanceOf(ContentException.class)
                .extracting(failure -> ((ContentException) failure).getCode())
                .isEqualTo("POST_NOT_FOUND");
        assertThat(service.publicPost(visiblePostId).getId()).isEqualTo(visiblePostId);
    }

    @Test
    void reactivationBringsEverythingBack() {
        authors.save(new DeactivatedAuthorEntity(MASKED_AUTHOR, true, false, Instant.now()));
        authors.flush();

        // La réactivation garde la ligne et bascule `masked` : c'est ce qui
        // permet de retenir le curseur d'ordre des événements (V12).
        DeactivatedAuthorEntity row = authors.findById(MASKED_AUTHOR).orElseThrow();
        row.setMasked(false);
        authors.saveAndFlush(row);

        assertThat(ids(posts.findByIdInAndStatusAndVisibility(
                List.of(maskedPostId, visiblePostId), PostStatus.PUBLISHED, PostVisibility.PUBLIC)))
                .containsExactlyInAnyOrder(maskedPostId, visiblePostId);
        assertThat(ids(posts.findByAuthorIdAndStatusAndVisibilityOrderByPublishedAtDesc(
                MASKED_AUTHOR, PostStatus.PUBLISHED, PostVisibility.PUBLIC, PageRequest.of(0, 50))))
                .containsExactly(maskedPostId);
        assertThat(ids(posts.byHashtag(HASHTAG, PostStatus.PUBLISHED, PostVisibility.PUBLIC,
                PageRequest.of(0, 50)))).containsExactlyInAnyOrder(maskedPostId, visiblePostId);
        assertThat(ids(posts.findByCatalogAssetIdAndStatusAndVisibilityOrderByPublishedAtDesc(
                CATALOG_ASSET, PostStatus.PUBLISHED, PostVisibility.PUBLIC, PageRequest.of(0, 50))))
                .containsExactlyInAnyOrder(maskedPostId, visiblePostId);
        assertThat(service.publicPost(maskedPostId).getId()).isEqualTo(maskedPostId);
    }

    @Test
    void anUntouchedDatabaseHidesNothing() {
        // Aucune ligne dans content_deactivated_authors : le NOT EXISTS ne doit
        // rien exclure, et c'est le cas de la quasi-totalité des lectures.
        assertThat(ids(posts.findByIdInAndStatusAndVisibility(
                List.of(maskedPostId, visiblePostId), PostStatus.PUBLISHED, PostVisibility.PUBLIC)))
                .containsExactlyInAnyOrder(maskedPostId, visiblePostId);
        assertThat(service.publicPost(maskedPostId).getId()).isEqualTo(maskedPostId);
    }

    @Test
    void theAuthorStillReadsTheirOwnPostsWhileMasked() {
        authors.save(new DeactivatedAuthorEntity(MASKED_AUTHOR, true, false, Instant.now()));
        authors.flush();

        // La lecture privée ne porte aucun NOT EXISTS : c'est voulu, la
        // personne doit voir que rien n'a été détruit.
        assertThat(ids(posts.findByAuthorIdAndStatusNotOrderByUpdatedAtDesc(
                MASKED_AUTHOR, PostStatus.DELETED, PageRequest.of(0, 50)))).containsExactly(maskedPostId);
    }

    // ---- outillage --------------------------------------------------------

    private UUID publish(String authorId) {
        PostEntity entity = new PostEntity();
        entity.setId(UUID.randomUUID());
        entity.setAuthorId(authorId);
        entity.setCaption("Publication de " + authorId);
        entity.setStatus(PostStatus.PUBLISHED);
        entity.setVisibility(PostVisibility.PUBLIC);
        entity.setReferenceType(PostReferenceType.PLACE);
        entity.setReferenceId(CATALOG_ASSET.toString());
        entity.setCatalogAssetId(CATALOG_ASSET);
        entity.setMediaIds(new ArrayList<>());
        entity.setHashtags(new LinkedHashSet<>(List.of(HASHTAG)));
        // GeographicFields.country_code est non nul : l'embarqué doit être
        // renseigné, sinon l'insertion échoue avant même le filtrage.
        entity.setGeography(new com.yeyamo_mobile.shared.geography.GeographicFields("CM"));
        Instant now = Instant.now();
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        entity.setPublishedAt(now);
        return posts.saveAndFlush(entity).getId();
    }

    private List<UUID> ids(List<PostEntity> rows) {
        return rows.stream().map(PostEntity::getId).toList();
    }
}
