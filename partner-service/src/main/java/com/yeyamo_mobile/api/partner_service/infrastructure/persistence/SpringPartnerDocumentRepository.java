package com.yeyamo_mobile.api.partner_service.infrastructure.persistence;
import java.util.List;import java.util.UUID;import org.springframework.data.jpa.repository.JpaRepository;
public interface SpringPartnerDocumentRepository extends JpaRepository<PartnerDocumentEntity,UUID>{List<PartnerDocumentEntity>findByPartnerIdOrderByUploadedAtDesc(UUID id);java.util.Optional<PartnerDocumentEntity>findByIdAndPartnerId(UUID id,UUID partnerId);

    /**
     * Les pieces d'identite effacables : decision prise il y a plus de 90 jours,
     * fichier encore present (F6.2).
     *
     * <p>La jointure sur {@code partners} porte la DECISION : seuls un dossier
     * APPROUVE ou REFUSE comptent, et c'est {@code status_changed_at} qui date la
     * decision. Un dossier encore en examen n'est jamais touche -- effacer la
     * piece avant la decision rendrait le dossier inexaminable.</p>
     *
     * <p>Triee par date de depot : le balayage traite les plus anciennes d'abord,
     * donc l'ordre est stable d'un passage a l'autre.</p>
     */
    @org.springframework.data.jpa.repository.Query(value = """
            SELECT d.* FROM partner_documents d
            JOIN partners p ON p.id = d.partner_id
            WHERE d.document_type = 'OWNER_IDENTITY'
              AND d.purged_at IS NULL
              AND p.status IN ('APPROVED', 'REJECTED')
              AND p.status_changed_at IS NOT NULL
              AND p.status_changed_at <= :deadline
            ORDER BY d.uploaded_at
            LIMIT :batch
            """, nativeQuery = true)
    List<PartnerDocumentEntity> findIdentityDocumentsToPurge(
            @org.springframework.data.repository.query.Param("deadline") java.time.Instant deadline,
            @org.springframework.data.repository.query.Param("batch") int batch);

    /**
     * La REVENDICATION d'une piece, sure a plusieurs instances (F6.2).
     *
     * <p>Deux instances balaient en meme temps : sans revendication, les deux
     * effaceraient le meme fichier et la seconde journaliserait une erreur pour
     * un fichier deja parti. La mise a jour conditionnelle
     * ({@code purged_at IS NULL}) est atomique : une seule instance en recoit
     * {@code 1}, et c'est elle qui efface. La base est l'arbitre, sans table de
     * verrou ni coordination.</p>
     *
     * <p>Le temoin remplace la cle de stockage, qui est NOT NULL UNIQUE : il
     * n'est resolvable par aucun stockage, et il garde la ligne unique.</p>
     */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query(value = """
            UPDATE partner_documents
            SET purged_at = :now, storage_key = CONCAT('purged:', id)
            WHERE id = :id AND purged_at IS NULL
            """, nativeQuery = true)
    int claimForPurge(@org.springframework.data.repository.query.Param("id") UUID id,
            @org.springframework.data.repository.query.Param("now") java.time.Instant now);

    /**
     * Rend la piece a un prochain passage quand l'effacement a echoue (F6.2).
     *
     * <p>Sans cela, une panne du stockage laisserait la ligne marquee effacee
     * alors que le fichier existe toujours : le pire des deux mondes, une
     * promesse de suppression non tenue et plus personne pour la reprendre.</p>
     */
    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query(value = """
            UPDATE partner_documents
            SET purged_at = NULL, storage_key = :storageKey
            WHERE id = :id
            """, nativeQuery = true)
    int releaseClaim(@org.springframework.data.repository.query.Param("id") UUID id,
            @org.springframework.data.repository.query.Param("storageKey") String storageKey);
}
