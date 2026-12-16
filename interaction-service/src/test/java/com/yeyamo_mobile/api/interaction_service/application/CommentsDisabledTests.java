package com.yeyamo_mobile.api.interaction_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.interaction_service.infrastructure.client.PostCommentsPolicyClient;
import com.yeyamo_mobile.api.interaction_service.infrastructure.persistence.SpringPostViewRepository;
import com.yeyamo_mobile.api.interaction_service.infrastructure.persistence.SpringReviewRepository;

/**
 * Un commentaire est refuse quand l'auteur de la publication les a fermes
 * (C6c X3).
 *
 * <p>La regle appartient a l'auteur de la publication, donc elle est appliquee
 * par le service qui ecrit le commentaire -- pas par l'interface, qui ne fait
 * que la refleter. Ces tests fixent les trois points qui comptent : rien n'est
 * ecrit quand c'est ferme, le rejeu d'un commentaire deja ecrit reste rendu
 * meme apres fermeture, et l'ordre du controle precede toute ecriture.</p>
 */
class CommentsDisabledTests {

    private final InteractionCommandServiceTest.MemoryComments comments = new InteractionCommandServiceTest.MemoryComments();
    private final InteractionCommandServiceTest.MemoryReceipts receipts = new InteractionCommandServiceTest.MemoryReceipts();
    private final InteractionCommandServiceTest.RecordingOutbox outbox = new InteractionCommandServiceTest.RecordingOutbox();
    private final InteractionCommandServiceTest.RecordingCache cache = new InteractionCommandServiceTest.RecordingCache();
    private final PostCommentsPolicyClient policy = mock(PostCommentsPolicyClient.class);
    private InteractionCommandService service;
    private UUID postId;

    @BeforeEach
    void setUp() {
        service = new InteractionCommandService(
                new InteractionCommandServiceTest.MemoryRelations(), comments,
                new InteractionCommandServiceTest.MemoryShares(), new InteractionCommandServiceTest.MemoryCheckIns(),
                mock(SpringReviewRepository.class), mock(SpringPostViewRepository.class),
                receipts, outbox, cache);
        service.setCommentsPolicy(policy);
        postId = UUID.randomUUID();
    }

    @Test
    @DisplayName("Commentaires fermes : refus COMMENTS_DISABLED et rien n'est ecrit")
    void aClosedPostRefusesNewComments() {
        doThrow(new InteractionException("COMMENTS_DISABLED", "Les commentaires sont désactivés sur cette publication"))
                .when(policy).requireCommentsOpen(postId);

        InteractionException refused = assertThrows(InteractionException.class,
                () -> service.addComment(postId, null, "lecteur", "Bravo", "cle-1", "corr-1"));

        assertEquals("COMMENTS_DISABLED", refused.getCode());
        assertEquals(0, comments.values.size());
        assertEquals(List.of(), outbox.events);
    }

    @Test
    @DisplayName("Commentaires ouverts : le commentaire est ecrit comme avant")
    void anOpenPostAcceptsComments() {
        doNothing().when(policy).requireCommentsOpen(postId);

        var comment = service.addComment(postId, null, "lecteur", "Bravo", "cle-1", "corr-1");

        assertNotNull(comment);
        assertEquals(1, comments.values.size());
        assertEquals(List.of("interaction.comment.created"), outbox.events);
    }

    @Test
    @DisplayName("Un commentaire deja ecrit reste rendu, meme apres fermeture")
    void aReplayIsStillReturnedAfterClosing() {
        doNothing().when(policy).requireCommentsOpen(postId);
        var first = service.addComment(postId, null, "lecteur", "Bravo", "cle-1", "corr-1");
        outbox.events.clear();

        // L'auteur ferme ensuite les commentaires : le meme appel, rejoue apres
        // une reponse perdue, doit rendre le commentaire deja ecrit et non une
        // erreur -- le resultat voulu est deja atteint.
        doThrow(new InteractionException("COMMENTS_DISABLED", "ferme")).when(policy).requireCommentsOpen(postId);

        var replay = service.addComment(postId, null, "lecteur", "Bravo", "cle-1", "corr-1");

        assertEquals(first.getId(), replay.getId());
        assertEquals(1, comments.values.size());
        assertEquals(List.of(), outbox.events);
    }

    @Test
    @DisplayName("Sans client de politique, le comportement d'avant X3 est conserve")
    void withoutThePolicyNothingIsRefused() {
        InteractionCommandService plain = new InteractionCommandService(
                new InteractionCommandServiceTest.MemoryRelations(), comments,
                new InteractionCommandServiceTest.MemoryShares(), new InteractionCommandServiceTest.MemoryCheckIns(),
                mock(SpringReviewRepository.class), mock(SpringPostViewRepository.class),
                receipts, outbox, cache);

        assertNotNull(plain.addComment(postId, null, "lecteur", "Bravo", "cle-2", "corr-1"));
        verify(policy, never()).requireCommentsOpen(any());
    }
}
