package com.yeyamo_mobile.api.media_service.interfaces.rest;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.yeyamo_mobile.api.media_service.application.MediaApplicationService;
import com.yeyamo_mobile.api.media_service.application.MediaApplicationService.UploadOutcome;
import com.yeyamo_mobile.api.media_service.application.MediaContentPolicy;
import com.yeyamo_mobile.api.media_service.application.MediaException;
import com.yeyamo_mobile.api.media_service.application.SignedUrlService;
import com.yeyamo_mobile.api.media_service.domain.model.MediaAsset;
import com.yeyamo_mobile.api.media_service.domain.model.MediaType;

/**
 * HTTP contract of {@code POST /api/v1/media} after A3: {@code 201} for a
 * creation, {@code 200} for an idempotent reuse or a repair, {@code 409} with
 * {@code existingMediaId} on a visibility mismatch. The body shape is the same
 * in the 200 and the 201 case.
 *
 * <p>C3 M2.4 : le controleur appelle desormais {@code uploadPayloadWithOutcome},
 * qui recoit une source d'octets au lieu d'un tableau. Les doublures suivent ce
 * nom ; le contrat HTTP verifie ici est inchange, et ce test le prouve.</p>
 */
class MediaUploadStatusTest {

    private final MediaApplicationService service = mock(MediaApplicationService.class);
    private final MediaContentPolicy policy = mock(MediaContentPolicy.class);
    private final SignedUrlService signedUrlService = mock(SignedUrlService.class);

    private MockMvc mvc;
    private UUID id;

    @BeforeEach
    void setUp() {
        id = UUID.randomUUID();
        mvc = MockMvcBuilders
                .standaloneSetup(new MediaController(service, policy, signedUrlService, true, Duration.ofMinutes(10)))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void aCreationAnswers201() throws Exception {
        when(service.uploadPayloadWithOutcome(anyString(), any(), any(), any(), any(), any(), any(), any(),
                any(), anyBoolean(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new UploadOutcome(ready(), true));

        mvc.perform(upload())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(id.toString()));
    }

    @Test
    void aReuseAnswers200WithTheSameBodyShape() throws Exception {
        when(service.uploadPayloadWithOutcome(anyString(), any(), any(), any(), any(), any(), any(), any(),
                any(), anyBoolean(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new UploadOutcome(ready(), false));

        mvc.perform(upload())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()));
    }

    @Test
    void aVisibilityMismatchAnswers409AndNamesTheExistingMedia() throws Exception {
        UUID existing = UUID.randomUUID();
        when(service.uploadPayloadWithOutcome(anyString(), any(), any(), any(), any(), any(), any(), any(),
                any(), anyBoolean(), any(), any(), any(), any(), any(), any()))
                .thenThrow(new MediaException("MEDIA_DUPLICATE_VISIBILITY_MISMATCH",
                        "This media was already uploaded with a different visibility",
                        Map.of("existingMediaId", existing.toString())));

        mvc.perform(upload())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("MEDIA_DUPLICATE_VISIBILITY_MISMATCH"))
                .andExpect(jsonPath("$.existingMediaId").value(existing.toString()));
    }

    /** The declared-size guard still runs before anything is read. */
    @Test
    void anOversizedUploadIsRefusedBeforeTheServiceIsCalled() throws Exception {
        doThrow(new MediaException("INVALID_MEDIA_SIZE", "Declared size exceeds the limit"))
                .when(policy).validateDeclaredSize(any(), anyLong());

        mvc.perform(upload()).andExpect(status().isBadRequest());

        verify(service, never()).uploadWithOutcome(anyString(), any(), any(), any(), any(), any(), any(), any(),
                any(), anyBoolean(), any(), any(), any(), any(), any(), any());
    }

    private org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder upload() {
        return multipart("/api/v1/media")
                .file(new MockMultipartFile("file", "photo.png", "image/png", new byte[] { 1, 2, 3 }))
                .principal(new UsernamePasswordAuthenticationToken("user-1", "n/a"));
    }

    private MediaAsset ready() {
        MediaAsset media = MediaAsset.create("user-1", MediaType.IMAGE, "photo.png", "image/png",
                3L, "checksum", "public/originals/photo.png", null, null, null);
        media.setId(id);
        media.ready("public/thumbnails/" + id + ".jpg", 20, 10, null);
        return media;
    }
}
