package com.yeyamo_mobile.api.media_service.domain.port;
import java.util.*;import com.yeyamo_mobile.api.media_service.domain.model.MediaAsset;
import com.yeyamo_mobile.api.media_service.domain.model.MediaType;
public interface MediaRepository{MediaAsset save(MediaAsset media);Optional<MediaAsset> findById(UUID id);boolean existsByChecksumAndOwnerId(String checksum,String ownerId);
 /** Media of one type whose thumbnail generation failed, oldest first, capped at {@code limit}. */
 List<MediaAsset> findWithFailedThumbnail(MediaType type,int limit);
}
