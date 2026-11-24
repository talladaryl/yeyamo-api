package com.yeyamo_mobile.api.media_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.media_service.application.port.ObjectStoragePort;
import com.yeyamo_mobile.api.media_service.domain.model.MediaStatus;
import com.yeyamo_mobile.api.media_service.domain.model.MediaType;
import com.yeyamo_mobile.api.media_service.infrastructure.persistence.MediaEntity;
import com.yeyamo_mobile.api.media_service.infrastructure.persistence.SpringMediaRepository;

/**
 * L'effacement des médias d'un compte supprimé.
 *
 * <p>Deux points tenus ici : l'objet du stockage part en plus de la ligne — une
 * suppression douce seule laisserait les octets sur le disque ou dans R2 — et
 * l'échec d'un retrait d'objet n'arrête pas le lot.</p>
 */
class AccountLifecycleServiceTest {

    private static final String OWNER = "owner-42";

    private SpringMediaRepository media;
    private ObjectStoragePort storage;
    private AccountLifecycleService service;

    @BeforeEach
    void setup() {
        media = mock(SpringMediaRepository.class);
        storage = mock(ObjectStoragePort.class);
        when(media.findErasableByOwner(anyString())).thenReturn(List.of());
        when(media.countLegalDocumentsOf(anyString())).thenReturn(0L);
        when(media.save(any(MediaEntity.class))).thenAnswer(call -> call.getArgument(0));
        service = new AccountLifecycleService(media, storage);
    }

    @Test
    void everyMediaIsSoftDeletedAndItsObjectRemoved() {
        MediaEntity image = entity("media/one.jpg", "media/one-thumb.jpg");
        when(media.findErasableByOwner(OWNER)).thenReturn(List.of(image));

        assertEquals(1, service.erase(OWNER));

        assertEquals(MediaStatus.DELETED, image.getStatus());
        // La ligne seule ne suffit pas : les octets doivent partir du stockage.
        verify(storage).delete("media/one.jpg");
        // La vignette est un objet distinct, avec sa propre clé.
        verify(storage).delete("media/one-thumb.jpg");
    }

    @Test
    void aMediaWithoutAThumbnailIsHandled() {
        MediaEntity audio = entity("media/two.m4a", null);
        when(media.findErasableByOwner(OWNER)).thenReturn(List.of(audio));

        assertEquals(1, service.erase(OWNER));

        verify(storage).delete("media/two.m4a");
        verify(storage, never()).delete(null);
    }

    @Test
    void aFailingObjectRemovalDoesNotStopTheBatch() {
        MediaEntity first = entity("media/first.jpg", null);
        MediaEntity second = entity("media/second.jpg", null);
        when(media.findErasableByOwner(OWNER)).thenReturn(List.of(first, second));
        doThrow(new IllegalStateException("stockage indisponible")).when(storage).delete("media/first.jpg");

        assertEquals(2, service.erase(OWNER));

        // Le second média doit tout de même partir, et les deux lignes sont
        // marquées supprimées : l'objet orphelin est journalisé.
        verify(storage).delete("media/second.jpg");
        assertEquals(MediaStatus.DELETED, first.getStatus());
        assertEquals(MediaStatus.DELETED, second.getStatus());
    }

    @Test
    void replayingTheErasureRemovesNothingMore() {
        // Un média déjà DELETED n'est plus rendu par findErasableByOwner.
        when(media.findErasableByOwner(OWNER)).thenReturn(List.of(entity("media/one.jpg", null)), List.of());

        assertEquals(1, service.erase(OWNER));
        assertEquals(0, service.erase(OWNER));
    }

    @Test
    void aBlankOwnerTouchesNothing() {
        assertEquals(0, service.erase(null));
        assertEquals(0, service.erase("   "));

        verify(media, never()).findErasableByOwner(anyString());
        verify(storage, never()).delete(anyString());
    }

    @Test
    void legalDocumentsAreCountedSoTheExceptionIsVisible() {
        // CERTIFICATE_DOCUMENT est exclu de findErasableByOwner : ces preuves
        // d'authenticité servent à l'acheteur d'une œuvre, pas au vendeur. Le
        // compte est journalisé pour que l'exception soit traçable.
        when(media.countLegalDocumentsOf(OWNER)).thenReturn(3L);

        service.erase(OWNER);

        verify(media).countLegalDocumentsOf(OWNER);
    }

    private MediaEntity entity(String storageKey, String thumbnailKey) {
        MediaEntity entity = new MediaEntity();
        entity.setId(UUID.randomUUID());
        entity.setOwnerId(OWNER);
        entity.setType(MediaType.IMAGE);
        entity.setStatus(MediaStatus.READY);
        entity.setStorageKey(storageKey);
        entity.setThumbnailKey(thumbnailKey);
        entity.setCreatedAt(Instant.now());
        entity.setUpdatedAt(Instant.now());
        return entity;
    }
}
