package com.yeyamo_mobile.api.feed_service.infrastructure.messaging;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.feed_service.application.FeedProjectionCommandService;
import com.yeyamo_mobile.api.feed_service.domain.model.FeedPost;

/**
 * Comment une publication supprimee, archivee puis desarchivee quitte et
 * retrouve le fil (C6c P2 et X3).
 *
 * <p>Ce que cela repond. La suppression cote mobile ne suffit pas : il fallait
 * savoir si feed-service retire reellement la publication, par evenement ou par
 * filtre a la lecture. La reponse est : par evenement. content-service emet
 * {@code content.post.deleted} avec le statut DELETED dans la charge utile, le
 * consommateur reprojette la publication, et {@code FeedPost.available()} la
 * sort des deux audiences parce qu'elle n'est plus PUBLISHED. Rien n'est filtre
 * a la lecture, et rien n'est supprime de la table : la ligne reste, marquee
 * indisponible.</p>
 *
 * <p>Le desarchivage emprunte le meme chemin en sens inverse, avec
 * {@code content.post.published} -- c'est pourquoi content-service reemet ce
 * type-la plutot qu'un type nouveau, qui serait acquitte puis ignore.</p>
 */
class DeletedPostLeavesTheFeedTests {

    private final FeedProjectionCommandService commands = mock(FeedProjectionCommandService.class);
    private final ProcessedEventRepository receipts = mock(ProcessedEventRepository.class);
    private final FeedEventConsumer consumer = new FeedEventConsumer(new ObjectMapper(), commands, receipts);

    @Test
    @DisplayName("content.post.deleted rend la publication indisponible dans le fil")
    void aDeletedPostBecomesUnavailable() throws Exception {
        UUID event = UUID.randomUUID();
        UUID post = UUID.randomUUID();
        when(receipts.existsById(event)).thenReturn(false);

        consumer.content(event(event, post, "content.post.deleted", "DELETED"));

        ArgumentCaptor<FeedPost> projected = ArgumentCaptor.forClass(FeedPost.class);
        verify(commands).content(eq("content.post.deleted"), projected.capture(), eq(event.toString()));
        assertEquals(post, projected.getValue().postId());
        assertFalse(projected.getValue().available(), "une publication supprimée ne doit plus être servie");
    }

    @Test
    @DisplayName("content.post.archived aussi")
    void anArchivedPostBecomesUnavailable() throws Exception {
        UUID event = UUID.randomUUID();
        when(receipts.existsById(event)).thenReturn(false);

        consumer.content(event(event, UUID.randomUUID(), "content.post.archived", "ARCHIVED"));

        ArgumentCaptor<FeedPost> projected = ArgumentCaptor.forClass(FeedPost.class);
        verify(commands).content(eq("content.post.archived"), projected.capture(), eq(event.toString()));
        assertFalse(projected.getValue().available());
    }

    @Test
    @DisplayName("Desarchiver remet la publication dans le fil, sans type d'evenement nouveau")
    void unarchivingPutsThePostBack() throws Exception {
        UUID archived = UUID.randomUUID();
        UUID republished = UUID.randomUUID();
        UUID post = UUID.randomUUID();
        when(receipts.existsById(archived)).thenReturn(false);
        when(receipts.existsById(republished)).thenReturn(false);

        consumer.content(event(archived, post, "content.post.archived", "ARCHIVED"));
        consumer.content(event(republished, post, "content.post.published", "PUBLISHED"));

        ArgumentCaptor<FeedPost> projected = ArgumentCaptor.forClass(FeedPost.class);
        verify(commands).content(eq("content.post.published"), projected.capture(), eq(republished.toString()));
        assertTrue(projected.getValue().available(), "la publication désarchivée doit revenir dans le fil");
    }

    /**
     * La meme enveloppe que {@code JpaContentOutboxAdapter}, avec les champs
     * ajoutes en C6c : le consommateur doit les ignorer sans broncher.
     */
    private String event(UUID eventId, UUID postId, String eventType, String status) {
        return ("{\"eventId\":\"%s\",\"eventType\":\"%s\",\"eventVersion\":1,"
                + "\"producer\":\"content-service\",\"occurredAt\":\"2026-12-15T12:00:00Z\","
                + "\"payload\":{\"postId\":\"%s\",\"authorId\":\"a1\",\"status\":\"%s\",\"visibility\":\"PUBLIC\","
                + "\"referenceType\":\"NONE\",\"publishedAt\":\"2026-12-01T12:00:00Z\","
                + "\"pinnedAt\":null,\"commentsEnabled\":true}}").formatted(eventId, eventType, postId, status);
    }
}
