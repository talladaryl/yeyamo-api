package com.yeyamo_mobile.api.media_service.domain.port;
import java.util.*;import com.yeyamo_mobile.api.media_service.domain.model.MediaAsset;
import com.yeyamo_mobile.api.media_service.domain.model.MediaType;
public interface MediaRepository{MediaAsset save(MediaAsset media);Optional<MediaAsset> findById(UUID id);boolean existsByChecksumAndOwnerId(String checksum,String ownerId);
 /** Media of one type whose thumbnail generation failed, oldest first, capped at {@code limit}. */
 List<MediaAsset> findWithFailedThumbnail(MediaType type,int limit);
 /** C3 M2.5. Les medias restes en PENDING : leur tache differee n'a jamais abouti. */
 List<MediaAsset> findWithPendingThumbnail(MediaType type,int limit);
 /**
  * C4 T1. Les medias dont la miniature est enregistree sous une cle que le
  * magasin actif ne peut pas servir -- typiquement une cle sans le marqueur
  * `r2/`, relue comme un fichier local herite.
  *
  * <p>Ceux-la sont en {@code thumbnailStatus=READY} : ni
  * {@link #findWithFailedThumbnail} ni {@link #findWithPendingThumbnail} ne les
  * voient, et c'est pourquoi le rattrapage de C3 les laissait en place.</p>
  */
 List<MediaAsset> findWithUnservableThumbnail(MediaType type,String servablePrefix,int limit);
 /**
  * The live media of this owner carrying this checksum, if any.
  *
  * <p>Soft-deleted media are excluded, matching the partial unique index
  * {@code uk_media_owner_checksum_active ... WHERE status <> 'DELETED'}: a
  * deleted media neither blocks a new upload nor may be handed back.</p>
  */
 Optional<MediaAsset> findActiveByChecksumAndOwnerId(String checksum,String ownerId);
}
