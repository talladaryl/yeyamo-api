package com.yeyamo_mobile.api.content_service.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.yeyamo_mobile.api.content_service.application.ContentException;
import com.yeyamo_mobile.api.content_service.application.PostApplicationService;
import com.yeyamo_mobile.api.content_service.infrastructure.client.UserServiceClient;

/**
 * Contrôle de sécurité de la phase 1 : les publications d'un profil privé.
 *
 * <p>{@code GET /api/v1/posts/authors/{authorId}} rendait les publications de
 * n'importe quel auteur a n'importe quel compte connecte. Tant que user-service
 * refusait l'en-tete d'un profil prive d'un 403, l'ecran s'arretait avant d'y
 * arriver ; depuis que cet en-tete repond 200 -- nomme, contenu ferme --, c'est
 * cette route qui doit refuser.</p>
 *
 * <p><strong>Ces tests echouaient avant la correction</strong> : la route ne
 * consultait personne et rendait toujours la liste.</p>
 */
class PrivateAuthorPostsAreRefusedTests {

    private static final Authentication VIEWER =
            new UsernamePasswordAuthenticationToken("5", "n/a", List.of());

    private PostApplicationService service;
    private UserServiceClient users;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        service = mock(PostApplicationService.class);
        users = mock(UserServiceClient.class);
        mvc = MockMvcBuilders.standaloneSetup(new PostController(service,
                        mock(com.yeyamo_mobile.api.content_service.partner.PartnerCreationGuard.class), users))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("un non-abonné reçoit une liste vide, et la base n'est même pas lue")
    void aNonFollowerGetsAnEmptyListAndTheDatabaseIsNotRead() throws Exception {
        when(users.canSeeAuthorContent("5", "4")).thenReturn(false);

        MockHttpServletResponse response = mvc.perform(get("/api/v1/posts/authors/4").principal(VIEWER))
                .andReturn().getResponse();

        assertEquals(200, response.getStatus());
        assertEquals("[]", response.getContentAsString());
        verify(service, never()).publicPostsByAuthor(anyString(), anyInt());
    }

    @Test
    @DisplayName("un abonné reçoit les publications")
    void aFollowerGetsThePosts() throws Exception {
        when(users.canSeeAuthorContent("5", "4")).thenReturn(true);
        when(service.publicPostsByAuthor(eq("4"), anyInt())).thenReturn(List.of());

        MockHttpServletResponse response = mvc.perform(get("/api/v1/posts/authors/4").principal(VIEWER))
                .andReturn().getResponse();

        assertEquals(200, response.getStatus());
        verify(service).publicPostsByAuthor(eq("4"), anyInt());
    }

    @Test
    @DisplayName("le propriétaire n'a pas besoin d'être interrogé : il voit toujours ses publications")
    void theOwnerIsNeverRefused() throws Exception {
        Authentication owner = new UsernamePasswordAuthenticationToken("4", "n/a", List.of());
        when(users.canSeeAuthorContent("4", "4")).thenReturn(true);
        when(service.publicPostsByAuthor(eq("4"), anyInt())).thenReturn(List.of());

        MockHttpServletResponse response = mvc.perform(get("/api/v1/posts/authors/4").principal(owner))
                .andReturn().getResponse();

        assertEquals(200, response.getStatus());
        verify(service).publicPostsByAuthor(eq("4"), anyInt());
    }

    @Test
    @DisplayName("une vérification impossible refuse le contenu, elle ne l'ouvre pas")
    void anUnavailableCheckRefusesTheContent() throws Exception {
        when(users.canSeeAuthorContent("5", "4"))
                .thenThrow(new ContentException("UPSTREAM_UNAVAILABLE",
                        "Un service nécessaire est momentanément indisponible"));

        MockHttpServletResponse response = mvc.perform(get("/api/v1/posts/authors/4").principal(VIEWER))
                .andReturn().getResponse();

        assertEquals(503, response.getStatus(), "refus fermé, jamais une liste rendue par défaut");
        assertTrue(response.getContentAsString().contains("UPSTREAM_UNAVAILABLE"));
        verify(service, never()).publicPostsByAuthor(anyString(), anyInt());
    }
}
