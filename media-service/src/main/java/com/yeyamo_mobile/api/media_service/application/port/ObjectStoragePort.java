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

 /**
  * Whether an object is actually present under {@code key}, without reading its
  * content.
  *
  * <p>Needed because a row can say {@code READY} while the file behind it is
  * gone — which is exactly what happened locally when media were written under
  * an ephemeral path instead of the mounted volume. Re-uploading the same bytes
  * must then repair the object rather than hand back a broken media.</p>
  *
  * <p>This default opens the object and closes it immediately, which is correct
  * but costs a request that may start a transfer. Every adapter overrides it
  * with a cheaper check: a stat on local disk, a {@code HEAD} on R2.</p>
  */
 /**
  * Rewrites the bytes of an object under a key this port has already returned
  * from {@link #store}, repairing a media whose file disappeared.
  *
  * <p>Distinct from {@code store} because a stored key is not always the key
  * {@code store} accepts: the routed adapter prefixes R2 keys with {@code r2/}
  * on the way out, so feeding a stored key back into {@code store} would
  * prefix it twice. Implementations that do not rewrite keys can keep this
  * default.</p>
  */
 default void overwrite(String storedKey,InputStream content,long length,String contentType){
  store(storedKey,content,length,contentType);
 }

 default boolean exists(String key){
  if(key==null||key.isBlank())return false;
  try(InputStream content=open(key).content()){
   return content!=null;
  }catch(RuntimeException|java.io.IOException absent){
   return false;
  }
 }
}
