package com.yeyamo_mobile.api.partner_service.infrastructure.retention;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.partner_service.application.port.DocumentStoragePort;
import com.yeyamo_mobile.api.partner_service.infrastructure.persistence.PartnerDocumentEntity;
import com.yeyamo_mobile.api.partner_service.infrastructure.persistence.SpringPartnerDocumentRepository;

/**
 * F6.2 -- la piece d'identite s'efface 90 jours apres la decision.
 *
 * <p><strong>Ce que cela ferme.</strong> La carte nationale ou le passeport du
 * responsable restait sur le disque pour toujours, bien apres que le dossier ait
 * ete approuve ou refuse. C'est la donnee la plus sensible que ce service
 * detienne.</p>
 *
 * <p>Les quatre garanties eprouvees ici : le fichier part, la trace reste, deux
 * instances n'effacent pas deux fois, et un echec de stockage rend la piece a un
 * prochain passage au lieu de la marquer effacee a tort.</p>
 */
class IdentityDocumentPurgedAfterNinetyDaysTest {

    private final SpringPartnerDocumentRepository documents = mock(SpringPartnerDocumentRepository.class);
    private final DocumentStoragePort storage = mock(DocumentStoragePort.class);
    private final IdentityDocumentPurge purge = new IdentityDocumentPurge(documents, storage, true);

    private static final Instant NOW = Instant.parse("2027-06-01T12:00:00Z");

    private static PartnerDocumentEntity identity(String storageKey) {
        PartnerDocumentEntity document = new PartnerDocumentEntity();
        document.setId(UUID.randomUUID());
        document.setPartnerId(UUID.randomUUID());
        document.setStorageKey(storageKey);
        document.setOriginalFilename("piece.jpg");
        document.setContentType("image/jpeg");
        document.setSizeBytes(1024);
        document.setUploadedAt(NOW.minus(Duration.ofDays(200)));
        return document;
    }

    @Test
    @DisplayName("Le fichier est effacé, et la trace du dossier reste")
    void thefileGoesAndTheTraceStays() throws Exception {
        PartnerDocumentEntity document = identity("partner-1/abc.jpg");
        when(documents.findIdentityDocumentsToPurge(any(Instant.class), anyInt())).thenReturn(List.of(document));
        when(documents.claimForPurge(eq(document.getId()), any(Instant.class))).thenReturn(1);

        int purged = purge.purgeOnce(NOW);

        assertAll(
                () -> assertEquals(1, purged),
                () -> verify(storage).delete("partner-1/abc.jpg"),
                // Le TYPE, la FACE et la DATE ne sont jamais touches : c'est la
                // trace de l'examen, et elle doit survivre au fichier.
                () -> assertEquals("piece.jpg", document.getOriginalFilename()),
                () -> assertEquals(NOW.minus(Duration.ofDays(200)), document.getUploadedAt()),
                // Aucune ligne n'est supprimee : la purge efface un FICHIER.
                () -> verify(documents, never()).delete(any(PartnerDocumentEntity.class)));
    }

    /** Le délai est bien celui du cahier, et il se compte depuis la décision. */
    @Test
    @DisplayName("Le délai est de 90 jours, compté depuis la décision")
    void thedeadlineIsNinetyDaysBeforeNow() {
        when(documents.findIdentityDocumentsToPurge(any(Instant.class), anyInt())).thenReturn(List.of());

        purge.purgeOnce(NOW);

        verify(documents).findIdentityDocumentsToPurge(NOW.minus(Duration.ofDays(90)),
                IdentityDocumentPurge.BATCH);
        assertEquals(Duration.ofDays(90), IdentityDocumentPurge.RETENTION);
    }

    /**
     * Deux instances balaient en meme temps : une seule efface.
     *
     * <p>La revendication est une mise a jour conditionnelle. Celle qui perd
     * recoit {@code 0} et passe son chemin, sans toucher au stockage.</p>
     */
    @Test
    @DisplayName("Deux instances n'effacent pas le même fichier deux fois")
    void twoInstancesDoNotDeleteTwice() throws Exception {
        PartnerDocumentEntity document = identity("partner-1/abc.jpg");
        when(documents.findIdentityDocumentsToPurge(any(Instant.class), anyInt())).thenReturn(List.of(document));
        // L'autre instance a deja revendique : la mise a jour ne touche rien.
        when(documents.claimForPurge(eq(document.getId()), any(Instant.class))).thenReturn(0);

        int purged = purge.purgeOnce(NOW);

        assertAll(
                () -> assertEquals(0, purged),
                () -> verify(storage, never()).delete(anyString()));
    }

    /**
     * Un echec du stockage REND la piece.
     *
     * <p>Sans cela, la ligne resterait marquee effacee alors que le fichier
     * existe toujours : une promesse de suppression non tenue, et plus personne
     * pour la reprendre.</p>
     */
    @Test
    @DisplayName("Un échec de suppression rend la pièce à un prochain passage")
    void afailedDeletionReleasesTheClaim() throws Exception {
        PartnerDocumentEntity document = identity("partner-1/abc.jpg");
        when(documents.findIdentityDocumentsToPurge(any(Instant.class), anyInt())).thenReturn(List.of(document));
        when(documents.claimForPurge(eq(document.getId()), any(Instant.class))).thenReturn(1);
        doThrow(new IOException("disque indisponible")).when(storage).delete("partner-1/abc.jpg");

        int purged = purge.purgeOnce(NOW);

        assertAll(
                () -> assertEquals(0, purged),
                () -> verify(documents).releaseClaim(document.getId(), "partner-1/abc.jpg"));
    }

    /** Le balayage est bornné : jamais toute la table d'un coup. */
    @Test
    @DisplayName("Le balayage est borné par passage")
    void thesweepIsBounded() {
        assertTrue(IdentityDocumentPurge.BATCH > 0 && IdentityDocumentPurge.BATCH <= 1000,
                "borne deraisonnable : " + IdentityDocumentPurge.BATCH);
    }

    /** La requête ne prend QUE les dossiers décidés, et ne touche aucune autre pièce. */
    @Test
    @DisplayName("La requête ne vise que les pièces d'identité des dossiers décidés")
    void thequeryTargetsDecidedApplicationsOnly() throws IOException {
        Path source = Path.of("src", "main", "java", "com", "yeyamo_mobile", "api", "partner_service",
                "infrastructure", "persistence", "SpringPartnerDocumentRepository.java");
        String body = Files.readString(source, StandardCharsets.UTF_8);

        assertAll(
                () -> assertTrue(body.contains("d.document_type = 'OWNER_IDENTITY'"),
                        "seules les pieces d'identite"),
                () -> assertTrue(body.contains("p.status IN ('APPROVED', 'REJECTED')"),
                        "seuls les dossiers decides"),
                () -> assertTrue(body.contains("d.purged_at IS NULL"), "seulement ce qui existe encore"),
                // La revendication est CONDITIONNELLE : c'est ce qui la rend sure a
                // plusieurs instances.
                () -> assertTrue(body.contains("WHERE id = :id AND purged_at IS NULL"),
                        "la revendication doit etre conditionnelle"),
                // Aucun DELETE : la purge efface un fichier, pas une ligne.
                () -> assertFalse(body.toUpperCase().contains("DELETE FROM"),
                        "la purge ne supprime aucune ligne"));
    }
}
