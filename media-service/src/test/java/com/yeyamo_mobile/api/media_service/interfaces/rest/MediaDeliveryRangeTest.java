package com.yeyamo_mobile.api.media_service.interfaces.rest;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.FileSystemResource;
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
 * Delivery contract of {@code GET /api/v1/media/{id}/content} (RAPPORT_14 §2).
 *
 * <p>Uses a standalone MockMvc so the real message converters run: the
 * {@code Content-Range} and sliced {@code Content-Length} of a 206 are written
 * by {@code ResourceRegionHttpMessageConverter}, not by the controller, so
 * asserting them requires the converter to be in the chain.</p>
 */
class MediaDeliveryRangeTest {

    private static final String KEY = "public/originals/clip.mp4";

    private final MediaApplicationService service = mock(MediaApplicationService.class);
    private final MediaContentPolicy policy = mock(MediaContentPolicy.class);
    private final SignedUrlService signedUrlService = mock(SignedUrlService.class);

    @TempDir Path storage;
    private Path file;
    private byte[] bytes;
    private UUID id;
    private MockMvc mvc;

    private MockMvc build(boolean redirectEnabled) {
        return MockMvcBuilders
                .standaloneSetup(new MediaController(service, policy, signedUrlService,
                        redirectEnabled, Duration.ofMinutes(10)))
                .build();
    }

    @BeforeEach
    void setUp() throws Exception {
        id = UUID.randomUUID();
        // 10 000 bytes of non-uniform content so a sliced response cannot pass
        // by accident and boundary offsets are easy to reason about.
        bytes = new byte[10_000];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) (i % 251);
        file = storage.resolve("clip.mp4");
        Files.write(file, bytes);

        when(service.metadata(id)).thenReturn(asset(id, MediaType.VIDEO));
        when(service.contentLocation(id, false))
                .thenReturn(new MediaApplicationService.ContentLocation(KEY, "video/mp4"));
        when(service.presignedRead(anyString(), any(), anyString())).thenReturn(Optional.empty());
        when(service.seekable(KEY)).thenReturn(Optional.of(new FileSystemResource(file)));
        mvc = build(true);
    }

    @Test
    void servesTheFullBodyAndAdvertisesRangesWhenNoRangeIsRequested() throws Exception {
        mvc.perform(get("/api/v1/media/{id}/content", id))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
                .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, bytes.length))
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "video/mp4"))
                .andExpect(content().bytes(bytes));
    }

    @Test
    void servesTheExactTwoFirstBytesAsPartialContent() throws Exception {
        mvc.perform(get("/api/v1/media/{id}/content", id).header(HttpHeaders.RANGE, "bytes=0-1"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 0-1/" + bytes.length))
                .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, 2))
                .andExpect(content().bytes(new byte[] { bytes[0], bytes[1] }));
    }

    /**
     * The sequence that was failing on the iPhone. AVPlayer probes two bytes to
     * learn the length, then asks for the whole file in a single range. The
     * earlier implementation capped that second response at 1 MiB and AVPlayer
     * rejected it with CoreMediaErrorDomain -12939 "content range mismatch".
     * This test replaces the two that asserted the cap.
     */
    @Test
    void servesTheWholeFileWhenAVPlayerAsksForItInOneRange() throws Exception {
        mvc.perform(get("/api/v1/media/{id}/content", id).header(HttpHeaders.RANGE, "bytes=0-1"))
                .andExpect(status().isPartialContent())
                .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, 2));

        mvc.perform(get("/api/v1/media/{id}/content", id).header(HttpHeaders.RANGE, "bytes=0-9999"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 0-9999/10000"))
                .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, 10_000))
                .andExpect(content().bytes(bytes));
    }

    @Test
    void servesTheWholeRemainderOfAnOpenEndedRangeFromTheStart() throws Exception {
        mvc.perform(get("/api/v1/media/{id}/content", id).header(HttpHeaders.RANGE, "bytes=0-"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 0-9999/10000"))
                .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, 10_000))
                .andExpect(content().bytes(bytes));
    }

    @Test
    void servesTheWholeRemainderOfAnOpenEndedRangeFromAnOffset() throws Exception {
        mvc.perform(get("/api/v1/media/{id}/content", id).header(HttpHeaders.RANGE, "bytes=100-"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 100-9999/10000"))
                .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, 9_900))
                .andExpect(content().bytes(Arrays.copyOfRange(bytes, 100, 10_000)));
    }

    @Test
    void servesARangeTakenFromTheMiddleOfTheFile() throws Exception {
        byte[] body = mvc.perform(get("/api/v1/media/{id}/content", id).header(HttpHeaders.RANGE, "bytes=4000-4999"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 4000-4999/10000"))
                .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, 1_000))
                .andReturn().getResponse().getContentAsByteArray();

        assertEquals(1_000, body.length);
        assertEquals(bytes[4000], body[0], "the slice must start at the requested offset");
        assertEquals(bytes[4999], body[999], "the slice must end at the requested offset");
    }

    @Test
    void clampsALastBytePositionBeyondTheEndOfTheFile() throws Exception {
        mvc.perform(get("/api/v1/media/{id}/content", id).header(HttpHeaders.RANGE, "bytes=9990-20000"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 9990-9999/10000"))
                .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, 10))
                .andExpect(content().bytes(Arrays.copyOfRange(bytes, 9_990, 10_000)));
    }

    @Test
    void servesASuffixRangeAsTheLastBytesOfTheFile() throws Exception {
        mvc.perform(get("/api/v1/media/{id}/content", id).header(HttpHeaders.RANGE, "bytes=-10"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 9990-9999/10000"))
                .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, 10))
                .andExpect(content().bytes(Arrays.copyOfRange(bytes, 9_990, 10_000)));
    }

    @Test
    void rejectsARangeThatStartsExactlyAtTheEndOfTheFile() throws Exception {
        mvc.perform(get("/api/v1/media/{id}/content", id).header(HttpHeaders.RANGE, "bytes=10000-"))
                .andExpect(status().isRequestedRangeNotSatisfiable())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes */10000"))
                .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"));
    }

    @Test
    void rejectsARangeThatStartsBeyondTheEndOfTheFile() throws Exception {
        mvc.perform(get("/api/v1/media/{id}/content", id).header(HttpHeaders.RANGE, "bytes=999999999-"))
                .andExpect(status().isRequestedRangeNotSatisfiable())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes */" + bytes.length))
                .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"));
    }

    @Test
    void redirectsToThePresignedObjectStoreUrlWithoutABody() throws Exception {
        when(service.presignedRead(eq(KEY), any(), eq("video/mp4")))
                .thenReturn(Optional.of(URI.create("https://bucket.r2.example/clip.mp4?X-Amz-Signature=redacted")));

        mvc.perform(get("/api/v1/media/{id}/content", id).header(HttpHeaders.RANGE, "bytes=0-1"))
                .andExpect(status().isFound())
                .andExpect(header().string(HttpHeaders.LOCATION,
                        "https://bucket.r2.example/clip.mp4?X-Amz-Signature=redacted"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=540, private"))
                .andExpect(content().string(""));

        // The redirect must replace the stream, not sit beside it.
        verify(service, never()).openForDelivery(anyString(), anyString());
    }

    @Test
    void keepsStreamingWhenRedirectsAreDisabledEvenIfTheStoreCouldSign() throws Exception {
        when(service.presignedRead(anyString(), any(), anyString()))
                .thenReturn(Optional.of(URI.create("https://bucket.r2.example/clip.mp4?X-Amz-Signature=redacted")));

        build(false).perform(get("/api/v1/media/{id}/content", id).header(HttpHeaders.RANGE, "bytes=0-1"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 0-1/" + bytes.length));
    }

    @Test
    void refusesProtectedContentWithoutASignatureBeforeConsideringARedirect() {
        UUID documentId = UUID.randomUUID();
        when(service.metadata(documentId)).thenReturn(asset(documentId, MediaType.DOCUMENT));
        when(service.presignedRead(anyString(), any(), anyString()))
                .thenReturn(Optional.of(URI.create("https://bucket.r2.example/secret.pdf?X-Amz-Signature=redacted")));

        assertThrows(Exception.class,
                () -> mvc.perform(get("/api/v1/media/{id}/content", documentId)));

        // Neither the location nor a presigned URL may be resolved for an
        // unsigned request: the refusal has to happen first.
        verify(service, never()).presignedRead(anyString(), any(), anyString());
        verify(service, never()).contentLocation(eq(documentId), anyBoolean());
        verifyNoInteractions(signedUrlService);
    }

    @Test
    void rejectsAMalformedRangeHeader() throws Exception {
        mvc.perform(get("/api/v1/media/{id}/content", id).header(HttpHeaders.RANGE, "bytes=not-a-range"))
                .andExpect(status().isRequestedRangeNotSatisfiable())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes */" + bytes.length));
    }

    @Test
    void fallsBackToAFullStreamWhenTheStoreOffersNeitherRangeNorRedirect() throws Exception {
        when(service.seekable(KEY)).thenReturn(Optional.empty());
        when(service.openForDelivery(KEY, "video/mp4")).thenReturn(
                new com.yeyamo_mobile.api.media_service.application.port.ObjectStoragePort.StoredObject(
                        new java.io.ByteArrayInputStream(bytes), bytes.length, "video/mp4"));

        mvc.perform(get("/api/v1/media/{id}/content", id).header(HttpHeaders.RANGE, "bytes=0-1"))
                .andExpect(status().isOk())
                .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, bytes.length))
                .andExpect(content().bytes(bytes));
    }

    private MediaAsset asset(UUID assetId, MediaType type) {
        MediaAsset media = new MediaAsset();
        media.setId(assetId);
        media.setOwnerId("owner-1");
        media.setStatus(MediaStatus.READY);
        media.setType(type);
        media.setContentType(type == MediaType.VIDEO ? "video/mp4" : "application/pdf");
        media.setConsentStatus(ConsentStatus.NOT_REQUIRED);
        return media;
    }
}
