package com.yeyamo_mobile.api.media_service.infrastructure.persistence;
import java.util.*;import org.springframework.stereotype.Component;import com.yeyamo_mobile.api.media_service.domain.model.MediaAsset;import com.yeyamo_mobile.api.media_service.domain.port.MediaRepository;
@Component
public class JpaMediaRepositoryAdapter implements MediaRepository{
 private final SpringMediaRepository repo;public JpaMediaRepositoryAdapter(SpringMediaRepository r){repo=r;}
 public MediaAsset save(MediaAsset m){return domain(repo.save(entity(m)));}
 public Optional<MediaAsset> findById(UUID id){return repo.findById(id).map(this::domain);}
 public boolean existsByChecksumAndOwnerId(String c,String o){return repo.existsByChecksumAndOwnerId(c,o);}
 public Optional<MediaAsset> findActiveByChecksumAndOwnerId(String checksum,String ownerId){
  if(checksum==null||ownerId==null)return Optional.empty();
  // "Oldest first" makes the choice deterministic. The partial unique index
  // allows at most one live row per (owner, checksum), so the ordering only
  // matters if that index is ever dropped.
  return repo.findFirstByChecksumAndOwnerIdAndStatusNotOrderByCreatedAtAsc(checksum,ownerId,
    com.yeyamo_mobile.api.media_service.domain.model.MediaStatus.DELETED).map(this::domain);
 }
 public List<MediaAsset> findWithFailedThumbnail(com.yeyamo_mobile.api.media_service.domain.model.MediaType type,int limit){
  // Restricted to READY media: a FAILED upload has no usable original to
  // re-read, so it would only ever be skipped.
  return repo.findByTypeAndThumbnailStatusAndStatusOrderByCreatedAtAsc(type,
    com.yeyamo_mobile.api.media_service.domain.model.ThumbnailStatus.FAILED,
    com.yeyamo_mobile.api.media_service.domain.model.MediaStatus.READY,
    org.springframework.data.domain.PageRequest.of(0,Math.max(1,limit)))
   .stream().map(this::domain).toList();
 }
 public List<MediaAsset> findWithPendingThumbnail(com.yeyamo_mobile.api.media_service.domain.model.MediaType type,int limit){
  // Meme restriction que pour FAILED : seuls les medias READY ont un original
  // relisible. Une video laissee en PENDING l'est precisement parce que sa tache
  // differee n'est jamais allee au bout, alors que la ligne, elle, est bien READY.
  return repo.findByTypeAndThumbnailStatusAndStatusOrderByCreatedAtAsc(type,
    com.yeyamo_mobile.api.media_service.domain.model.ThumbnailStatus.PENDING,
    com.yeyamo_mobile.api.media_service.domain.model.MediaStatus.READY,
    org.springframework.data.domain.PageRequest.of(0,Math.max(1,limit)))
   .stream().map(this::domain).toList();
 }
 public List<MediaAsset> findMissingDimensions(com.yeyamo_mobile.api.media_service.domain.model.MediaType type,int limit){
  return repo.findMissingDimensions(type,
    com.yeyamo_mobile.api.media_service.domain.model.MediaStatus.READY,
    org.springframework.data.domain.PageRequest.of(0,Math.max(1,limit)))
   .stream().map(this::domain).toList();
 }
 public List<MediaAsset> findWithUnservableThumbnail(com.yeyamo_mobile.api.media_service.domain.model.MediaType type,String servablePrefix,int limit){
  if(servablePrefix==null||servablePrefix.isBlank())return List.of();
  return repo.findUnservableThumbnails(type,
    com.yeyamo_mobile.api.media_service.domain.model.MediaStatus.READY,servablePrefix,
    org.springframework.data.domain.PageRequest.of(0,Math.max(1,limit)))
   .stream().map(this::domain).toList();
 }
 private MediaEntity entity(MediaAsset m){
  MediaEntity e=new MediaEntity();
  e.setId(m.getId());e.setOwnerId(m.getOwnerId());e.setType(m.getType());e.setStatus(m.getStatus());e.setThumbnailStatus(m.getThumbnailStatus());
  e.setOriginalFilename(m.getOriginalFilename());e.setContentType(m.getContentType());e.setSizeBytes(m.getSizeBytes());e.setChecksum(m.getChecksum());e.setStorageKey(m.getStorageKey());e.setThumbnailKey(m.getThumbnailKey());
  e.setWidth(m.getWidth());e.setHeight(m.getHeight());e.setDurationMs(m.getDurationMs());e.setAltText(m.getAltText());e.setAggregateType(m.getAggregateType());e.setAggregateId(m.getAggregateId());e.setFailureReason(m.getFailureReason());
  e.setCreatedAt(m.getCreatedAt());e.setUpdatedAt(m.getUpdatedAt());e.setDeletedAt(m.getDeletedAt());e.setVersion(m.getVersion());
  // Culture & Artisan
  e.setUsageType(m.getUsageType());e.setDurationSeconds(m.getDurationSeconds());e.setWaveformJson(m.getWaveformJson());
  e.setCopyrightOwner(m.getCopyrightOwner());e.setLicenseType(m.getLicenseType());e.setUsagePermission(m.getUsagePermission());
  e.setAttributionRequired(m.getAttributionRequired());e.setConsentStatus(m.getConsentStatus());e.setConsentRecordId(m.getConsentRecordId());
  e.setSignedUrlExpiresAt(m.getSignedUrlExpiresAt());e.setQuotaBucketKey(m.getQuotaBucketKey());
  return e;}
 private MediaAsset domain(MediaEntity e){
  MediaAsset m=new MediaAsset();
  m.setId(e.getId());m.setOwnerId(e.getOwnerId());m.setType(e.getType());m.setStatus(e.getStatus());m.setThumbnailStatus(e.getThumbnailStatus());
  m.setOriginalFilename(e.getOriginalFilename());m.setContentType(e.getContentType());m.setSizeBytes(e.getSizeBytes());m.setChecksum(e.getChecksum());m.setStorageKey(e.getStorageKey());m.setThumbnailKey(e.getThumbnailKey());
  m.setWidth(e.getWidth());m.setHeight(e.getHeight());m.setDurationMs(e.getDurationMs());m.setAltText(e.getAltText());m.setAggregateType(e.getAggregateType());m.setAggregateId(e.getAggregateId());m.setFailureReason(e.getFailureReason());
  m.setCreatedAt(e.getCreatedAt());m.setUpdatedAt(e.getUpdatedAt());m.setDeletedAt(e.getDeletedAt());m.setVersion(e.getVersion());
  // Culture & Artisan
  m.setUsageType(e.getUsageType());m.setDurationSeconds(e.getDurationSeconds());m.setWaveformJson(e.getWaveformJson());
  m.setCopyrightOwner(e.getCopyrightOwner());m.setLicenseType(e.getLicenseType());m.setUsagePermission(e.getUsagePermission());
  m.setAttributionRequired(e.getAttributionRequired());m.setConsentStatus(e.getConsentStatus());m.setConsentRecordId(e.getConsentRecordId());
  m.setSignedUrlExpiresAt(e.getSignedUrlExpiresAt());m.setQuotaBucketKey(e.getQuotaBucketKey());
  return m;}
}
