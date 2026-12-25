package com.yeyamo_mobile.api.media_service.infrastructure.persistence;
import java.util.*;import org.springframework.data.domain.Pageable;import org.springframework.data.jpa.repository.JpaRepository;
import com.yeyamo_mobile.api.media_service.domain.model.MediaStatus;
import com.yeyamo_mobile.api.media_service.domain.model.MediaType;
import com.yeyamo_mobile.api.media_service.domain.model.ThumbnailStatus;
public interface SpringMediaRepository extends JpaRepository<MediaEntity,UUID>{boolean existsByChecksumAndOwnerId(String checksum,String ownerId);
 List<MediaEntity> findByTypeAndThumbnailStatusAndStatusOrderByCreatedAtAsc(MediaType type,ThumbnailStatus thumbnailStatus,MediaStatus status,Pageable pageable);
 Optional<MediaEntity> findFirstByChecksumAndOwnerIdAndStatusNotOrderByCreatedAtAsc(String checksum,String ownerId,MediaStatus excludedStatus);

 /**
  * C4 T1. Les miniatures enregistrees sous une cle que le magasin actif ne peut
  * pas servir : cle non nulle qui ne commence PAS par le prefixe donne.
  *
  * <p>Le tri se fait en SQL, et non en memoire : les miniatures justes sont la
  * grande majorite, et les lire toutes pour en ecarter la quasi-totalite
  * couterait une lecture complete de la table a chaque demarrage.</p>
  */
 @org.springframework.data.jpa.repository.Query("select m from MediaEntity m where m.type = :type and m.status = :status and m.thumbnailKey is not null and m.thumbnailKey not like concat(:prefix, '%') order by m.createdAt asc")
 List<MediaEntity> findUnservableThumbnails(
   @org.springframework.data.repository.query.Param("type")MediaType type,
   @org.springframework.data.repository.query.Param("status")MediaStatus status,
   @org.springframework.data.repository.query.Param("prefix")String prefix,
   Pageable pageable);

 /**
  * Les medias vivants de cette personne, hors documents a valeur legale.
  *
  * <p>CERTIFICATE_DOCUMENT est exclu : ce sont les preuves d'authenticite
  * d'une oeuvre, referencees par {@code authenticity_evidence} dans
  * moderation-trust-service. Les detruire effacerait la preuve pour
  * l'acheteur, pas seulement pour le vendeur.</p>
  */
 @org.springframework.data.jpa.repository.Query("select m from MediaEntity m where m.ownerId = :ownerId "
   +"and m.status <> com.yeyamo_mobile.api.media_service.domain.model.MediaStatus.DELETED "
   +"and (m.usageType is null or m.usageType <> com.yeyamo_mobile.api.media_service.domain.model.MediaUsageType.CERTIFICATE_DOCUMENT)")
 List<MediaEntity> findErasableByOwner(@org.springframework.data.repository.query.Param("ownerId")String ownerId);

 /**
  * T2-D 3.1. Les medias d'un type auxquels il manque une dimension ou la duree.
  *
  * <p>Les plus anciens d'abord : ce sont ceux qui ont ete televerses avant que
  * la chaine ne sache les mesurer.</p>
  */
 @org.springframework.data.jpa.repository.Query("select m from MediaEntity m where m.type = :type and m.status = :status "
   +"and (m.width is null or m.height is null or m.durationMs is null) order by m.createdAt asc")
 List<MediaEntity> findMissingDimensions(
   @org.springframework.data.repository.query.Param("type")MediaType type,
   @org.springframework.data.repository.query.Param("status")MediaStatus status,
   Pageable pageable);

 /** Les documents a valeur legale de cette personne : comptes, jamais effaces. */
 @org.springframework.data.jpa.repository.Query("select count(m) from MediaEntity m where m.ownerId = :ownerId "
   +"and m.usageType = com.yeyamo_mobile.api.media_service.domain.model.MediaUsageType.CERTIFICATE_DOCUMENT")
 long countLegalDocumentsOf(@org.springframework.data.repository.query.Param("ownerId")String ownerId);
}
