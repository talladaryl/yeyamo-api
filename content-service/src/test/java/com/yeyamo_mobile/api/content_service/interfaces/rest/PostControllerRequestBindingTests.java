package com.yeyamo_mobile.api.content_service.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.MissingRequestHeaderException;

import com.yeyamo_mobile.api.content_service.application.PostApplicationService;

/**
 * La liaison de requete de {@code GET /api/v1/posts/me}, et le code renvoye quand
 * elle echoue.
 *
 * <p>C1 S3. Le mobile appelle {@code GET /posts/me} SANS aucun parametre : c'est
 * le seul appel que fait {@code profile.api.ts}. Le premier test fige ce contrat
 * -- la valeur par defaut de {@code limit} doit suffire, et la reponse doit etre
 * 200. Les suivants verifient que lorsqu'un 400 survient vraiment, le corps porte
 * un code que le mobile sait traduire, et non le seul {@code "title": "Bad
 * Request"} du corps RFC 7807 par defaut.</p>
 *
 * <p>Montage autonome : le controleur reel et l'advice reel, sans contexte Spring
 * ni base de donnees, pour que la suite reste rapide.</p>
 */
class PostControllerRequestBindingTests {

  private static final Authentication AUTHOR =
      new UsernamePasswordAuthenticationToken("author-1", "n/a", List.of());

  private PostApplicationService service;
  private MockMvc mvc;

  @BeforeEach
  void setUp() {
    service = mock(PostApplicationService.class);
    // C5 K1.3. Le controleur recoit le garde de creation partenaire. Une doublure
    // qui n'interdit rien : ces tests portent sur la LIAISON des requetes, pas sur
    // le droit de publier -- celui-la a ses propres tests
    // (`PartnerCreationGuardTests`).
    // T2-A : le controleur recoit aussi le client qui decide qui peut lire le
    // contenu de qui. Une doublure qui ne refuse rien, pour la meme raison.
    mvc = MockMvcBuilders.standaloneSetup(new PostController(service,
            mock(com.yeyamo_mobile.api.content_service.partner.PartnerCreationGuard.class),
            mock(com.yeyamo_mobile.api.content_service.infrastructure.client.UserServiceClient.class)))
        .setControllerAdvice(new GlobalExceptionHandler())
        .build();
  }

  @Test
  void myPostsWithoutAnyParameterSucceedsWithTheDefaultLimit() throws Exception {
    when(service.myPosts("author-1", 50)).thenReturn(List.of());

    MockHttpServletResponse response = mvc.perform(get("/api/v1/posts/me").principal(AUTHOR))
        .andReturn().getResponse();

    assertEquals(200, response.getStatus(), response.getContentAsString());
    assertEquals("[]", response.getContentAsString());
    verify(service).myPosts("author-1", 50);
  }

  @Test
  void myPostsAcceptsAnExplicitLimit() throws Exception {
    when(service.myPosts("author-1", 10)).thenReturn(List.of());

    MockHttpServletResponse response =
        mvc.perform(get("/api/v1/posts/me").param("limit", "10").principal(AUTHOR))
            .andReturn().getResponse();

    assertEquals(200, response.getStatus(), response.getContentAsString());
    verify(service).myPosts("author-1", 10);
  }

  /**
   * C6c L2. Un type d'association inconnu doit repondre 400 avec un code, et non
   * le seul {@code "title": "Bad Request"} du corps RFC 7807 par defaut.
   */
  @Test
  void anUnknownReferenceTypeAnswersFourHundredWithACode() throws Exception {
    MockHttpServletResponse response = mvc.perform(post("/api/v1/posts")
            .principal(AUTHOR)
            .contentType("application/json")
            .content("{\"caption\":\"Bonjour\",\"referenceType\":\"BANANE\",\"referenceId\":\"42\"}"))
        .andReturn().getResponse();

    String body = response.getContentAsString();
    assertEquals(400, response.getStatus(), body);
    assertTrue(body.contains("\"code\":\"INVALID_REQUEST_BODY\""), body);
    assertFalse(body.contains("Bad Request"), body);
    // Ni la valeur refusee, ni la legende : un corps de publication porte du texte
    // ecrit par la personne.
    assertFalse(body.contains("BANANE"), body);
    assertFalse(body.contains("Bonjour"), body);
  }

  /** Les types connus, eux, passent la liaison : la liste de L1 vient de la. */
  @Test
  void everySupportedReferenceTypeBinds() throws Exception {
    // Le service est une doublure : il doit rendre une publication, sinon c'est
    // la SERIALISATION qui echoue et non la liaison, qui est l'objet du test.
    com.yeyamo_mobile.api.content_service.domain.model.Post draft =
        com.yeyamo_mobile.api.content_service.domain.model.Post.draft("author-1", "Bonjour",
            com.yeyamo_mobile.api.content_service.domain.model.PostVisibility.PUBLIC, null, List.of(), java.util.Set.of());
    when(service.createDraft(org.mockito.ArgumentMatchers.anyString(),
        org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
        org.mockito.ArgumentMatchers.any())).thenReturn(draft);

    for (String type : List.of("PLACE", "EVENT", "ARTWORK", "CULTURE_CONTENT",
        "LANGUAGE_LESSON", "CULTURE_CHALLENGE", "ARTISAN", "NONE")) {
      MockHttpServletResponse response = mvc.perform(post("/api/v1/posts")
              .principal(AUTHOR)
              .contentType("application/json")
              .content("{\"referenceType\":\"" + type + "\"}"))
          .andReturn().getResponse();
      // Le service est une doublure : seule la LIAISON est verifiee ici, donc
      // tout sauf 400 prouve que le type est reconnu.
      assertEquals(201, response.getStatus(), type + " -> " + response.getContentAsString());
    }
  }

  @Test
  void anUnparsableLimitAnswersWithAnExplicitCodeRatherThanABareTitle() throws Exception {
    MockHttpServletResponse response =
        mvc.perform(get("/api/v1/posts/me").param("limit", "beaucoup").principal(AUTHOR))
            .andReturn().getResponse();

    String body = response.getContentAsString();
    assertEquals(400, response.getStatus(), body);
    assertTrue(body.contains("\"code\":\"INVALID_PARAMETER\""), body);
    assertTrue(body.contains("limit"), body);
    // Le corps RFC 7807 par defaut n'a pas de code : il porte « Bad Request » et
    // rien d'autre. C'est ce que le mobile prenait pour un code metier.
    assertFalse(body.contains("Bad Request"), body);
    // La valeur refusee n'est pas renvoyee : une valeur de requete peut porter une
    // donnee personnelle.
    assertFalse(body.contains("beaucoup"), body);
  }

  /**
   * C2 F3. Le chemin qui produirait un 400 sur une publication : un identifiant qui
   * n'est pas un UUID tombe sur {@code GET /posts/{id}} et leve
   * {@code MethodArgumentTypeMismatchException}. Spring MVC prefere le litteral
   * {@code /me} a {@code /{id}}, donc {@code /posts/me} n'emprunte PAS ce chemin --
   * le premier test le prouve. Mais si un 400 de ce genre survient, il doit porter
   * un code nomme, pas le seul {@code "title": "Bad Request"} du corps RFC 7807.
   */
  @Test
  void anIdentifierThatIsNotAUuidAnswersWithAnExplicitCode() throws Exception {
    MockHttpServletResponse response =
        mvc.perform(get("/api/v1/posts/pas-un-uuid").principal(AUTHOR)).andReturn().getResponse();

    String body = response.getContentAsString();
    assertEquals(400, response.getStatus(), body);
    assertTrue(body.contains("\"code\":\"INVALID_PARAMETER\""), body);
    assertTrue(body.contains("id"), body);
    assertFalse(body.contains("Bad Request"), body);
    assertFalse(body.contains("pas-un-uuid"), body);
  }

  @Test
  void aMissingRequiredHeaderAnswersWithAnExplicitCode() {
    MissingRequestHeaderException missing = mock(MissingRequestHeaderException.class);
    when(missing.getHeaderName()).thenReturn("X-User-Id");

    ResponseEntity<java.util.Map<String, Object>> response =
        new GlobalExceptionHandler().header(missing);

    assertEquals(HttpStatus.BAD_REQUEST, response.getStatusCode());
    assertEquals("MISSING_HEADER", response.getBody().get("code"));
    assertTrue(String.valueOf(response.getBody().get("message")).contains("X-User-Id"));
  }
}
