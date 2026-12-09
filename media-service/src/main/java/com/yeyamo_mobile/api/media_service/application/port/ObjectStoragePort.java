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
  * Adresse publique STABLE d'un objet, sans signature ni expiration (C3 M3.1).
  *
  * <p>Un objet du seau public n'a pas besoin d'etre signe : il est lisible par
  * son adresse. Signer quand meme a un cout reel -- l'adresse signee expire au
  * bout de {@code media.delivery.presigned-ttl}, et un lecteur video qui rejoue
  * la sienne apres l'expiration recoit un refus de R2. C'est le « HTTP 401:
  * Unauthorized » sur {@code /api/v1/media/{id}/content} que Daryl a mesure,
  * suivi d'un ecran noir : l'erreur ne venait pas de YeYamo mais de R2.</p>
  *
  * <p>Vide quand le magasin ne publie rien (disque local), quand l'objet est
  * dans le seau prive, ou quand {@code R2_PUBLIC_BASE_URL} n'est pas renseignee.
  * L'appelant retombe alors sur l'adresse signee, comme avant.</p>
  */
 default Optional<URI> publicReadUrl(String key){return Optional.empty();}

 /**
  * Ce magasin peut-il servir cette cle, sans aller le demander (C4 T1) ?
  *
  * <p>Repond sur la seule FORME de la cle, donc sans aucun appel reseau. Sert a
  * distinguer « la miniature n'est pas prete » de « le magasin est en panne » :
  * une cle heritee du stockage local, alors que le stockage local est desactive,
  * ne sera jamais lisible -- c'est un 404, pas un 400 ni un 503.</p>
  *
  * <p>Vrai par defaut : un magasin a un seul dos-arriere sert tout ce qu'il
  * stocke.</p>
  */
 default boolean canServe(String key){return key!=null&&!key.isBlank();}

 /**
  * Le prefixe que porte toute cle que ce magasin peut servir, s'il en impose un
  * (C4 T1).
  *
  * <p>Existe pour que le RATTRAPAGE puisse poser la question en SQL plutot que
  * de lire toutes les lignes pour les filtrer en memoire. Vide quand le magasin
  * n'impose aucun prefixe, et l'appelant renonce alors a ce tri.</p>
  */
 default Optional<String> servableKeyPrefix(){return Optional.empty();}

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
