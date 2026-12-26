package com.yeyamo_mobile.api.feed_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.feed_service.application.ranking.PersonalizedRankingStrategy;
import com.yeyamo_mobile.api.feed_service.domain.model.FeedCandidate;
import com.yeyamo_mobile.api.feed_service.domain.model.FeedMetric;
import com.yeyamo_mobile.api.feed_service.domain.model.FeedPost;
import com.yeyamo_mobile.api.feed_service.infrastructure.messaging.FeedEventConsumer;
import com.yeyamo_mobile.api.feed_service.infrastructure.messaging.ProcessedEventRepository;

/**
 * H2 2.3 - Une SORTIE et un EVENEMENT ne portent pas le meme bouton.
 *
 * <p><strong>Ce qui se passait.</strong> Le fil affichait « Acceder au groupe »
 * sur TOUTE publication d'activite, evenements de partenaire compris -- alors
 * qu'un evenement n'a pas de groupe de discussion en V1 (decision T2-C). Le
 * bouton menait donc a une conversation qui n'existe pas.</p>
 *
 * <p><strong>Pourquoi la regle ne s'appliquait pas ici.</strong> Une sortie et un
 * evenement partagent le meme {@code referenceType} : « EVENT ». Seul
 * {@code referenceSubtype} les distingue. content-service le posait sur la
 * publication depuis T2-C 2.4, mais :</p>
 * <ol>
 *   <li>son outbox ne l'emettait pas ({@code JpaContentOutboxAdapter} envoyait
 *       {@code referenceTitle} et {@code referenceState}, jamais le sous-type) ;</li>
 *   <li>{@code FeedItem} n'avait pas le champ -- il n'y avait donc rien pour le
 *       transporter, meme emis ;</li>
 *   <li>et la carte du fil ecrivait « Acceder au groupe » en dur.</li>
 * </ol>
 *
 * <p>Le DETAIL d'une publication appliquait la regle, lui, parce qu'il lit
 * content-service directement : c'est ce qui rendait le defaut invisible en
 * relisant le code mobile seul.</p>
 *
 * <p>Ce test couvre la chaine entiere cote serveur, de la charge utile de
 * l'evenement jusqu'a l'element du fil. Le choix du libelle lui-meme est tenu
 * cote mobile par {@code feedActionLabel}, verifie par le harnais
 * {@code _test_feed_activity_button.js}.</p>
 */
class OutingAndEventDifferInTheFeedTest {

    private final FeedProjectionCommandService commands = mock(FeedProjectionCommandService.class);
    private final ProcessedEventRepository receipts = mock(ProcessedEventRepository.class);
    private final FeedEventConsumer consumer = new FeedEventConsumer(new ObjectMapper(), commands, receipts);

    // ---- 1. L'evenement porte le sous-type, le consommateur le garde ------

    @Test
    @DisplayName("Un evenement de partenaire est projete comme EVENT")
    void aPartnerEventIsProjectedAsEvent() throws Exception {
        assertEquals("EVENT", projectedSubtype("\"referenceSubtype\":\"EVENT\","));
    }

    @Test
    @DisplayName("Une sortie est projetee comme OUTING")
    void anOutingIsProjectedAsOuting() throws Exception {
        assertEquals("OUTING", projectedSubtype("\"referenceSubtype\":\"OUTING\","));
    }

    /**
     * Une publication d'avant ce lot n'a pas le champ, et ce n'est pas une panne.
     *
     * <p>Nul se lit comme une sortie cote mobile -- avant T2-C, une reference
     * « EVENT » ne pouvait etre qu'une sortie. La carte garde donc son libelle
     * d'avant, et reprendra le bon a la prochaine mise a jour.</p>
     */
    @Test
    @DisplayName("Un evenement sans le champ reste valide, sous-type nul")
    void anEventWithoutTheFieldStaysValid() throws Exception {
        assertNull(projectedSubtype(""));
    }

    /** La casse ne doit pas decider d'un bouton. */
    @Test
    @DisplayName("Le sous-type est normalise en majuscules")
    void theSubtypeIsNormalisedToUpperCase() throws Exception {
        assertEquals("EVENT", projectedSubtype("\"referenceSubtype\":\"event\","));
    }

    @Test
    @DisplayName("Un sous-type vide est un sous-type absent")
    void ablankSubtypeIsNoSubtype() {
        assertNull(post("EVENT", "event-42", "   ").referenceSubtype());
    }

    // ---- 2. Le fil le rend ------------------------------------------------

    @Test
    @DisplayName("L'element du fil porte le sous-type d'un evenement")
    void theFeedItemCarriesTheSubtypeOfAnEvent() {
        FeedItem item = organicItem(post("EVENT", "event-42", "EVENT"));

        assertEquals("EVENT", item.referenceSubtype());
        assertEquals("EVENT", item.referenceType(), "le type ne change pas : les deux le partagent");
        assertEquals("event-42", item.referenceId());
    }

    @Test
    @DisplayName("L'element du fil porte le sous-type d'une sortie")
    void theFeedItemCarriesTheSubtypeOfAnOuting() {
        assertEquals("OUTING", organicItem(post("EVENT", "outing-7", "OUTING")).referenceSubtype());
    }

    @Test
    @DisplayName("Sans sous-type, l'element le rend nul -- et non vide")
    void theFeedItemKeepsTheSubtypeNullWhenAbsent() {
        assertNull(organicItem(post("EVENT", "event-42", null)).referenceSubtype());
    }

    /** Une publication qui n'est pas une activite n'a pas de sous-type. */
    @Test
    @DisplayName("Une publication de lieu n'a pas de sous-type")
    void aPlacePostHasNoSubtype() {
        assertNull(organicItem(post("PLACE", "place-7", null)).referenceSubtype());
    }

    // ---- Montage ---------------------------------------------------------

    private String projectedSubtype(String subtypeField) throws Exception {
        UUID eventId = UUID.randomUUID();
        when(receipts.existsById(eventId)).thenReturn(false);

        consumer.content(publishedEvent(eventId, UUID.randomUUID(), subtypeField));

        ArgumentCaptor<FeedPost> projected = ArgumentCaptor.forClass(FeedPost.class);
        verify(commands).content(eq("content.post.published"), projected.capture(), eq(eventId.toString()));
        return projected.getValue().referenceSubtype();
    }

    private FeedItem organicItem(FeedPost post) {
        AdInjectionService ads = mock(AdInjectionService.class);
        when(ads.injectAds(anyList(), anyString(), anyInt(), anyString()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        var service = new FeedQueryService(
                new ReferenceTitleInTheFeedTests.StubProjection(
                        List.of(new FeedCandidate(post, FeedMetric.empty(post.postId())))),
                new ReferenceTitleInTheFeedTests.NoCache(),
                new PersonalizedRankingStrategy(), ads, new FeedMixProperties());
        return service.feed("u1", 0, 10, "corr-1").items().stream()
                .filter(FeedItem::isOrganic).findFirst().orElseThrow();
    }

    private FeedPost post(String referenceType, String referenceId, String referenceSubtype) {
        Instant now = Instant.parse("2026-12-26T12:00:00Z");
        return new FeedPost(UUID.randomUUID(), "author-1", "texte", "PUBLIC", "PUBLISHED", null,
                referenceType, referenceId, List.of(), List.of(), "CM", "fr", now, now, null,
                "Concert Tayc", null, referenceSubtype);
    }

    /** Un {@code content.post.published} reel, reduit a ce qui compte ici. */
    private String publishedEvent(UUID eventId, UUID postId, String subtypeField) {
        return """
                {"eventId":"%s","eventType":"content.post.published","eventVersion":1,
                 "producer":"content-service","occurredAt":"2026-12-26T12:00:00Z",
                 "payload":{"postId":"%s","authorId":"author-1","caption":"texte","visibility":"PUBLIC",
                 "status":"PUBLISHED","referenceType":"EVENT","referenceId":"event-42",%s
                 "mediaIds":[],"hashtags":[],"publishedAt":"2026-12-26T12:00:00Z"}}"""
                .formatted(eventId, postId, subtypeField);
    }
}
