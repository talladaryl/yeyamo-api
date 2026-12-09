package com.yeyamo_mobile.api.media_service.interfaces.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.URI;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.yeyamo_mobile.api.media_service.application.MediaApplicationService;
import com.yeyamo_mobile.api.media_service.application.MediaContentPolicy;
import com.yeyamo_mobile.api.media_service.application.SignedUrlService;
import com.yeyamo_mobile.api.media_service.domain.model.ConsentStatus;
import com.yeyamo_mobile.api.media_service.domain.model.MediaAsset;
import com.yeyamo_mobile.api.media_service.domain.model.MediaStatus;
import com.yeyamo_mobile.api.media_service.domain.model.MediaType;

/**
 * C4 T1 : le contrat HTTP de {@code GET /api/v1/media/{id}/thumbnail}.
 *
 * <p>Avant ce correctif, cette route répondait <strong>400</strong> pour toutes
 * les miniatures de production : soit {@code THUMBNAIL_NOT_AVAILABLE} quand aucune
 * clé n'était enregistrée, soit {@code LEGACY_LOCAL_STORAGE_UNAVAILABLE} quand la
 * clé l'était sans le marqueur du magasin R2. Un 400 accuse la requête, qui est
 * pourtant correcte, et le {@code <Image>} du mobile ne retentait jamais.</p>
 */
class ThumbnailDeliveryTest {

    private final MediaApplicationService service = mock(MediaApplicationService.class);
    private final MediaContentPolicy policy = mock(MediaContentPolicy.class);
    private final SignedUrlService signedUrlService = mock(SignedUrlService.class);

    private UUID id;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        id = UUID.randomUUID();
        when(service.metadata(id)).thenReturn(asset(MediaType.IMAGE));
        mvc = MockMvcBuilders
                .standaloneSetup(new MediaController(service, policy, signedUrlService, true, Duration.ofMinutes(10)))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    @DisplayName("Aucune miniature : 404 THUMBNAIL_NOT_READY, et rien n'est lu")
    void aMissingThumbnailAnswers404() throws Exception {
        when(service.thumbnailLocation(id)).thenReturn(Optional.empty());

        mvc.perform(get("/api/v1/media/{id}/thumbnail", id))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("THUMBNAIL_NOT_READY"));

        // Aucune tentative de lecture ni de signature : la décision se prend sur la clé.
        verify(service, never()).presignedRead(anyString(), any(), anyString());
        verify(service, never()).openForDelivery(anyString(), anyString());
    }

    @Test
    @DisplayName("Une miniature servable redirige vers l'adresse PUBLIQUE, sans signature")
    void aServableThumbnailRedirectsToThePublicAddress() throws Exception {
        String key = "r2/public/thumbnails/2026/12/" + id + ".jpg";
        when(service.thumbnailLocation(id))
                .thenReturn(Optional.of(new MediaApplicationService.ContentLocation(key, "image/jpeg")));
        when(service.publicRead(key))
                .thenReturn(Optional.of(URI.create("https://media.yeyamo.com/thumbnails/2026/12/" + id + ".jpg")));

        mvc.perform(get("/api/v1/media/{id}/thumbnail", id))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        "https://media.yeyamo.com/thumbnails/2026/12/" + id + ".jpg"));

        // L'adresse publique est préférée : aucune signature n'est demandée.
        verify(service, never()).presignedRead(anyString(), any(), anyString());
    }

    @Test
    @DisplayName("Sans adresse publique, la miniature retombe sur l'adresse signée")
    void withoutAPublicAddressASignedOneIsUsed() throws Exception {
        String key = "r2/public/thumbnails/2026/12/" + id + ".jpg";
        when(service.thumbnailLocation(id))
                .thenReturn(Optional.of(new MediaApplicationService.ContentLocation(key, "image/jpeg")));
        when(service.publicRead(key)).thenReturn(Optional.empty());
        when(service.presignedRead(anyString(), any(), anyString()))
                .thenReturn(Optional.of(URI.create("https://abc.r2.cloudflarestorage.com/x?sig=abc")));

        mvc.perform(get("/api/v1/media/{id}/thumbnail", id))
                .andExpect(status().isFound());

        verify(service).presignedRead(anyString(), any(), anyString());
    }

    private MediaAsset asset(MediaType type) {
        MediaAsset media = new MediaAsset();
        media.setId(id);
        media.setOwnerId("owner-1");
        media.setStatus(MediaStatus.READY);
        media.setType(type);
        media.setContentType("image/jpeg");
        media.setConsentStatus(ConsentStatus.NOT_REQUIRED);
        return media;
    }
}
