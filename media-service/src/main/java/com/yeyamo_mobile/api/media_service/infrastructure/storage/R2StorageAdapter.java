package com.yeyamo_mobile.api.media_service.infrastructure.storage;

import java.io.InputStream;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import com.yeyamo_mobile.api.media_service.application.MediaException;
import com.yeyamo_mobile.api.media_service.application.port.ObjectStoragePort;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;

@Component
@ConditionalOnProperty(prefix = "r2", name = "enabled", havingValue = "true", matchIfMissing = true)
public class R2StorageAdapter {
 private static final Logger log=LoggerFactory.getLogger(R2StorageAdapter.class);
 private final S3Client client; private final R2StorageProperties properties; private final S3Presigner presigner;
 /** L'adresse publique retenue, deja normalisee et validee, ou {@code null}. */
 private final String publicBaseUrl;
 public R2StorageAdapter(S3Client client,R2StorageProperties properties,S3Presigner presigner){this.client=client;this.properties=properties;this.presigner=presigner;this.publicBaseUrl=acceptablePublicBaseUrl(properties.getPublicBaseUrl());}

 /** L'hote de l'API S3 privee de R2. Une adresse publique ne doit JAMAIS y pointer. */
 private static final String PRIVATE_S3_HOST="r2.cloudflarestorage.com";

 /**
  * L'adresse publique a retenir, ou {@code null} pour n'en retenir aucune (C4 T2).
  *
  * <p><strong>Pourquoi ce garde-fou existe.</strong> {@code R2_PUBLIC_BASE_URL}
  * valait {@code https://<compte>.r2.cloudflarestorage.com} : l'API S3 PRIVEE, et
  * sans nom de seau. Chaque lecture de media redirigeait donc vers une adresse qui
  * repond 400 {@code application/xml}. Aucune photo, aucune video, aucun avatar ne
  * s'affichait -- et rien dans les journaux ne le disait, puisque la redirection
  * elle-meme reussissait.</p>
  *
  * <p>Une variable mal renseignee ne doit pas pouvoir casser tout l'affichage en
  * silence. Les trois cas sont donc traites, et chacun est journalise :</p>
  * <ul>
  *   <li>absente : adresses signees, comme avant ce correctif ;</li>
  *   <li>pointant vers l'API S3 privee, ou non conforme : IGNOREE, avec un
  *       avertissement nomme, et retour aux adresses signees -- qui fonctionnent ;</li>
  *   <li>valable : retenue, barre oblique finale retiree.</li>
  * </ul>
  *
  * <p>Refuser plutot que corriger : on ne peut pas deviner le domaine public a
  * partir de l'adresse de l'API S3, et un seau servi par l'API privee n'a pas
  * d'adresse publique du tout.</p>
  */
 static String acceptablePublicBaseUrl(String raw){
  if(raw==null||raw.isBlank()){
   log.info("R2_PUBLIC_BASE_URL n'est pas renseignee : les medias publics sont servis par adresse signee");
   return null;
  }
  String trimmed=raw.trim();
  while(trimmed.endsWith("/"))trimmed=trimmed.substring(0,trimmed.length()-1);
  if(trimmed.isEmpty()){
   log.warn("R2_PUBLIC_BASE_URL ne contient que des barres obliques : adresses publiques desactivees");
   return null;
  }
  if(trimmed.toLowerCase(java.util.Locale.ROOT).contains(PRIVATE_S3_HOST)){
   log.warn("R2_PUBLIC_BASE_URL pointe vers l'API S3 privee : adresses publiques desactivees");
   return null;
  }
  java.net.URI parsed;
  try{
   parsed=java.net.URI.create(trimmed);
  }catch(IllegalArgumentException malformed){
   log.warn("R2_PUBLIC_BASE_URL n'est pas une adresse utilisable : adresses publiques desactivees");
   return null;
  }
  if(!"https".equalsIgnoreCase(parsed.getScheme())||parsed.getHost()==null||parsed.getHost().isBlank()){
   log.warn("R2_PUBLIC_BASE_URL n'est pas une adresse https valide : adresses publiques desactivees");
   return null;
  }
  log.info("R2_PUBLIC_BASE_URL retenue pour les medias publics host={}",parsed.getHost());
  return trimmed;
 }
 public String store(String key,InputStream content,long length,String contentType){
  try{
   BucketObject object=bucketObject(key);
   client.putObject(PutObjectRequest.builder().bucket(object.bucket()).key(object.key()).contentType(contentType).contentLength(length).build(),RequestBody.fromInputStream(content,length));
   return key;
  }catch(SdkException exception){throw unavailable(exception);}
 }
 public ObjectStoragePort.StoredObject open(String key){
  try{
   BucketObject object=bucketObject(key);
   ResponseInputStream<GetObjectResponse> response=client.getObject(GetObjectRequest.builder().bucket(object.bucket()).key(object.key()).build());
   Long length=response.response().contentLength();
   return new ObjectStoragePort.StoredObject(response,length==null?0L:length,response.response().contentType());
  }catch(SdkException exception){throw unavailable(exception);}
 }
 public void delete(String key){
  try{BucketObject object=bucketObject(key);client.deleteObject(DeleteObjectRequest.builder().bucket(object.bucket()).key(object.key()).build());}
  catch(SdkException exception){throw unavailable(exception);}
 }
 /**
  * Signs a direct GET so the client fetches the object from R2, which handles
  * {@code Range} itself. {@code responseContentType} is pinned into the
  * signature so the browser or AVPlayer receives the media type this service
  * recorded, regardless of what the object carries in the bucket.
  *
  * <p>Only the host and the lifetime are logged: a presigned URL embeds the
  * signature and must never reach a log.</p>
  */
 public java.util.Optional<java.net.URI> presignedReadUrl(String key,java.time.Duration ttl,String contentType){
  try{
   BucketObject object=bucketObject(key);
   GetObjectRequest get=GetObjectRequest.builder().bucket(object.bucket()).key(object.key())
    .responseContentType(contentType).build();
   java.net.URI url=presigner.presignGetObject(GetObjectPresignRequest.builder()
    .signatureDuration(ttl).getObjectRequest(get).build()).url().toURI();
   log.debug("R2 presigned read URL issued host={} ttlSeconds={}",url.getHost(),ttl.toSeconds());
   return java.util.Optional.of(url);
  }catch(SdkException exception){throw unavailable(exception);}
  catch(java.net.URISyntaxException exception){
   log.warn("R2 presigned read URL could not be parsed");
   return java.util.Optional.empty();
  }
 }
 /**
  * {@code HEAD} on the object: presence without transferring the body.
  *
  * <p>A missing object answers 404, which the SDK raises as
  * {@link software.amazon.awssdk.services.s3.model.NoSuchKeyException}; that is
  * a legitimate "no" rather than a failure. Any other SDK error means the
  * question could not be answered, and is reported as a storage outage rather
  * than silently read as "absent" — treating an outage as absence would make an
  * idempotent re-upload overwrite an object that is in fact intact.</p>
  */
 public boolean exists(String key){
  if(key==null||key.isBlank())return false;
  try{
   BucketObject object=bucketObject(key);
   client.headObject(software.amazon.awssdk.services.s3.model.HeadObjectRequest.builder()
     .bucket(object.bucket()).key(object.key()).build());
   return true;
  }catch(software.amazon.awssdk.services.s3.model.NoSuchKeyException absent){
   return false;
  }catch(software.amazon.awssdk.services.s3.model.S3Exception exception){
   if(exception.statusCode()==404)return false;
   throw unavailable(exception);
  }catch(SdkException exception){throw unavailable(exception);}
 }
 /**
  * L'adresse publique d'un objet du seau public (C3 M3.1).
  *
  * <p>{@code r2.public-base-url} etait declaree depuis le debut et n'etait lue
  * par personne : toute lecture passait par une adresse signee, y compris pour
  * une video publique. Vide pour le seau prive -- une piece d'identite ne doit
  * jamais avoir d'adresse stable -- et vide si la variable n'est pas renseignee,
  * auquel cas l'appelant garde l'adresse signee.</p>
  */
 public java.util.Optional<java.net.URI> publicReadUrl(String key){
  // C4 T2. `publicBaseUrl` est deja normalisee et validee au demarrage : ici il
  // n'y a plus rien a verifier sur l'adresse, seulement sur la cle.
  if(publicBaseUrl==null)return java.util.Optional.empty();
  if(key==null||!key.startsWith("public/"))return java.util.Optional.empty();
  String objectKey=key.substring("public/".length());
  if(objectKey.isBlank())return java.util.Optional.empty();
  try{
   return java.util.Optional.of(java.net.URI.create(publicBaseUrl+"/"+objectKey));
  }catch(IllegalArgumentException malformed){
   log.warn("La cle ne forme pas une adresse utilisable sous R2_PUBLIC_BASE_URL");
   return java.util.Optional.empty();
  }
 }
 private BucketObject bucketObject(String key){
  if(key==null||key.isBlank())throw new MediaException("INVALID_STORAGE_KEY","Media storage key is required");
  if(key.startsWith("public/"))return new BucketObject(properties.getPublicBucketName(),key.substring("public/".length()));
  if(key.startsWith("private/"))return new BucketObject(properties.getPrivateBucketName(),key.substring("private/".length()));
  throw new MediaException("INVALID_STORAGE_KEY","R2 media keys must start with public/ or private/");
 }
 private record BucketObject(String bucket,String key){}
 private MediaException unavailable(SdkException cause){log.warn("R2 object storage request failed: {}",cause.getMessage());return new MediaException("STORAGE_UNAVAILABLE","Media storage is temporarily unavailable",cause);}
}
