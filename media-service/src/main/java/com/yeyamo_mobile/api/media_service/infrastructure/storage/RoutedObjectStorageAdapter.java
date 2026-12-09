package com.yeyamo_mobile.api.media_service.infrastructure.storage;

import java.io.InputStream;
import java.util.Optional;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import com.yeyamo_mobile.api.media_service.application.port.ObjectStoragePort;

/** Stores all new objects in R2 while retaining read/delete compatibility for legacy local keys. */
@Component
@Primary
@ConditionalOnProperty(prefix = "r2", name = "enabled", havingValue = "true", matchIfMissing = true)
public class RoutedObjectStorageAdapter implements ObjectStoragePort {
 private static final String R2_PREFIX="r2/";
 private final R2StorageAdapter r2; private final Optional<LocalObjectStorageAdapter> local;
 public RoutedObjectStorageAdapter(R2StorageAdapter r2,Optional<LocalObjectStorageAdapter> local){this.r2=r2;this.local=local;}
 public String store(String key,InputStream content,long length,String contentType){return R2_PREFIX+r2.store(key,content,length,contentType);}
 public StoredObject open(String key){return key.startsWith(R2_PREFIX)?r2.open(key.substring(R2_PREFIX.length())):legacyLocal().open(key);}
 public void delete(String key){if(key==null)return;if(key.startsWith(R2_PREFIX))r2.delete(key.substring(R2_PREFIX.length()));else legacyLocal().delete(key);}

 /**
  * Rewrites at the stored key, stripping the {@code r2/} marker this adapter
  * added in {@link #store}. Without that, a repair would create
  * {@code r2/r2/...} instead of replacing the object.
  */
 @Override
 public void overwrite(String storedKey,InputStream content,long length,String contentType){
  if(storedKey==null||storedKey.isBlank())
   throw new com.yeyamo_mobile.api.media_service.application.MediaException("INVALID_STORAGE_KEY","Media storage key is required");
  if(storedKey.startsWith(R2_PREFIX))r2.store(storedKey.substring(R2_PREFIX.length()),content,length,contentType);
  else legacyLocal().store(storedKey,content,length,contentType);
 }

 /** Routed like {@link #open(String)}, so presence is asked of the store that actually holds the key. */
 @Override
 public boolean exists(String key){
  if(key==null||key.isBlank())return false;
  if(key.startsWith(R2_PREFIX))return r2.exists(key.substring(R2_PREFIX.length()));
  // A legacy local key with local storage switched off is unreachable, which is
  // indistinguishable from absent for the caller — and must not raise here.
  return local.map(adapter->adapter.exists(key)).orElse(false);
 }

 /** Only legacy local keys can be seeked; an R2 object is served by redirect instead. */
 @Override
 public java.util.Optional<org.springframework.core.io.Resource> seekableResource(String key){
  if(key==null||key.startsWith(R2_PREFIX))return java.util.Optional.empty();
  return legacyLocal().seekableResource(key);
 }

 /**
  * C4 T1. Une cle R2 est toujours servable ; une cle locale heritee ne l'est que
  * si l'adaptateur local est present.
  *
  * <p>En production {@code MEDIA_STORAGE_LOCAL_ENABLED=false}, donc aucune cle
  * locale n'est servable -- et c'est ce que l'appelant doit pouvoir savoir AVANT
  * de tenter la lecture, pour repondre « pas prete » au lieu de « requete
  * invalide ».</p>
  */
 @Override
 public boolean canServe(String key){
  if(key==null||key.isBlank())return false;
  return key.startsWith(R2_PREFIX)||local.isPresent();
 }

 /**
  * C4 T1. `r2/`, mais seulement quand le stockage local est absent.
  *
  * <p>Avec un adaptateur local present, une cle sans prefixe reste servable, et
  * il n'y a donc rien a rattraper.</p>
  */
 @Override
 public java.util.Optional<String> servableKeyPrefix(){
  return local.isPresent()?java.util.Optional.empty():java.util.Optional.of(R2_PREFIX);
 }

 /** Seule une cle R2 a une adresse publique ; un fichier local est servi par ce service. */
 @Override
 public java.util.Optional<java.net.URI> publicReadUrl(String key){
  if(key==null||!key.startsWith(R2_PREFIX))return java.util.Optional.empty();
  return r2.publicReadUrl(key.substring(R2_PREFIX.length()));
 }

 /** Only R2 keys can be presigned; a legacy local file is served by range instead. */
 @Override
 public java.util.Optional<java.net.URI> presignedReadUrl(String key,java.time.Duration ttl,String contentType){
  if(key==null||!key.startsWith(R2_PREFIX))return java.util.Optional.empty();
  return r2.presignedReadUrl(key.substring(R2_PREFIX.length()),ttl,contentType);
 }
 private LocalObjectStorageAdapter legacyLocal(){return local.orElseThrow(()->new com.yeyamo_mobile.api.media_service.application.MediaException("LEGACY_LOCAL_STORAGE_UNAVAILABLE","Legacy local media storage is disabled"));}
}
