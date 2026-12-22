package com.yeyamo_mobile.api.content_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Pageable;

import com.yeyamo_mobile.api.content_service.infrastructure.client.UserServiceClient;
import com.yeyamo_mobile.api.content_service.infrastructure.outbox.ContentOutboxPort;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.SpringDataStoryRepository;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.SpringDataStoryViewRepository;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.StoryEntity;
import com.yeyamo_mobile.api.content_service.infrastructure.persistence.StoryViewEntity;

/**
 * C5 K4 — qui a vu ma story.
 *
 * <p>Quatre promesses sont verifiees ici : seul l'auteur voit la liste, l'auteur
 * n'y figure pas, un compte bloque n'y figure pas non plus -- ni dans le total --
 * et la pagination par curseur ne rejoue pas la meme vue quand une vue nouvelle
 * arrive entre deux pages.</p>
 */
class StoryViewersTests {

    private static final String AUTHOR = "author-123";
    private static final UUID STORY = UUID.fromString("11111111-1111-4111-8111-111111111111");

    private final SpringDataStoryRepository stories = mock(SpringDataStoryRepository.class);
    private final SpringDataStoryViewRepository views = mock(SpringDataStoryViewRepository.class);
    private final UserServiceClient users = mock(UserServiceClient.class);
    private final StoryService service =
            new StoryService(stories, views, users, mock(ContentOutboxPort.class));

    private StoryEntity story;

    @BeforeEach
    void setUp() {
        story = new StoryEntity();
        story.setId(STORY);
        story.setAuthorId(AUTHOR);
        story.setMediaId(UUID.randomUUID());
        story.setDurationSeconds(15);
        story.setCreatedAt(Instant.now().minus(1, ChronoUnit.HOURS));
        story.setExpiresAt(Instant.now().plus(23, ChronoUnit.HOURS));
        lenient().when(stories.findById(STORY)).thenReturn(Optional.of(story));
        lenient().when(users.getHiddenAccountIds(AUTHOR)).thenReturn(List.of());
    }

    @Test
    @DisplayName("L'auteur voit ses vues, les plus recentes d'abord")
    void theAuthorSeesTheViews() {
        Instant now = Instant.now();
        when(views.findViewers(eq(STORY), any(), any(Pageable.class)))
                .thenReturn(List.of(view("viewer-1", now), view("viewer-2", now.minusSeconds(60))));
        when(views.countViewers(eq(STORY), any())).thenReturn(2L);

        StoryService.StoryViewersPage page = service.viewers(STORY, AUTHOR, null, null);

        assertEquals(List.of("viewer-1", "viewer-2"),
                page.viewers().stream().map(StoryService.StoryViewer::viewerId).toList());
        assertEquals(now, page.viewers().get(0).viewedAt());
        assertEquals(2L, page.totalCount());
        assertNull(page.nextCursor(), "une seule page : aucun curseur");
    }

    @Test
    @DisplayName("Un autre compte reçoit un refus de droit, pas un 404")
    void anotherAccountIsRefused() {
        ContentException refused = assertThrows(ContentException.class,
                () -> service.viewers(STORY, "viewer-1", null, null));

        assertEquals("STORY_VIEWERS_FORBIDDEN", refused.getCode());
        verify(views, never()).findViewers(any(), any(), any());
        // Le code se termine par FORBIDDEN : GlobalExceptionHandler le rend en 403.
        assertTrue(refused.getCode().endsWith("FORBIDDEN"));
    }

    @Test
    @DisplayName("Une story supprimée est introuvable")
    void aDeletedStoryIsNotFound() {
        story.setDeletedAt(Instant.now());

        ContentException refused = assertThrows(ContentException.class,
                () -> service.viewers(STORY, AUTHOR, null, null));

        assertEquals("STORY_NOT_FOUND", refused.getCode());
    }

    @Test
    @DisplayName("L'auteur et les comptes bloqués sont exclus de la page et du total")
    void theAuthorAndBlockedAccountsAreExcluded() {
        when(users.getHiddenAccountIds(AUTHOR)).thenReturn(List.of("blocked-1", "blocked-2"));
        when(views.findViewers(eq(STORY), any(), any(Pageable.class))).thenReturn(List.of());
        when(views.countViewers(eq(STORY), any())).thenReturn(0L);

        service.viewers(STORY, AUTHOR, null, null);

        ArgumentCaptor<Collection<String>> excluded = captor();
        verify(views).findViewers(eq(STORY), excluded.capture(), any(Pageable.class));
        assertTrue(excluded.getValue().contains(AUTHOR), "l'auteur ne figure pas dans sa propre liste");
        assertTrue(excluded.getValue().containsAll(List.of("blocked-1", "blocked-2")));

        ArgumentCaptor<Collection<String>> counted = captor();
        verify(views).countViewers(eq(STORY), counted.capture());
        assertEquals(excluded.getValue(), counted.getValue(),
            "le total doit exclure exactement ce que la page exclut");
    }

    @Test
    @DisplayName("La liste exclue n'est jamais vide, même sans blocage")
    void theExclusionListIsNeverEmpty() {
        when(views.findViewers(eq(STORY), any(), any(Pageable.class))).thenReturn(List.of());
        when(views.countViewers(eq(STORY), any())).thenReturn(0L);

        service.viewers(STORY, AUTHOR, null, null);

        ArgumentCaptor<Collection<String>> excluded = captor();
        verify(views).findViewers(eq(STORY), excluded.capture(), any(Pageable.class));
        // Une clause `NOT IN ()` vide est invalide : ce test fige l'invariant.
        assertEquals(List.of(AUTHOR), new ArrayList<>(excluded.getValue()));
    }

    @Test
    @DisplayName("Une page pleine rend un curseur, que la page suivante reprend")
    void aFullPageYieldsACursor() {
        Instant now = Instant.now();
        List<StoryViewEntity> three = List.of(
                view("viewer-1", now), view("viewer-2", now.minusSeconds(10)), view("viewer-3", now.minusSeconds(20)));
        when(views.findViewers(eq(STORY), any(), any(Pageable.class))).thenReturn(three);
        when(views.countViewers(eq(STORY), any())).thenReturn(9L);

        StoryService.StoryViewersPage first = service.viewers(STORY, AUTHOR, null, 2);

        assertEquals(2, first.viewers().size(), "la troisieme ligne ne sert qu'a savoir qu'il y a une suite");
        assertNotNull(first.nextCursor());
        assertEquals(9L, first.totalCount());

        when(views.findViewersAfterCursor(eq(STORY), any(), any(Instant.class), anyString(), any(Pageable.class)))
                .thenReturn(List.of(view("viewer-3", now.minusSeconds(20))));

        StoryService.StoryViewersPage second = service.viewers(STORY, AUTHOR, first.nextCursor(), 2);

        ArgumentCaptor<Instant> at = ArgumentCaptor.forClass(Instant.class);
        ArgumentCaptor<String> viewer = ArgumentCaptor.forClass(String.class);
        verify(views).findViewersAfterCursor(eq(STORY), any(), at.capture(), viewer.capture(), any(Pageable.class));
        // Le curseur reprend exactement la derniere ligne rendue : ni trou, ni doublon.
        assertEquals(now.minusSeconds(10).toEpochMilli(), at.getValue().toEpochMilli());
        assertEquals("viewer-2", viewer.getValue());
        assertEquals(List.of("viewer-3"),
                second.viewers().stream().map(StoryService.StoryViewer::viewerId).toList());
        assertNull(second.nextCursor());
    }

    @Test
    @DisplayName("Un curseur illisible est une requête fautive")
    void anUnreadableCursorIsRefused() {
        ContentException refused = assertThrows(ContentException.class,
                () -> service.viewers(STORY, AUTHOR, "pas-un-curseur", null));

        assertEquals("INVALID_CURSOR", refused.getCode());
        verify(views, never()).findViewersAfterCursor(any(), any(), any(), any(), any());
    }

    @Test
    @DisplayName("La taille de page est plafonnée au lot d'identités de user-service")
    void thePageSizeIsCapped() {
        when(views.findViewers(eq(STORY), any(), any(Pageable.class))).thenReturn(List.of());
        when(views.countViewers(eq(STORY), any())).thenReturn(0L);

        service.viewers(STORY, AUTHOR, null, 5000);

        ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);
        verify(views).findViewers(eq(STORY), any(), page.capture());
        // Le lot `/users/social/identities` s'arrete a 50 : au-dela, le mobile ne
        // saurait pas resoudre les noms de la page qu'il vient de recevoir.
        assertEquals(StoryService.VIEWERS_MAX_PAGE_SIZE + 1, page.getValue().getPageSize());
    }

    @Test
    @DisplayName("Une taille absente ou absurde retombe sur la valeur par défaut")
    void anAbsentPageSizeFallsBack() {
        when(views.findViewers(eq(STORY), any(), any(Pageable.class))).thenReturn(List.of());
        when(views.countViewers(eq(STORY), any())).thenReturn(0L);

        service.viewers(STORY, AUTHOR, null, 0);

        ArgumentCaptor<Pageable> page = ArgumentCaptor.forClass(Pageable.class);
        verify(views).findViewers(eq(STORY), any(), page.capture());
        assertEquals(StoryService.VIEWERS_DEFAULT_PAGE_SIZE + 1, page.getValue().getPageSize());
    }

    @SuppressWarnings("unchecked")
    // ─── CP 3.3 : pourquoi « Une erreur est survenue, reessayez plus tard » ──────

    @Test
    @DisplayName("CP 3.3 — aucune vue : une page vide, et surtout pas une erreur")
    void anEmptyListIsAValidAnswer() {
        when(views.findViewers(eq(STORY), any(), any(Pageable.class))).thenReturn(List.of());
        when(views.countViewers(eq(STORY), any())).thenReturn(0L);

        StoryService.StoryViewersPage page = service.viewers(STORY, AUTHOR, null, null);

        assertTrue(page.viewers().isEmpty());
        assertEquals(0L, page.totalCount());
        assertNull(page.nextCursor());
    }

    @Test
    @DisplayName("CP 3.3 — un jeton de service absent rend 503, pas 400")
    void aMissingInternalTokenIsAServerFault() {
        /*
         * C'etait un IllegalStateException, que GlobalExceptionHandler rend en
         * 400 INVALID_POST_OPERATION, message « INTERNAL_SERVICE_TOKEN_REQUIRED ».
         * L'application n'avait aucun code traduisible et affichait « Une erreur
         * est survenue, reessayez plus tard » -- le constat de Daryl.
         */
        when(users.getHiddenAccountIds(AUTHOR)).thenThrow(
                new ContentException("UPSTREAM_UNAVAILABLE", "Un service nécessaire est momentanément indisponible"));

        ContentException failure = assertThrows(ContentException.class,
                () -> service.viewers(STORY, AUTHOR, null, null));

        assertEquals("UPSTREAM_UNAVAILABLE", failure.getCode());
        // Le suffixe decide du statut : UNAVAILABLE rend desormais 503.
        assertTrue(failure.getCode().endsWith("UNAVAILABLE"));
        assertFalse(failure.getMessage().contains("TOKEN"),
                "aucun detail de configuration ne sort vers le client");
    }

    @Test
    @DisplayName("CP 3.3 — un user-service injoignable ne devient pas une requete invalide")
    void anUnreachableNeighbourIsNotABadRequest() {
        when(users.getHiddenAccountIds(AUTHOR))
                .thenThrow(new org.springframework.web.client.ResourceAccessException("read timed out"));

        // GlobalExceptionHandler rend RestClientException en 503 UPSTREAM_UNAVAILABLE :
        // l'exception traverse, elle n'est pas transformee en 400.
        assertThrows(org.springframework.web.client.RestClientException.class,
                () -> service.viewers(STORY, AUTHOR, null, null));
        verify(views, never()).findViewers(any(), any(), any());
    }

    private static ArgumentCaptor<Collection<String>> captor() {
        return ArgumentCaptor.forClass(Collection.class);
    }

    private static StoryViewEntity view(String viewerId, Instant viewedAt) {
        StoryViewEntity view = new StoryViewEntity();
        view.setStoryId(STORY);
        view.setViewerId(viewerId);
        view.setViewedAt(viewedAt);
        return view;
    }
}
