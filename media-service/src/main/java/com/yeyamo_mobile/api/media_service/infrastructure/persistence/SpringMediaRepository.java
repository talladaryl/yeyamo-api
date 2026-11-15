package com.yeyamo_mobile.api.media_service.infrastructure.persistence;
import java.util.*;import org.springframework.data.domain.Pageable;import org.springframework.data.jpa.repository.JpaRepository;
import com.yeyamo_mobile.api.media_service.domain.model.MediaStatus;
import com.yeyamo_mobile.api.media_service.domain.model.MediaType;
import com.yeyamo_mobile.api.media_service.domain.model.ThumbnailStatus;
public interface SpringMediaRepository extends JpaRepository<MediaEntity,UUID>{boolean existsByChecksumAndOwnerId(String checksum,String ownerId);
 List<MediaEntity> findByTypeAndThumbnailStatusAndStatusOrderByCreatedAtAsc(MediaType type,ThumbnailStatus thumbnailStatus,MediaStatus status,Pageable pageable);
 Optional<MediaEntity> findFirstByChecksumAndOwnerIdAndStatusNotOrderByCreatedAtAsc(String checksum,String ownerId,MediaStatus excludedStatus);
}
