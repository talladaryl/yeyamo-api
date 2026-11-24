package com.yeyamo_mobile.api.interaction_service.infrastructure.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.data.domain.PageRequest;

import com.yeyamo_mobile.api.interaction_service.domain.model.CommentStatus;

/**
 * Le filtrage des commentaires par auteur, exécuté contre une vraie base.
 *
 * <p>{@code AccountLifecycleServiceTests} porte sur les transitions ; celui-ci
 * porte sur le SQL réellement produit par Hibernate pour les deux lectures que
 * le mobile appelle — la liste et le compte.</p>
 *
 * <p><strong>Ce qu'il ne couvre pas.</strong> Le schéma vient d'Hibernate et
 * non de Flyway ({@code spring.flyway.enabled=false},
 * {@code ddl-auto=create-drop}) : la migration V9 n'est pas jouée ici.</p>
 */
@DataJpaTest
class CommentAuthorFilteringJpaTest {

    private static final String MASKED_AUTHOR = "author-masked";
    private static final String VISIBLE_AUTHOR = "author-visible";
    private static final UUID POST = UUID.randomUUID();

    @Autowired
    private SpringCommentRepository comments;

    @Autowired
    private SpringDeactivatedAuthorRepository authors;

    private UUID maskedCommentId;
    private UUID visibleCommentId;

    @BeforeEach
    void setup() {
        maskedCommentId = comment(MASKED_AUTHOR, "Commentaire du compte en attente");
        visibleCommentId = comment(VISIBLE_AUTHOR, "Commentaire ordinaire");
    }

    @Test
    void aMaskedAuthorDisappearsFromTheListAndFromTheCount() {
        mask(MASKED_AUTHOR);

        assertThat(ids(comments.findByPostIdAndStatusOrderByCreatedAtAsc(
                POST, CommentStatus.ACTIVE, PageRequest.of(0, 50)))).containsExactly(visibleCommentId);
        // Le compte doit suivre la liste : sinon le mobile annonce deux
        // commentaires et n'en affiche qu'un.
        assertThat(comments.countByPostIdAndStatus(POST, CommentStatus.ACTIVE)).isEqualTo(1);
    }

    @Test
    void aCommentWrittenAfterTheDeactivationIsHiddenToo() {
        mask(MASKED_AUTHOR);

        // Le jeton d'accès reste valide jusqu'à trente minutes : la personne
        // peut encore commenter après l'événement.
        UUID late = comment(MASKED_AUTHOR, "Écrit après la désactivation");

        assertThat(ids(comments.findByPostIdAndStatusOrderByCreatedAtAsc(
                POST, CommentStatus.ACTIVE, PageRequest.of(0, 50))))
                .containsExactly(visibleCommentId)
                .doesNotContain(late);
    }

    @Test
    void erasureBringsTheCommentsBack() {
        mask(MASKED_AUTHOR);

        // À l'effacement, masked repasse à faux : le texte est conservé et
        // réapparaît, signé « Compte supprimé » par user-service.
        DeactivatedAuthorEntity row = authors.findById(MASKED_AUTHOR).orElseThrow();
        row.setMasked(false);
        row.setErased(true);
        authors.saveAndFlush(row);

        assertThat(ids(comments.findByPostIdAndStatusOrderByCreatedAtAsc(
                POST, CommentStatus.ACTIVE, PageRequest.of(0, 50))))
                .containsExactlyInAnyOrder(maskedCommentId, visibleCommentId);
        assertThat(comments.countByPostIdAndStatus(POST, CommentStatus.ACTIVE)).isEqualTo(2);
    }

    @Test
    void anUntouchedDatabaseHidesNothing() {
        assertThat(comments.countByPostIdAndStatus(POST, CommentStatus.ACTIVE)).isEqualTo(2);
    }

    @Test
    void theCommentedPostsOfAnAuthorAreFound() {
        // Sert à vider le cache des compteurs des publications touchées.
        assertThat(comments.findPostIdsCommentedBy(MASKED_AUTHOR)).containsExactly(POST);
        assertThat(comments.findPostIdsCommentedBy("inconnu")).isEmpty();
    }

    // ---- outillage --------------------------------------------------------

    private void mask(String authorId) {
        authors.saveAndFlush(new DeactivatedAuthorEntity(authorId, true, false, Instant.now()));
    }

    private UUID comment(String authorId, String body) {
        CommentEntity entity = new CommentEntity();
        entity.setId(UUID.randomUUID());
        entity.setPostId(POST);
        entity.setAuthorId(authorId);
        entity.setBody(body);
        entity.setStatus(CommentStatus.ACTIVE);
        Instant now = Instant.now();
        entity.setCreatedAt(now);
        entity.setUpdatedAt(now);
        return comments.saveAndFlush(entity).getId();
    }

    private List<UUID> ids(List<CommentEntity> rows) {
        return rows.stream().map(CommentEntity::getId).toList();
    }
}
