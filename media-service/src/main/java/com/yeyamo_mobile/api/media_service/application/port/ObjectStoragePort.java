package com.yeyamo_mobile.api.media_service.application.port;
import java.io.InputStream;
import java.net.URI;
import java.time.Duration;
import java.util.Optional;
import org.springframework.core.io.Resource;
public interface ObjectStoragePort{
 String store(String key,InputStream content,long length,String contentType);
 StoredObject open(String key);void delete(String key);
 record StoredObject(InputStream content,long length,String contentType){}

 /**
  * Repositionable resource when the backing store can provide one (local disk).
  *
  * <p>Required to answer HTTP {@code Range} requests: a single-shot
  * {@link InputStream} cannot be seeked, so {@link #open(String)} can only ever
  * produce a full {@code 200}. Returns an empty optional when the store cannot
  * offer random access, in which case the caller falls back to streaming.</p>
  */
 default Optional<Resource> seekableResource(String key){return Optional.empty();}

 /**
  * Short-lived direct read URL when the backing store can sign one (R2/S3).
  *
  * <p>Lets the client fetch the bytes from the object store instead of routing
  * them through this service, which also delegates {@code Range} handling to a
  * store that already implements it. Returns an empty optional for stores
  * without presigning (local disk).</p>
  */
 default Optional<URI> presignedReadUrl(String key,Duration ttl,String contentType){return Optional.empty();}
}
