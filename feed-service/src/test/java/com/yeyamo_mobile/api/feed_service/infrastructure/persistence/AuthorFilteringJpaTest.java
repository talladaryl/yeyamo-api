package com.yeyamo_mobile.api.feed_service.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.PageRequest;

import com.yeyamo_mobile.api.feed_service.domain.model.PostFeedbackSignal;

/**
 * Le filtrage par auteur, exécuté contre une vraie base.
 *
 * <p>Les cinq requêtes de candidats sont appelées pour de vrai, sur H2 : les
 * tests de {@code AuthorDeactivationTests} portent sur le comportement attendu
 * des transitions, celui-ci porte sur le SQL réellement produit par
 * Hibernate — et notamment sur la coexistence des deux {@code NOT EXISTS} dans
 * les deux requêtes qui connaissent le porteur.</p>
 *
 * <p><strong>Ce qu'il ne couvre pas.</strong> Le schéma vient d'Hibernate et
 * non de Flyway : {@code spring.flyway.enabled=false} et
 * {@code ddl-auto=create-drop} dans
 * {@code src/test/resources/application.properties}. La migration V10 n'est
 * donc pas jouée ici ; c'est {@code FeedPostFeedbackMigrationTest} qui tient ce
 * rôle pour V9, et V10 n'a pas encore d'équivalent.</p>
 */
@DataJpaTest
// src/test/resources/application.properties impose ddl-auto=none pour ce
// service : sans cette surcharge, aucun schema n'est cree et chaque requete
// echoue sur « Table FEED_POSTS not found, this database is empty ». La
// surcharge est locale a ce test et ne change rien aux autres.
@org.springframework.test.context.TestPropertySource(properties = {
        "spring.jpa.hibernate.ddl-auto=create-drop" })
class AuthorFilteringJpaTest {

    private static final String MASKED_AUTHOR = "author-masked";
    private static final String VISIBLE_AUTHOR = "author-visible";
    private static final String VIEWER = "viewer-1";

    @Autowired
    private SpringFeedPostRepository posts;

    @Autowired
    private SpringDeactivatedAuthorRepository authors;

    @Autowired
    private SpringPostFeedbackRepository feedback;

    private UUID maskedPostId;
    private UUID visiblePostId;

    @BeforeEach
    void setup() {
        maskedPostId = project(MASKED_AUTHOR);
        visiblePostId = project(VISIBLE_AUTHOR);
    }

    @Test
    void aMaskedAuthorDisappearsFromAllFiveReads() {
        mask(MASKED_AUTHOR);

        assertThat(ids(posts.findAvailableCandidates(PageRequest.of(0, 50))))
                .containsExactly(visiblePostId);
        assertThat(posts.findAvailableByAuthor(MASKED_AUTHOR, PageRequest.of(0, 50))).isEmpty();
        assertThat(ids(posts.findAvailableByAuthors(Set.of(MASKED_AUTHOR, VISIBLE_AUTHOR), PageRequest.of(0, 50))))
                .containsExactly(visiblePostId);
        // Les deux audiences du porteur.
        assertThat(ids(posts.candidatesForViewer(VIEWER, PageRequest.of(0, 50))))
                .containsExactly(visiblePostId);
        assertThat(ids(posts.candidatesByAuthorsForViewer(
                Set.of(MASKED_AUTHOR, VISIBLE_AUTHOR), VIEWER, PageRequest.of(0, 50))))
                .containsExactly(visiblePostId);
    }

    @Test
    void reactivationBringsEverythingBack() {
        mask(MASKED_AUTHOR);

        // La réactivation garde la ligne et bascule `masked` : c'est ce qui
        // permet de retenir le curseur d'ordre des événements.
        DeactivatedAuthorEntity row = authors.findById(MASKED_AUTHOR).orElseThrow();
        row.setMasked(false);
        authors.saveAndFlush(row);

        assertThat(ids(posts.findAvailableCandidates(PageRequest.of(0, 50))))
                .containsExactlyInAnyOrder(maskedPostId, visiblePostId);
        assertThat(ids(posts.candidatesForViewer(VIEWER, PageRequest.of(0, 50))))
                .containsExactlyInAnyOrder(maskedPostId, visiblePostId);
        assertThat(ids(posts.candidatesByAuthorsForViewer(
                Set.of(MASKED_AUTHOR, VISIBLE_AUTHOR), VIEWER, PageRequest.of(0, 50))))
                .containsExactlyInAnyOrder(maskedPostId, visiblePostId);
    }

    @Test
    void theTwoExclusionsCoexistInTheSameQuery() {
        // L'auteur masqué part par le premier NOT EXISTS, la publication
        // écartée par le second : les deux doivent s'appliquer ensemble.
        mask(MASKED_AUTHOR);
        feedback.saveAndFlush(new PostFeedbackEntity(VIEWER, visiblePostId, PostFeedbackSignal.NOT_INTERESTED));

        assertThat(posts.candidatesForViewer(VIEWER, PageRequest.of(0, 50))).isEmpty();
        // Et un autre porteur, qui n'a rien écarté, voit la publication
        // visible — l'exclusion d'avis est bien par porteur.
        assertThat(ids(posts.candidatesForViewer("viewer-2", PageRequest.of(0, 50))))
                .containsExactly(visiblePostId);
    }

    @Test
    void anUntouchedDatabaseHidesNothing() {
        assertThat(ids(posts.findAvailableCandidates(PageRequest.of(0, 50))))
                .containsExactlyInAnyOrder(maskedPostId, visiblePostId);
        assertThat(ids(posts.candidatesForViewer(VIEWER, PageRequest.of(0, 50))))
                .containsExactlyInAnyOrder(maskedPostId, visiblePostId);
    }

    @Test
    void anUnavailablePostStaysOutWhateverTheAuthorState() {
        // content.post.deleted met available à faux : c'est par là que
        // disparaissent les publications d'un compte effacé.
        FeedPostEntity row = posts.findById(visiblePostId).orElseThrow();
        row.setAvailable(false);
        posts.saveAndFlush(row);

        assertThat(ids(posts.findAvailableCandidates(PageRequest.of(0, 50)))).containsExactly(maskedPostId);
    }

    // ---- outillage --------------------------------------------------------

    private void mask(String authorId) {
        authors.saveAndFlush(new DeactivatedAuthorEntity(authorId, true, false, Instant.now()));
    }

    private UUID project(String authorId) {
        FeedPostEntity entity = new FeedPostEntity();
        entity.setPostId(UUID.randomUUID());
        entity.setAuthorId(authorId);
        entity.setCaption("Publication de " + authorId);
        entity.setVisibility("PUBLIC");
        entity.setStatus("PUBLISHED");
        entity.setReferenceType("NONE");
        entity.setMediaIds("[]");
        entity.setHashtags("[]");
        entity.setAvailable(true);
        Instant now = Instant.now();
        entity.setPublishedAt(now);
        entity.setUpdatedAt(now);
        return posts.saveAndFlush(entity).getPostId();
    }

    private List<UUID> ids(List<FeedPostEntity> rows) {
        return rows.stream().map(FeedPostEntity::getPostId).toList();
    }
}
