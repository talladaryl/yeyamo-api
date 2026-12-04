package com.yeyamo_mobile.api.media_service.infrastructure.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import java.util.Optional;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * C3 M3.1 : l'adresse publique et stable d'un objet du seau public.
 *
 * <p>Pourquoi elle existe : {@code r2.public-base-url} était déclarée et lue par
 * personne, donc chaque lecture passait par une adresse <strong>signée</strong>
 * qui expire au bout de dix minutes. Un lecteur vidéo qui rejoue la sienne après
 * l'expiration reçoit un refus de R2 — le « HTTP 401: Unauthorized » suivi d'un
 * écran noir mesuré par Daryl.</p>
 *
 * <p>Ce que ces tests garantissent surtout : le seau <strong>privé</strong> n'a
 * jamais d'adresse stable. Une pièce d'identité ne doit pas être lisible par une
 * adresse devinable et sans expiration.</p>
 */
class R2PublicReadUrlTests {

    private R2StorageAdapter adapter(String publicBaseUrl) {
        R2StorageProperties properties = new R2StorageProperties();
        properties.setPublicBucketName("public-bucket");
        properties.setPrivateBucketName("private-bucket");
        properties.setPublicBaseUrl(publicBaseUrl);
        return new R2StorageAdapter(mock(S3Client.class), properties, mock(S3Presigner.class));
    }

    @Test
    @DisplayName("Une clé publique donne une adresse stable, sans signature")
    void aPublicKeyResolvesToAStableAddress() {
        Optional<java.net.URI> url = adapter("https://media.yeyamo.com")
                .publicReadUrl("public/originals/2026/12/abc-clip.mp4");

        assertTrue(url.isPresent());
        assertEquals("https://media.yeyamo.com/originals/2026/12/abc-clip.mp4", url.get().toString());
        assertEquals(null, url.get().getQuery(), "Aucune signature, donc aucune requête dans l'adresse");
    }

    @Test
    @DisplayName("Une barre oblique finale dans la base ne produit pas de double barre")
    void aTrailingSlashIsNotDoubled() {
        assertEquals("https://media.yeyamo.com/originals/x.mp4",
                adapter("https://media.yeyamo.com/").publicReadUrl("public/originals/x.mp4").orElseThrow().toString());
    }

    @Test
    @DisplayName("Le seau PRIVÉ n'a jamais d'adresse publique")
    void aPrivateKeyNeverResolves() {
        assertTrue(adapter("https://media.yeyamo.com")
                .publicReadUrl("private/originals/2026/12/identity.jpg").isEmpty(),
                "Une pièce d'identité ne doit pas avoir d'adresse stable et sans expiration");
    }

    @Test
    @DisplayName("Sans R2_PUBLIC_BASE_URL, rien ne change : l'adresse signée reste le chemin")
    void anUnconfiguredBaseUrlResolvesToNothing() {
        assertTrue(adapter(null).publicReadUrl("public/originals/x.mp4").isEmpty());
        assertTrue(adapter("").publicReadUrl("public/originals/x.mp4").isEmpty());
        assertTrue(adapter("   ").publicReadUrl("public/originals/x.mp4").isEmpty());
    }

    @Test
    @DisplayName("Une clé absente, vide ou sans préfixe ne résout rien")
    void anUnusableKeyResolvesToNothing() {
        R2StorageAdapter adapter = adapter("https://media.yeyamo.com");
        assertTrue(adapter.publicReadUrl(null).isEmpty());
        assertTrue(adapter.publicReadUrl("public/").isEmpty());
        assertTrue(adapter.publicReadUrl("originals/x.mp4").isEmpty(),
                "Une clé sans préfixe de visibilité n'appartient à aucun seau");
    }

    @Test
    @DisplayName("Le routeur ne demande l'adresse publique que pour une clé R2")
    void theRouterOnlyAsksR2() {
        R2StorageAdapter r2 = adapter("https://media.yeyamo.com");
        RoutedObjectStorageAdapter routed = new RoutedObjectStorageAdapter(r2, Optional.empty());

        assertTrue(routed.publicReadUrl("r2/public/originals/x.mp4").isPresent());
        assertTrue(routed.publicReadUrl("public/originals/x.mp4").isEmpty(),
                "Une clé locale héritée n'est pas dans R2 : elle est servie par ce service");
        assertTrue(routed.publicReadUrl(null).isEmpty());
    }
}
