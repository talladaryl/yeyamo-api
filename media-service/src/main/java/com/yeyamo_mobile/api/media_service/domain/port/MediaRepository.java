package com.yeyamo_mobile.api.media_service.domain.port;
import java.util.*;import com.yeyamo_mobile.api.media_service.domain.model.MediaAsset;
import com.yeyamo_mobile.api.media_service.domain.model.MediaType;
public interface MediaRepository{MediaAsset save(MediaAsset media);Optional<MediaAsset> findById(UUID id);boolean existsByChecksumAndOwnerId(String checksum,String ownerId);
 /** Media of one type whose thumbnail generation failed, oldest first, capped at {@code limit}. */
 List<MediaAsset> findWithFailedThumbnail(MediaType type,int limit);
 /** C3 M2.5. Les medias restes en PENDING : leur tache differee n'a jamais abouti. */
 List<MediaAsset> findWithPendingThumbnail(MediaType type,int limit);
 /**
  * The live media of this owner carrying this checksum, if any.
  *
  * <p>Soft-deleted media are excluded, matching the partial unique index
  * {@code uk_media_owner_checksum_active ... WHERE status <> 'DELETED'}: a
  * deleted media neither blocks a new upload nor may be handed back.</p>
  */
 Optional<MediaAsset> findActiveByChecksumAndOwnerId(String checksum,String ownerId);
}
