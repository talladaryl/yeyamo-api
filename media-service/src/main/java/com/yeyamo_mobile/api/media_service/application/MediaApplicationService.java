package com.yeyamo_mobile.api.media_service.application;
import java.io.*;import java.nio.charset.StandardCharsets;import java.nio.file.*;import java.security.*;import java.time.*;import java.util.*;
import org.slf4j.Logger;import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;import org.springframework.transaction.annotation.Transactional;
import com.yeyamo_mobile.api.media_service.application.video.EventVideoGuard;import com.yeyamo_mobile.api.media_service.application.port.*;import com.yeyamo_mobile.api.media_service.application.thumbnail.ThumbnailStrategy;
import com.yeyamo_mobile.api.media_service.domain.model.*;import com.yeyamo_mobile.api.media_service.domain.port.MediaRepository;
import com.yeyamo.security.hardening.media.ImageMetadataScrubber;

@Service
public class MediaApplicationService{
 private static final Logger log = LoggerFactory.getLogger(MediaApplicationService.class);
 private final MediaRepository repository;private final ObjectStoragePort storage;private final MediaOutboxPort outbox;
 private final MediaContentPolicy policy;private final List<ThumbnailStrategy> thumbnails;
 private final MediaQuotaService quota;private final AudioTranscodingService transcoding;

 /**
  * Si la vignette d'une <strong>video</strong> est fabriquee hors de la requete d'envoi.
  *
  * <p>Vrai par defaut, et c'est le correctif de R1 : ffmpeg dispose de
  * {@code media.video.ffmpeg-timeout-seconds} par tentative et de deux tentatives, soit
  * jusqu'a 40 s, alors que la Gateway coupe bien avant. L'envoi rend donc
  * {@code PROCESSING} tout de suite et la vignette suit.</p>
  *
  * <p>Les <strong>images</strong> ne sont jamais concernees : leur vignette reste
  * synchrone et elles sont {@code READY} au retour, parce que event-service et
  * booking-service refusent une image qui ne l'est pas (P4cd, P5).</p>
  */
 private final boolean asyncVideoThumbnail;
 /**
  * Le garde video de la partie 5, injecte par MUTATEUR.
  *
  * <p>Facultatif a dessein : les dizaines de tests existants construisent ce
  * service par ses constructeurs, et en ajouter un argument obligatoire les
  * aurait tous casses pour une verification qu'aucun n'exerce. Absent, la video
  * passe comme avant -- ce que verifie un test.</p>
  */
 private EventVideoGuard videoGuard;

 @org.springframework.beans.factory.annotation.Autowired(required=false)
 public void setVideoGuard(EventVideoGuard guard){ videoGuard=guard; }

 /**
  * Qui execute la fabrication differee. Remplacable par un test, qui l'execute alors
  * sur le fil courant au lieu d'attendre un fil virtuel.
  */
 private final ThumbnailDispatcher dispatcher;

 @org.springframework.beans.factory.annotation.Autowired
 public MediaApplicationService(
   MediaRepository r,ObjectStoragePort s,MediaOutboxPort o,MediaContentPolicy p,List<ThumbnailStrategy> t,
   MediaQuotaService q,AudioTranscodingService a,
   @org.springframework.beans.factory.annotation.Value("${media.video.async-thumbnail:true}")
   boolean asyncVideoThumbnail){
  this(r,s,o,p,t,q,a,asyncVideoThumbnail,ThumbnailDispatcher.VIRTUAL_THREAD);}

 /** Forme complete, pour les tests qui veulent une fabrication synchrone et observable. */
 public MediaApplicationService(
   MediaRepository r,ObjectStoragePort s,MediaOutboxPort o,MediaContentPolicy p,List<ThumbnailStrategy> t,
   MediaQuotaService q,AudioTranscodingService a,boolean asyncVideoThumbnail,ThumbnailDispatcher d){
  repository=r;storage=s;outbox=o;policy=p;thumbnails=t;quota=q;transcoding=a;
  this.asyncVideoThumbnail=asyncVideoThumbnail;dispatcher=d;}

 /** Ancienne forme a 7 arguments : la vignette video restait synchrone. */
 public MediaApplicationService(
   MediaRepository r,ObjectStoragePort s,MediaOutboxPort o,MediaContentPolicy p,List<ThumbnailStrategy> t,
   MediaQuotaService q,AudioTranscodingService a){
  this(r,s,o,p,t,q,a,false,ThumbnailDispatcher.VIRTUAL_THREAD);}

 /**
  * Ou s'execute la fabrication differee d'une vignette.
  *
  * <p>Une interface, et non un {@code ExecutorService} : un test a besoin de la forme
  * synchrone, et un fil virtuel suffit en production — la tache est bornee par le
  * delai d'ffmpeg et ne retient aucun fil de la reserve Tomcat.</p>
  */
 public interface ThumbnailDispatcher{
  void dispatch(Runnable task);
  ThumbnailDispatcher VIRTUAL_THREAD=task->Thread.ofVirtual().name("media-thumbnail").start(task);
  ThumbnailDispatcher INLINE=Runnable::run;
 }

 /** Backwards-compatible constructor used by existing tests (5-arg form). */
 public MediaApplicationService(
   MediaRepository r,ObjectStoragePort s,MediaOutboxPort o,MediaContentPolicy p,List<ThumbnailStrategy> t){
  this(r,s,o,p,t,
   new MediaQuotaService(new com.yeyamo_mobile.api.media_service.infrastructure.persistence.InMemoryMediaQuotaRepository(),
    52428800L,524288000L,26214400L,26214400L,104857600L,52428800L,262144000L,1073741824L),
   new AudioTranscodingService(false,"ffmpeg",60L),false,ThumbnailDispatcher.VIRTUAL_THREAD);}

 /**
  * What an upload call did, so the REST layer can answer {@code 201} for a
  * creation and {@code 200} for a reuse or a repair.
  *
  * @param created {@code true} only when a new media row was inserted.
  */
 public record UploadOutcome(MediaAsset media,boolean created){}

 // ---- Upload (original path — no usageType) --------------------------------
 @Transactional
 public MediaAsset upload(String ownerId,String filename,String contentType,byte[] bytes,
   String altText,String aggregateType,String aggregateId,String correlationId){
  return uploadWithOutcome(ownerId,filename,contentType,bytes,altText,aggregateType,aggregateId,
   correlationId,null,false,null,null,null,null,null,null).media();}

 // ---- Upload (extended path — with usageType and rights metadata) ----------
 @Transactional
 public MediaAsset upload(
   String ownerId,String filename,String contentType,byte[] bytes,
   String altText,String aggregateType,String aggregateId,String correlationId,
   MediaUsageType usageType,boolean isArtisan,
   String copyrightOwner,String licenseType,String usagePermission,
   Boolean attributionRequired,ConsentStatus consentStatus,String consentRecordId){
  return uploadWithOutcome(ownerId,filename,contentType,bytes,altText,aggregateType,aggregateId,
   correlationId,usageType,isArtisan,copyrightOwner,licenseType,usagePermission,
   attributionRequired,consentStatus,consentRecordId).media();}

 /** Same contract as {@link #upload}, and also reports whether a media was created. */
 @Transactional
 public UploadOutcome uploadWithOutcome(
   String ownerId,String filename,String contentType,byte[] bytes,
   String altText,String aggregateType,String aggregateId,String correlationId,
   MediaUsageType usageType,boolean isArtisan,
   String copyrightOwner,String licenseType,String usagePermission,
   Boolean attributionRequired,ConsentStatus consentStatus,String consentRecordId){
  return uploadPayloadWithOutcome(ownerId,filename,contentType,MediaPayload.of(bytes),altText,aggregateType,
   aggregateId,correlationId,usageType,isArtisan,copyrightOwner,licenseType,usagePermission,
   attributionRequired,consentStatus,consentRecordId);}

 /**
  * Le meme envoi, depuis une source d'octets quelconque (C3 M2.4).
  *
  * <p>Un seul chemin pour les deux provenances : la version a {@code byte[]}
  * ci-dessus delegue ici, de sorte que l'idempotence, le quota, la boite d'envoi
  * et les codes d'erreur ne puissent pas diverger entre une image et une video.
  * Ce qui change, c'est que les octets ne traversent plus le tas : ils sont lus
  * en flux vers R2 depuis le fichier temporaire du conteneur.</p>
  *
  * <p>Le contrat de l'API est inchange, empreinte comprise : {@code sha256}
  * calcule la meme valeur en flux qu'en memoire, donc une video deja envoyee
  * reste deduplique.</p>
  *
  * <p>Un NOM distinct, et non une surcharge : {@code byte[]} et {@code MediaPayload}
  * sont tous deux des types reference, donc un quatrieme argument {@code null}
  * rendait l'appel ambigu -- ce que les tests existants font.</p>
  */
 @Transactional
 public UploadOutcome uploadPayloadWithOutcome(
   String ownerId,String filename,String contentType,MediaPayload payload,
   String altText,String aggregateType,String aggregateId,String correlationId,
   MediaUsageType usageType,boolean isArtisan,
   String copyrightOwner,String licenseType,String usagePermission,
   Boolean attributionRequired,ConsentStatus consentStatus,String consentRecordId){

  // 1. Validate MIME + magic bytes
  // Seuls les premiers octets sont lus : treize suffisent a toutes les signatures.
  MediaType type = policy.validate(contentType, payload.size(), payload.head(MAGIC_BYTES));

  // 2. Resolve effective type (PDF → DOCUMENT or CERTIFICATE based on usageType)
  MediaType effectiveType = policy.resolveEffectiveType(type, usageType);

  // 3. Document/Certificate MIME whitelist
  if(effectiveType==MediaType.DOCUMENT||effectiveType==MediaType.CERTIFICATE){
   policy.validateDocumentMime(contentType);}

  /*
   * 3 bis. AP 1.1. Les metadonnees de l'image partent AVANT tout le reste.
   *
   * <p><strong>Ce qui partait au stockage.</strong> Les octets ORIGINAUX, intacts.
   * {@code ExifOrientation} ne fait que LIRE la balise d'orientation pour calculer
   * les dimensions de la vignette -- son commentaire le dit lui-meme : « Rien
   * d'autre n'est decode -- ni vignette EXIF, ni GPS, ni fabricant. » La position
   * GPS, le modele d'appareil et la date de prise de vue arrivaient donc dans R2,
   * et {@code GET /api/v1/media/{id}/content} les rendait a quiconque peut lire le
   * media. Une photo de terrasse publiee par un restaurateur donnait les
   * coordonnees de son commerce.</p>
   *
   * <p><strong>Pourquoi ICI, et avant l'empreinte.</strong> L'empreinte doit etre
   * celle des octets REELLEMENT stockes, sinon l'idempotence rendrait un media
   * dont le contenu ne correspond pas. Le transcodage audio recalcule la sienne
   * apres coup ({@code :251}) ; le nettoyage, lui, peut se faire avant, et une
   * seule empreinte suffit alors.</p>
   *
   * <p>Une image envoyee AVANT ce changement garde l'empreinte de ses octets non
   * nettoyes : la renvoyer apres creera donc une nouvelle ligne au lieu de
   * reutiliser l'ancienne. C'est le prix d'un seul envoi par image deja
   * presente.</p>
   *
   * <p>Les images sont bornees a 10 Mio et tiennent toujours en memoire --
   * {@code streamedToDisk} ne vise que la video --, donc {@code all()} ne lit ici
   * aucun fichier temporaire.</p>
   */
  if(effectiveType==MediaType.IMAGE){
   payload = MediaPayload.of(ImageMetadataScrubber.scrub(payload.all(),contentType));
  }

  /*
   * 3 ter. Partie 5. La video : sondee, refusee si elle n'est pas lisible
   * partout, puis nettoyee de ses metadonnees.
   *
   * <p><strong>Le defaut.</strong> La phase 1 a retire les metadonnees des
   * IMAGES ; les videos, elles, partaient intactes. Un MOV filme a l'iPhone porte
   * la position de la prise de vue dans l'atome `©xyz` de sa boite `udta`, sous
   * une forme ISO 6709. Elle survit a toute copie, et `GET /media/{id}/content` la
   * rendait a quiconque peut lire le media.</p>
   *
   * <p><strong>Et le codec.</strong> Les iPhone filment en HEVC par defaut ;
   * beaucoup d'Android ne le lisent pas. Une telle video s'affichait en rectangle
   * noir, sans erreur ni message. Le codec ne se devine pas depuis le conteneur :
   * un `.mp4` porte aussi bien du H.264 que du HEVC. ffprobe tranche.</p>
   *
   * <p><strong>Pourquoi ici, comme pour l'image.</strong> L'empreinte doit etre
   * celle des octets REELLEMENT stockes. Le remuxage change l'enveloppe du
   * fichier, donc son empreinte : le faire apres rendrait une idempotence
   * mensongere. Une video envoyee AVANT ce changement garde l'empreinte de ses
   * octets non nettoyes, donc un renvoi creera une nouvelle ligne plutot que de
   * reutiliser l'ancienne -- le prix d'un seul envoi par video deja presente, le
   * meme qu'a paye l'image en phase 1.</p>
   *
   * <p>Le garde LEVE pour un codec refuse : la remontee en 400 est voulue.</p>
   */
  if(effectiveType==MediaType.VIDEO&&videoGuard!=null){
   payload = videoGuard.verifyAndScrub(payload,contentType);
  }

  // 4. Idempotence — before the quota check and before any storage.
  //
  // Placed ahead of the quota deliberately: reusing a media the owner has
  // already uploaded consumes no new storage, so an owner sitting at their
  // daily ceiling must still be able to reuse one of their own videos in a
  // story. Enforcing the quota first would answer QUOTA_EXCEEDED for a request
  // that stores nothing.
  String checksum = sha256(payload);
  String storageVisibility = storageVisibility(effectiveType);
  UploadOutcome reused = reuseOrRepair(checksum,ownerId,storageVisibility,effectiveType,payload,contentType,correlationId);
  if(reused!=null) return reused;

  // 5. Quota check (before any storage)
  quota.checkAndEnforce(ownerId, isArtisan, effectiveType, usageType, payload.size());

  // 6. Audio transcoding (best-effort, non-blocking failure)
  // Seul l'audio passe ici, et seul l'audio lit donc ses octets en entier.
  MediaPayload finalPayload = payload;
  String finalContentType = contentType;
  if(effectiveType==MediaType.AUDIO && transcoding.isEnabled()){
   AudioTranscodingService.TranscodeResult result = transcoding.transcode(payload.all(),contentType);
   finalPayload = MediaPayload.of(result.bytes());
   finalContentType = result.contentType();
   if(result.transcoded()){
    // The row carries the checksum of the bytes actually stored, so the
    // idempotence lookup has to be repeated on the transcoded fingerprint:
    // the first lookup used the fingerprint of the file as uploaded, which is
    // not what a previous upload of the same source file left in the database.
    // Still before any storage.
    checksum = sha256(finalPayload);
    UploadOutcome reusedTranscoded =
      reuseOrRepair(checksum,ownerId,storageVisibility,effectiveType,finalPayload,finalContentType,correlationId);
    if(reusedTranscoded!=null) return reusedTranscoded;
   }}

  // 7. Store original (or transcoded) file
  String safeFilename = safe(filename);
  String originalKey = key(storageVisibility,"originals", safeFilename);
  String stored = null, thumbKey = null;

  try{
   // Le flux part du fichier temporaire pour une video : aucun tableau de la
   // taille du fichier n'est alloue ici.
   try(InputStream content = finalPayload.open()){
    stored = storage.store(originalKey,content,finalPayload.size(),finalContentType);
   }catch(IOException streamFailure){
    throw new UncheckedIOException(streamFailure);
   }

   // 8. Create domain asset with effective type
   MediaAsset media;
   if(usageType!=null||copyrightOwner!=null||consentStatus!=null){
    media = MediaAsset.createWithUsage(ownerId,effectiveType,usageType,safeFilename,finalContentType,
     finalPayload.size(),checksum,stored,altText,aggregateType,aggregateId,
     copyrightOwner,licenseType,usagePermission,attributionRequired,consentStatus,consentRecordId);
   } else {
    media = MediaAsset.create(ownerId,effectiveType,safeFilename,finalContentType,finalPayload.size(),checksum,stored,altText,aggregateType,aggregateId);
   }

   // 9. Set audio duration placeholder (duration extraction requires ffprobe; deferred to async pipeline)
   media = repository.save(media);
   outbox.append("media.uploaded",media,correlationId,ownerId);

   // 10. Thumbnail
   //
   // Une VIDEO sort d'ici en READY / PENDING : ffmpeg tourne apres la reponse.
   // La requete d'envoi ne porte donc plus un budget qui peut atteindre 40 s
   // (deux tentatives de media.video.ffmpeg-timeout-seconds), alors que la
   // Gateway coupe bien avant.
   //
   // READY, et non PROCESSING : metadata() refuse un media non READY, donc une
   // video laissee en PROCESSING serait INDISPONIBLE -- pas seulement privee de
   // vignette -- pendant toute la duree d'ffmpeg, et le Feed afficherait
   // « Video indisponible ». thumbnailStatus=PENDING porte l'information « en
   // traitement », et c'est elle que le client lit sur GET /api/v1/media/{id}.
   //
   // Une IMAGE garde sa vignette synchrone et reste READY au retour, vignette
   // comprise : c'est le contrat dont dependent les images d'evenement (P4cd)
   // et d'offre (P5).
   boolean deferThumbnail = asyncVideoThumbnail && effectiveType==MediaType.VIDEO;
   if(deferThumbnail){
    media.readyWithPendingThumbnail();
   } else {
    try{
     ThumbnailStrategy strategy = thumbnails.stream().filter(t->t.supports(effectiveType)).findFirst().orElseThrow();
     // Une video ne passe pas ici : sa vignette est differee (voir deferThumbnail).
     ThumbnailStrategy.Thumbnail thumb = strategy.generate(finalPayload.all(),finalContentType);
     // C4 T1. La cle RENDUE par le magasin, et non celle qu'on lui a donnee.
     //
     // C'etait la cause du 400 LEGACY_LOCAL_STORAGE_UNAVAILABLE sur TOUTES les
     // miniatures. `RoutedObjectStorageAdapter.store` prefixe la cle de `r2/`
     // et rend la cle PREFIXEE ; c'est ce prefixe, et lui seul, qui fait router
     // la lecture vers R2. L'original capturait bien ce retour (voir `stored`
     // plus haut) ; la miniature le jetait et enregistrait la cle brute. Elle
     // etait donc relue comme un fichier local herite -- absent, puisque le
     // stockage local est desactive en production.
     //
     // Les octets, eux, partaient bien vers R2 : seul l'enregistrement etait faux.
     thumbKey = storage.store(key(storageVisibility,"thumbnails",media.getId()+".jpg"),
       new ByteArrayInputStream(thumb.bytes()),thumb.bytes().length,thumb.contentType());
     media.ready(thumbKey,thumb.width(),thumb.height(),thumb.durationMs());
    }catch(Exception thumbnailFailure){
     safeDelete(thumbKey); thumbKey=null;
     media.readyWithoutThumbnail(thumbnailFailure.getMessage(),null);
     log.warn("Thumbnail generation failed for media {}: {}",media.getId(),thumbnailFailure.getMessage());
    }
   }

   media = repository.save(media);
   String eventType = deferThumbnail?"media.processing"
     :media.getThumbnailStatus()==ThumbnailStatus.READY?"media.ready":"media.thumbnail_failed";
   outbox.append(eventType,media,correlationId,ownerId);

   // 11. Record quota after successful upload
   quota.recordUpload(ownerId,effectiveType,finalPayload.size());

   // 12. La vignette differee, APRES la validation de la transaction : un fil
   //     lance avant verrait une ligne qui n'existe pas encore pour lui.
   if(deferThumbnail) afterCommit(media.getId(),correlationId,ownerId);

   return new UploadOutcome(media,true);

  }catch(RuntimeException failure){
   if(thumbKey!=null)safeDelete(thumbKey);
   if(stored!=null)safeDelete(stored);
   outbox.append("media.rejected",
    MediaAsset.create(ownerId,type,safeFilename,contentType,payload.size(),checksum,"rejected",altText,aggregateType,aggregateId),
    correlationId,ownerId);
   throw failure;
  }
 }

 /**
  * Resolves an upload that the owner has already performed, byte for byte.
  *
  * <p>Three outcomes:</p>
  * <ul>
  *   <li>nothing live matches — returns {@code null}, and the caller creates;</li>
  *   <li>a match whose storage visibility differs from the one this upload
  *       resolves to — {@code 409 MEDIA_DUPLICATE_VISIBILITY_MISMATCH}. The
  *       visibility of an existing media is never changed, because the object
  *       would have to move between the public and the private bucket while
  *       URLs already handed out keep pointing at the old one;</li>
  *   <li>a match with the same visibility — reused, after repairing its bytes
  *       if the file behind the row has gone.</li>
  * </ul>
  *
  * <p>Neither branch records quota or emits a creation event: nothing is
  * created, and the owner is not charged twice for one file.</p>
  */
 private UploadOutcome reuseOrRepair(String checksum,String ownerId,String storageVisibility,
   MediaType effectiveType,MediaPayload payload,String contentType,String correlationId){
  MediaAsset existing=repository.findActiveByChecksumAndOwnerId(checksum,ownerId).orElse(null);
  if(existing==null) return null;

  String existingVisibility=storageVisibility(existing.getType());
  if(!existingVisibility.equals(storageVisibility)){
   throw new MediaException("MEDIA_DUPLICATE_VISIBILITY_MISMATCH",
     "This media was already uploaded with a different visibility",
     Map.of("existingMediaId",existing.getId().toString()));
  }

  if(storage.exists(existing.getStorageKey())){
   log.info("event=MEDIA_UPLOAD_DEDUPLICATED mediaId={} ownerId={}",existing.getId(),ownerId);
   return new UploadOutcome(existing,false);
  }

  // The row says the media is usable but its bytes are gone — the state left
  // behind when media were written outside the mounted volume. The same upload
  // is the repair: rewrite at the original key so every URL already handed out
  // keeps working.
  log.warn("event=MEDIA_CONTENT_REPAIRED mediaId={}",existing.getId());
  try(InputStream content=payload.open()){
   storage.overwrite(existing.getStorageKey(),content,payload.size(),contentType);
  }catch(IOException streamFailure){
   throw new UncheckedIOException(streamFailure);
  }

  String thumbKey=null;
  try{
   ThumbnailStrategy strategy=thumbnails.stream().filter(t->t.supports(effectiveType)).findFirst().orElseThrow();
   ThumbnailStrategy.Thumbnail thumb=strategy.generate(payload.all(),contentType);
   // C4 T1. Meme defaut, meme correction. `overwrite` conserve la cle deja
   // stockee (prefixe comprise) ; une cle NEUVE doit en revanche passer par
   // `store`, qui est le seul a poser le marqueur du magasin.
   if(existing.getThumbnailKey()!=null){
    thumbKey=existing.getThumbnailKey();
    storage.overwrite(thumbKey,new ByteArrayInputStream(thumb.bytes()),thumb.bytes().length,thumb.contentType());
   } else {
    thumbKey=storage.store(key(storageVisibility,"thumbnails",existing.getId()+".jpg"),
      new ByteArrayInputStream(thumb.bytes()),thumb.bytes().length,thumb.contentType());
   }
   existing.ready(thumbKey,thumb.width(),thumb.height(),thumb.durationMs());
  }catch(Exception thumbnailFailure){
   // The original is back, which is what the viewer needs; a missing thumbnail
   // is recoverable later by the startup backfill.
   existing.readyWithoutThumbnail(thumbnailFailure.getMessage(),existing.getDurationMs());
   log.warn("Thumbnail regeneration failed while repairing media {}: {}",existing.getId(),thumbnailFailure.getMessage());
  }

  MediaAsset repaired=repository.save(existing);
  outbox.append(repaired.getThumbnailStatus()==ThumbnailStatus.READY?"media.ready":"media.thumbnail_failed",
    repaired,correlationId,ownerId);
  return new UploadOutcome(repaired,false);
 }

 @Transactional(readOnly=true)
 public MediaAsset metadata(UUID id){
  MediaAsset m=required(id);
  if(!m.readable())throw new MediaException("MEDIA_NOT_AVAILABLE","Media is not available");
  return m;}

 @Transactional(readOnly=true)
 public ObjectStoragePort.StoredObject content(UUID id,boolean thumbnail){
  MediaAsset m=metadata(id);
  String k=thumbnail?m.getThumbnailKey():m.getStorageKey();
  if(k==null)throw new MediaException("THUMBNAIL_NOT_AVAILABLE","Thumbnail is not available");
  ObjectStoragePort.StoredObject stored=storage.open(k);
  return new ObjectStoragePort.StoredObject(stored.content(),stored.length(),thumbnail?"image/jpeg":m.getContentType());}

 /** Storage key and effective media type of a deliverable object. */
 public record ContentLocation(String storageKey,String contentType){}

 /**
  * Resolves where an object lives and which media type to advertise, without
  * opening it. The delivery layer needs this to choose between a byte-range
  * response, a presigned redirect and a plain stream; opening the object first
  * would consume the single-shot stream that only one of those three paths uses.
  *
  * <p>Applies exactly the same availability checks as {@link #content(UUID, boolean)}.</p>
  */
 @Transactional(readOnly=true)
 public ContentLocation contentLocation(UUID id,boolean thumbnail){
  MediaAsset m=metadata(id);
  String k=thumbnail?m.getThumbnailKey():m.getStorageKey();
  if(k==null)throw new MediaException("THUMBNAIL_NOT_AVAILABLE","Thumbnail is not available");
  return new ContentLocation(k,thumbnail?"image/jpeg":m.getContentType());}

 /**
  * L'emplacement d'une miniature, ou rien (C4 T1).
  *
  * <p>Rend vide dans les deux cas ou la miniature n'est pas servable : aucune
  * cle enregistree, ou une cle que le magasin actif ne peut pas servir -- une
  * cle du stockage local herite alors que celui-ci est desactive. Les deux
  * veulent dire la meme chose pour le client : <strong>pas encore prete</strong>,
  * donc 404, et non 400 « requete invalide » ni 500.</p>
  *
  * <p>Aucun appel reseau : la decision se prend sur la forme de la cle.</p>
  */
 @Transactional(readOnly=true)
 public Optional<ContentLocation> thumbnailLocation(UUID id){
  MediaAsset m=metadata(id);
  String k=m.getThumbnailKey();
  if(k==null||!storage.canServe(k))return Optional.empty();
  return Optional.of(new ContentLocation(k,"image/jpeg"));}

 /** Repositionable resource for a key, when the configured store offers one. */
 public Optional<org.springframework.core.io.Resource> seekable(String storageKey){
  return storage.seekableResource(storageKey);}

 /** Adresse publique stable d'une cle, quand le magasin en publie une (C3 M3.1). */
 public Optional<java.net.URI> publicRead(String storageKey){
  return storage.publicReadUrl(storageKey);}

 /** Short-lived direct read URL for a key, when the configured store signs one. */
 public Optional<java.net.URI> presignedRead(String storageKey,java.time.Duration ttl,String contentType){
  return storage.presignedReadUrl(storageKey,ttl,contentType);}

 /** Opens a key directly, for the fallback path that can neither seek nor redirect. */
 public ObjectStoragePort.StoredObject openForDelivery(String storageKey,String contentType){
  ObjectStoragePort.StoredObject stored=storage.open(storageKey);
  return new ObjectStoragePort.StoredObject(stored.content(),stored.length(),contentType);}

 /**
  * Programme la fabrication de la vignette pour apres la validation de la transaction.
  *
  * <p>Sans transaction active — un appel direct depuis un test — la tache part tout de
  * suite : le media est alors deja visible.</p>
  */
 private void afterCommit(UUID mediaId,String correlationId,String ownerId){
  Runnable task=()->completeDeferredThumbnail(mediaId,correlationId,ownerId);
  if(!org.springframework.transaction.support.TransactionSynchronizationManager.isSynchronizationActive()){
   dispatcher.dispatch(task);return;}
  org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
   new org.springframework.transaction.support.TransactionSynchronization(){
    @Override public void afterCommit(){dispatcher.dispatch(task);}});
 }

 /**
  * Termine un media laisse en {@code PROCESSING} par un envoi de video.
  *
  * <p>Quelle que soit l'issue, le media <strong>finit READY</strong> : une vignette
  * irrecuperable ne doit pas laisser une video inlisable pour toujours, et
  * {@code readable()} ne regarde que {@code status}. L'echec se lit alors sur
  * {@code thumbnailStatus=FAILED}, exactement comme avant R1 lorsque la fabrication
  * synchrone echouait.</p>
  */
 public void completeDeferredThumbnail(UUID mediaId,String correlationId,String ownerId){
  ThumbnailRetryOutcome outcome;
  try{
   outcome=retryThumbnail(mediaId);
  }catch(RuntimeException isolated){
   log.warn("event=MEDIA_THUMBNAIL_DEFERRED_ERROR mediaId={} message={}",mediaId,isolated.getMessage());
   outcome=ThumbnailRetryOutcome.FAILED;
  }
  if(outcome==ThumbnailRetryOutcome.REGENERATED){
   repository.findById(mediaId).ifPresent(m->outbox.append("media.ready",m,correlationId,ownerId));
   return;}
  releaseWithoutThumbnail(mediaId,outcome,correlationId,ownerId);
 }

 /** Fait passer en READY un media dont la vignette differee n'a pas abouti. */
 @Transactional
 void releaseWithoutThumbnail(UUID mediaId,ThumbnailRetryOutcome outcome,String correlationId,String ownerId){
  repository.findById(mediaId).ifPresent(media->{
   if(media.getStatus()==MediaStatus.READY&&media.getThumbnailStatus()!=ThumbnailStatus.PENDING)return;
   media.readyWithoutThumbnail("deferred thumbnail "+outcome,null);
   repository.save(media);
   outbox.append("media.thumbnail_failed",media,correlationId,ownerId);
   log.warn("event=MEDIA_THUMBNAIL_DEFERRED_FAILED mediaId={} outcome={}",mediaId,outcome);
  });
 }

 /** Result of one catch-up attempt, so the caller can count each case apart. */
 public enum ThumbnailRetryOutcome{REGENERATED,CONTENT_MISSING,FAILED}

 /** Media whose thumbnail generation failed and could be retried. */
 @Transactional(readOnly=true)
 public List<MediaAsset> withFailedThumbnail(MediaType type,int limit){
  return repository.findWithFailedThumbnail(type,limit);}

 /**
  * Re-runs thumbnail generation for one media and promotes it to READY on
  * success. Used by the startup catch-up for the videos uploaded while ffmpeg
  * was missing from the image.
  *
  * <p>The original is read fully into memory, as the upload path already does.
  * Callers must therefore process one media at a time: the ceiling is then one
  * file, bounded by {@code media.upload.max-video-bytes}.</p>
  */
 @Transactional
 public ThumbnailRetryOutcome retryThumbnail(UUID id){
  MediaAsset media=repository.findById(id).orElse(null);
  if(media==null||media.getStorageKey()==null)return ThumbnailRetryOutcome.CONTENT_MISSING;

  // C3 M2.5. L'original descend sur le DISQUE, pas dans le tas.
  //
  // Avant : `content.readAllBytes()` allouait un tableau de la taille de la
  // video -- 45 Mio pour celle du test de Daryl -- que `VideoThumbnailStrategy`
  // reecrivait aussitot dans un fichier temporaire pour appeler ffmpeg. Deux
  // copies, pour un pic de tas que `-Xmx384m` ne pouvait pas absorber ; et comme
  // `-XX:+ExitOnOutOfMemoryError` tue la JVM, la tache differee mourait avec
  // elle. Le media restait alors en PENDING pour toujours, ce qui est exactement
  // ce que Daryl a observe -- 503 sur les images pendant une vingtaine de
  // secondes juste apres l'envoi, le temps que le conteneur redemarre.
  Path original;
  try{
   original=Files.createTempFile("yeyamo-original-",".bin");
  }catch(IOException unavailable){
   log.warn("event=MEDIA_THUMBNAIL_TEMP_UNAVAILABLE mediaId={} reason={}",id,unavailable.getMessage());
   return ThumbnailRetryOutcome.FAILED;
  }
  try{
   try(InputStream content=storage.open(media.getStorageKey()).content()){
    Files.copy(content,original,StandardCopyOption.REPLACE_EXISTING);
   }catch(Exception absent){
    return ThumbnailRetryOutcome.CONTENT_MISSING;
   }
   if(Files.size(original)==0L)return ThumbnailRetryOutcome.CONTENT_MISSING;

   String thumbKey=null;
   try{
    ThumbnailStrategy strategy=thumbnails.stream().filter(t->t.supports(media.getType())).findFirst().orElseThrow();
    ThumbnailStrategy.Thumbnail thumb=strategy.generate(original,media.getContentType());
    // C4 T1. La cle rendue par le magasin. C'est ce chemin que prennent la
    // vignette DIFFEREE d'une video et le rattrapage au demarrage : les deux
    // enregistraient une cle sans marqueur, donc illisible ensuite.
    thumbKey=storage.store(key(storageVisibility(media.getType()),"thumbnails",media.getId()+".jpg"),
      new ByteArrayInputStream(thumb.bytes()),thumb.bytes().length,thumb.contentType());
    media.ready(thumbKey,thumb.width(),thumb.height(),thumb.durationMs());
    repository.save(media);
    return ThumbnailRetryOutcome.REGENERATED;
   }catch(RuntimeException failure){
    safeDelete(thumbKey);
    log.warn("Thumbnail retry failed for media {}: {}",id,failure.getMessage());
    return ThumbnailRetryOutcome.FAILED;
   }
  }catch(IOException failure){
   log.warn("Thumbnail retry failed for media {}: {}",id,failure.getMessage());
   return ThumbnailRetryOutcome.FAILED;
  }finally{
   try{Files.deleteIfExists(original);}catch(IOException ignored){
    log.warn("event=MEDIA_THUMBNAIL_TEMP_CLEANUP_FAILED path={}",original);
   }
  }}

 /**
  * Les videos dont la vignette est restee en chemin (C3 M2.5).
  *
  * <p>{@link #withFailedThumbnail} ne voit que {@code FAILED}. Or une video peut
  * rester en {@code PENDING} indefiniment : la tache differee ne tourne qu'une
  * fois, en memoire, et si le conteneur meurt entre la validation de la
  * transaction et la fin d'ffmpeg -- ce qui arrivait, voir {@link #retryThumbnail}
  * -- plus personne ne la reprend. Ces lignes-la etaient donc abandonnees, et
  * c'est ce que Daryl a vu : {@code thumbnailStatus PENDING} qui ne bouge plus.</p>
  */
 @Transactional(readOnly=true)
 public List<MediaAsset> withPendingThumbnail(MediaType type,int limit){
  return repository.findWithPendingThumbnail(type,limit);}

 /**
  * Les miniatures enregistrees dans un magasin qui n'est plus servable (C4 T1).
  *
  * <p>Celles-la sont en {@code READY} : le rattrapage de C3 ne les voyait pas,
  * puisqu'il ne cherchait que {@code FAILED} et {@code PENDING}. Ce sont
  * pourtant elles qui causaient les 400 sur toutes les miniatures de
  * production -- une cle enregistree sans le marqueur du magasin R2.</p>
  *
  * <p>Vide quand le magasin n'impose aucun prefixe : il n'y a alors rien a
  * rattraper, et la question ne se pose pas.</p>
  */
 @Transactional(readOnly=true)
 public List<MediaAsset> withUnservableThumbnail(MediaType type,int limit){
  return storage.servableKeyPrefix()
    .map(prefix->repository.findWithUnservableThumbnail(type,prefix,limit))
    .orElseGet(List::of);}

 /**
  * Retrieve protected content only when the signed URL token is valid.
  * Used by DOCUMENT and CERTIFICATE assets.
  */
 @Transactional(readOnly=true)
 public ObjectStoragePort.StoredObject protectedContent(UUID id, long expiresEpoch, String sig,
   SignedUrlService signedUrlService){
  signedUrlService.validate(id,expiresEpoch,sig);
  return content(id,false);}

 @Transactional
 public void delete(UUID id,String actorId,boolean admin,String correlationId){
  MediaAsset m=required(id);
  if(!admin&&!m.getOwnerId().equals(actorId))
   throw new MediaException("MEDIA_FORBIDDEN","Only the owner can delete this media");
  m.delete();repository.save(m);outbox.append("media.deleted",m,correlationId,actorId);
  safeDelete(m.getStorageKey());safeDelete(m.getThumbnailKey());}

 // -------------------------------------------------------------------------
 private MediaAsset required(UUID id){return repository.findById(id).orElseThrow(()->new MediaException("MEDIA_NOT_FOUND","Media not found"));}
 private String storageVisibility(MediaType type){return type==MediaType.DOCUMENT||type==MediaType.CERTIFICATE?"private":"public";}
 private String key(String visibility,String prefix,String filename){LocalDate d=LocalDate.now(ZoneOffset.UTC);return visibility+"/"+prefix+"/"+d.getYear()+"/"+String.format("%02d",d.getMonthValue())+"/"+UUID.randomUUID()+"-"+filename;}
 private String safe(String filename){String f=filename==null?"upload":filename.replace("\\","/");f=f.substring(f.lastIndexOf('/')+1).replaceAll("[^a-zA-Z0-9._-]","_");return f.isBlank()?"upload":f.substring(0,Math.min(f.length(),180));}
 private String sha256(byte[] bytes){try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}}

 /** Combien d'octets de tete suffisent a reconnaitre une signature de fichier. */
 private static final int MAGIC_BYTES=16;
 /** Taille du tampon de lecture de l'empreinte : constante, quelle que soit la video. */
 private static final int DIGEST_BUFFER=8192;

 /**
  * L'empreinte, calculee en flux (C3 M2.4).
  *
  * <p>Meme valeur qu'en memoire -- SHA-256 est un calcul par blocs -- donc la
  * deduplication d'une video deja envoyee continue de fonctionner a l'identique.
  * La memoire utilisee est celle du tampon, pas celle du fichier.</p>
  */
 private String sha256(MediaPayload payload){
  try(InputStream in=payload.open()){
   MessageDigest digest=MessageDigest.getInstance("SHA-256");
   byte[] buffer=new byte[DIGEST_BUFFER];
   for(int read=in.read(buffer);read>0;read=in.read(buffer)) digest.update(buffer,0,read);
   return HexFormat.of().formatHex(digest.digest());
  }catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);
  }catch(IOException e){throw new UncheckedIOException(e);}}
 private void safeDelete(String key){if(key==null)return;try{storage.delete(key);}catch(RuntimeException ignored){}}
}
