package com.yeyamo_mobile.api.feed_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.feed_service.application.port.FeedCachePort;
import com.yeyamo_mobile.api.feed_service.application.port.FeedProjectionPort;
import com.yeyamo_mobile.api.feed_service.application.ranking.PersonalizedRankingStrategy;
import com.yeyamo_mobile.api.feed_service.domain.model.FeedCandidate;
import com.yeyamo_mobile.api.feed_service.domain.model.FeedMetric;
import com.yeyamo_mobile.api.feed_service.domain.model.FeedPost;
import com.yeyamo_mobile.api.feed_service.infrastructure.messaging.FeedEventConsumer;
import com.yeyamo_mobile.api.feed_service.infrastructure.messaging.ProcessedEventRepository;

/**
 * Le titre de l'element associe, de l'evenement jusqu'a la carte du fil (C6 0.3).
 *
 * <p>Ce que cela corrige. La carte « Associe a » du fil s'affichait sans titre :
 * « Lieu », sans dire lequel. Le type et l'identifiant etaient projetes depuis
 * C6c, le titre ne l'etait pas -- il n'existait que dans
 * {@code GET /api/v1/posts/&#123;id&#125;}, servi par content-service, donc sur la
 * page de detail seulement.</p>
 *
 * <p>La chaine testee ici est entiere : content-service pose
 * {@code referenceTitle} dans la charge utile de l'evenement, le consommateur le
 * place sur la publication projetee, et le service de lecture le rend sur
 * l'element du fil. Aucun maillon ne relit le titre chez le proprietaire de
 * l'element : une page de fil de vingt cartes ne declenche aucun appel de
 * plus.</p>
 *
 * <p>Et l'absence du titre reste un cas normal, pas une panne : les
 * publications projetees avant la migration V11 n'en ont pas, et la carte se
 * replie alors sur le libelle du type.</p>
 */
class ReferenceTitleInTheFeedTests {

    private final FeedProjectionCommandService commands = mock(FeedProjectionCommandService.class);
    private final ProcessedEventRepository receipts = mock(ProcessedEventRepository.class);
    private final FeedEventConsumer consumer = new FeedEventConsumer(new ObjectMapper(), commands, receipts);

    // ---- 1. L'evenement porte le titre, le consommateur le garde ---------

    @Test
    @DisplayName("Un evenement portant referenceTitle projette le titre")
    void theEventCarriesTheTitleIntoTheProjection() throws Exception {
        UUID event = UUID.randomUUID();
        UUID post = UUID.randomUUID();
        when(receipts.existsById(event)).thenReturn(false);

        consumer.content(publishedEvent(event, post, "EVENT", "event-42", "\"referenceTitle\":\"Festival Ngondo\","));

        ArgumentCaptor<FeedPost> projected = ArgumentCaptor.forClass(FeedPost.class);
        verify(commands).content(eq("content.post.published"), projected.capture(), eq(event.toString()));
        assertEquals("Festival Ngondo", projected.getValue().referenceTitle());
        assertEquals("EVENT", projected.getValue().referenceType());
        assertEquals("event-42", projected.getValue().referenceId());
    }

    @Test
    @DisplayName("Un evenement sans referenceTitle reste valide, titre nul")
    void anEventWithoutTheFieldStaysValid() throws Exception {
        UUID event = UUID.randomUUID();
        when(receipts.existsById(event)).thenReturn(false);

        consumer.content(publishedEvent(event, UUID.randomUUID(), "PLACE", "place-7", ""));

        ArgumentCaptor<FeedPost> projected = ArgumentCaptor.forClass(FeedPost.class);
        verify(commands).content(eq("content.post.published"), projected.capture(), eq(event.toString()));
        assertNull(projected.getValue().referenceTitle(),
                "une publication projetée avant V11 n'a pas de titre, et ce n'est pas une panne");
    }

    // ---- 2. Le fil rend le titre ----------------------------------------

    @Test
    @DisplayName("La carte du fil porte le titre de l'element associe")
    void theFeedItemCarriesTheTitle() {
        FeedPage page = feedOf(post("EVENT", "event-42", "Festival Ngondo")).feed("u1", 0, 10, "corr-1");

        FeedItem item = page.items().stream().filter(FeedItem::isOrganic).findFirst().orElseThrow();
        assertEquals("Festival Ngondo", item.referenceTitle());
        assertEquals("EVENT", item.referenceType());
        assertEquals("event-42", item.referenceId());
    }

    @Test
    @DisplayName("Sans titre, la carte du fil le rend nul -- et non vide")
    void theFeedItemKeepsTheTitleNullWhenAbsent() {
        FeedPage page = feedOf(post("PLACE", "place-7", null)).feed("u1", 0, 10, "corr-1");

        FeedItem item = page.items().stream().filter(FeedItem::isOrganic).findFirst().orElseThrow();
        assertNull(item.referenceTitle());
    }

    @Test
    @DisplayName("Le fil public rend le meme titre")
    void thePublicFeedCarriesTheTitleToo() {
        PublicFeedPage page = feedOf(post("ARTWORK", "artwork-3", "Masque Bamoun")).publicFeed(0, 10);

        assertEquals("Masque Bamoun", page.items().getFirst().referenceTitle());
    }

    @Test
    @DisplayName("Un titre vide est un titre absent")
    void aBlankTitleIsNoTitle() {
        assertNull(post("PLACE", "place-7", "   ").referenceTitle());
    }

    // ---- Montage ---------------------------------------------------------

    private FeedQueryService feedOf(FeedPost post) {
        AdInjectionService ads = mock(AdInjectionService.class);
        when(ads.injectAds(org.mockito.ArgumentMatchers.anyList(), org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyInt(), org.mockito.ArgumentMatchers.anyString()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        List<FeedCandidate> candidates = List.of(new FeedCandidate(post, FeedMetric.empty(post.postId())));
        return new FeedQueryService(new StubProjection(candidates), new NoCache(),
                new PersonalizedRankingStrategy(), ads, new FeedMixProperties());
    }

    private FeedPost post(String referenceType, String referenceId, String referenceTitle) {
        Instant now = Instant.parse("2026-07-13T12:00:00Z");
        return new FeedPost(UUID.randomUUID(), "author-1", "texte", "PUBLIC", "PUBLISHED", null,
                referenceType, referenceId, List.of(), List.of(), "CM", "fr", now, now, null, referenceTitle);
    }

    /** Un {@code content.post.published} reel, reduit a ce qui compte ici. */
    private String publishedEvent(UUID eventId, UUID postId, String referenceType, String referenceId, String titleField) {
        return """
                {"eventId":"%s","eventType":"content.post.published","eventVersion":1,
                 "producer":"content-service","occurredAt":"2026-07-13T12:00:00Z",
                 "payload":{"postId":"%s","authorId":"author-1","caption":"texte","visibility":"PUBLIC",
                 "status":"PUBLISHED","referenceType":"%s","referenceId":"%s",%s
                 "mediaIds":[],"hashtags":[],"publishedAt":"2026-07-13T12:00:00Z"}}"""
                .formatted(eventId, postId, referenceType, referenceId, titleField);
    }

    /**
     * Visible dans le paquet : {@code OutingAndEventDifferInTheFeedTest} (H2 2.3)
     * s'en sert plutot que de recopier le meme montage.
     */
    record StubProjection(List<FeedCandidate> values) implements FeedProjectionPort {
        public void savePost(FeedPost post) { }
        public Optional<FeedPost> findPost(UUID id) { return Optional.empty(); }
        public FeedMetric metric(UUID id) { return FeedMetric.empty(id); }
        public void saveMetric(FeedMetric metric) { }
        public void adjustSignal(String user, UUID post, double weight) { }
        public List<FeedCandidate> candidates(int limit) { return values; }
        public List<FeedCandidate> candidatesByAuthors(Set<String> authorIds, int limit) { return values; }
        public Map<String, Double> authorAffinities(String user) { return Map.of(); }
    }

    static class NoCache implements FeedCachePort {
        public Optional<FeedPage> get(String user, int page, int size) { return Optional.empty(); }
        public void put(FeedPage page) { }
        public void invalidate() { }
    }
}
