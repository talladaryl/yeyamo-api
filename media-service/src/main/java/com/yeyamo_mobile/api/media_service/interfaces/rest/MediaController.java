package com.yeyamo_mobile.api.media_service.interfaces.rest;
import java.io.IOException;import java.net.URI;import java.nio.file.*;import java.time.Duration;import java.util.*;
import org.slf4j.Logger;import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.InputStreamResource;import org.springframework.core.io.Resource;import org.springframework.core.io.support.ResourceRegion;
import org.springframework.http.*;import org.springframework.security.core.*;import org.springframework.web.bind.annotation.*;import org.springframework.web.multipart.MultipartFile;
import com.yeyamo_mobile.api.media_service.application.MediaApplicationService;import com.yeyamo_mobile.api.media_service.application.MediaContentPolicy;
import com.yeyamo_mobile.api.media_service.application.MediaPayload;
import com.yeyamo_mobile.api.media_service.application.SignedUrlService;
import com.yeyamo_mobile.api.media_service.application.port.ObjectStoragePort;
import com.yeyamo_mobile.api.media_service.domain.model.ConsentStatus;
import com.yeyamo_mobile.api.media_service.domain.model.MediaUsageType;
import io.swagger.v3.oas.annotations.*;import io.swagger.v3.oas.annotations.media.*;import io.swagger.v3.oas.annotations.responses.*;import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;

@RestController @RequestMapping("/api/v1/media") @Tag(name="Media",description="Upload, metadata and delivery of YeYamo media")
public class MediaController{
 private static final Logger log=LoggerFactory.getLogger(MediaController.class);
 private final MediaApplicationService service;
 private final MediaContentPolicy policy;
 private final SignedUrlService signedUrlService;
 private final boolean redirectEnabled;
 private final Duration presignedTtl;

 public MediaController(MediaApplicationService s, MediaContentPolicy p, SignedUrlService su,
   @Value("${media.delivery.redirect-enabled:true}") boolean redirectEnabled,
   @Value("${media.delivery.presigned-ttl:PT10M}") Duration presignedTtl){
  service=s; policy=p; signedUrlService=su;
  this.redirectEnabled=redirectEnabled;
  this.presignedTtl=presignedTtl;
 }

 // ---- Upload (original endpoint — no usageType, fully backwards-compatible) ----
 @Operation(summary="Upload an image or video",security=@SecurityRequirement(name="bearerAuth"))
 @ApiResponse(responseCode="201",description="Media stored")
 @ApiResponse(responseCode="200",description="Identical media already uploaded by this owner; the existing one is returned")
 @PostMapping(consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
 public ResponseEntity<MediaResponse> upload(
   @RequestPart("file") MultipartFile file,
   @RequestParam(required=false) String altText,
   @RequestParam(required=false) String aggregateType,
   @RequestParam(required=false) String aggregateId,
   @RequestHeader(value="X-Correlation-Id",required=false) String correlationId,
   Authentication auth) throws IOException{
  policy.validateDeclaredSize(file.getContentType(),file.getSize());
  return withPayload(file,payload->created(service.uploadPayloadWithOutcome(auth.getName(),file.getOriginalFilename(),
   file.getContentType(),payload,altText,aggregateType,aggregateId,correlationId,
   null,false,null,null,null,null,null,null)));}

 /** Ce que fait l'envoi une fois les octets localises. */
 @FunctionalInterface private interface PayloadAction{ResponseEntity<MediaResponse> apply(MediaPayload payload);}

 /** Les types dont le contenu passe par un fichier temporaire au lieu du tas. */
 private static boolean streamedToDisk(String contentType){
  return contentType!=null&&contentType.toLowerCase(Locale.ROOT).startsWith("video/");}

 /**
  * Localise les octets de l'envoi, puis nettoie (C3 M2.4).
  *
  * <p><strong>Une video passe par le disque.</strong> {@code file.getBytes()}
  * allouait un tableau de la taille du fichier -- 45 Mio pour la video du test de
  * Daryl -- avant toute validation, et aux cotes de la copie que le client R2 en
  * fait ensuite. Avec {@code -Xmx384m}, c'est le conteneur qui se remplit, et
  * Docker tue alors sans laisser de trace JVM.</p>
  *
  * <p>Le fichier temporaire est ecrit dans un REPERTOIRE a lui : {@code transferTo}
  * refuse une destination qui existe deja, et un repertoire dedie evite aussi
  * qu'un nom devine par un tiers soit lu entre l'ecriture et la suppression.</p>
  *
  * <p>La suppression est dans un {@code finally}, et elle couvre les deux : le
  * fichier ET son repertoire. Un echec de suppression est journalise, jamais
  * propage -- l'envoi a reussi, et une erreur de menage ne doit pas l'annuler.</p>
  *
  * <p>Les images, l'audio et les documents gardent le chemin en memoire : ils sont
  * bornes a 10 Mio, et leur vignette comme leur transcodage ont de toute facon
  * besoin des octets.</p>
  */
 private ResponseEntity<MediaResponse> withPayload(MultipartFile file,PayloadAction action) throws IOException{
  if(!streamedToDisk(file.getContentType())) return action.apply(MediaPayload.of(file.getBytes()));
  Path directory=Files.createTempDirectory("yeyamo-upload-");
  Path target=directory.resolve("content.bin");
  try{
   file.transferTo(target);
   return action.apply(MediaPayload.of(target.toFile()));
  }finally{
   try{
    Files.deleteIfExists(target);
    Files.deleteIfExists(directory);
   }catch(IOException cleanupFailure){
    log.warn("event=MEDIA_TEMP_CLEANUP_FAILED path={} reason={}",directory,cleanupFailure.getMessage());
   }
  }}

 /** {@code 201} for a new media, {@code 200} when an existing one is reused or repaired. */
 private ResponseEntity<MediaResponse> created(MediaApplicationService.UploadOutcome outcome){
  return ResponseEntity.status(outcome.created()?HttpStatus.CREATED:HttpStatus.OK)
    .body(MediaResponse.from(outcome.media()));}

 // ---- Upload (extended endpoint — with usageType and rights metadata) ----------
 @Operation(summary="Upload culture or artisan media with usage type and rights",
            security=@SecurityRequirement(name="bearerAuth"))
 @ApiResponse(responseCode="201",description="Media stored")
 @ApiResponse(responseCode="200",description="Identical media already uploaded by this owner; the existing one is returned")
 @PostMapping(path="/culture",consumes=MediaType.MULTIPART_FORM_DATA_VALUE)
 public ResponseEntity<MediaResponse> uploadCulture(
   @RequestPart("file") MultipartFile file,
   @RequestParam MediaUsageType usageType,
   @RequestParam(required=false) String altText,
   @RequestParam(required=false) String aggregateType,
   @RequestParam(required=false) String aggregateId,
   // Rights
   @RequestParam(required=false) String copyrightOwner,
   @RequestParam(required=false) String licenseType,
   @RequestParam(required=false) String usagePermission,
   @RequestParam(required=false) Boolean attributionRequired,
   // Consent
   @RequestParam(required=false) ConsentStatus consentStatus,
   @RequestParam(required=false) String consentRecordId,
   @RequestHeader(value="X-Correlation-Id",required=false) String correlationId,
   Authentication auth) throws IOException{
  policy.validateDeclaredSize(file.getContentType(),file.getSize());
  boolean isArtisan=auth.getAuthorities().stream().map(GrantedAuthority::getAuthority)
   .anyMatch(a->a.equals("ROLE_ARTISAN")||a.equals("ROLE_PARTNER")||a.equals("ROLE_ADMIN"));
  return withPayload(file,payload->created(service.uploadPayloadWithOutcome(
   auth.getName(),file.getOriginalFilename(),file.getContentType(),payload,
   altText,aggregateType,aggregateId,correlationId,
   usageType,isArtisan,copyrightOwner,licenseType,usagePermission,
   attributionRequired,consentStatus,consentRecordId)));}

 // ---- Metadata ----------------------------------------------------------------
 @Operation(summary="Get public media metadata")
 @GetMapping("/batch")
 public List<MediaResponse> batchMetadata(@RequestParam List<UUID> ids){
  if(ids.size()>50)throw new com.yeyamo_mobile.api.media_service.application.MediaException("MEDIA_BATCH_LIMIT","A maximum of 50 media identifiers is allowed");
  return ids.stream().filter(Objects::nonNull).distinct().map(id->MediaResponse.from(service.metadata(id))).toList();}

 @Operation(summary="Get public media metadata")
 @GetMapping("/{id}")
 public MediaResponse metadata(@PathVariable UUID id){
  return MediaResponse.from(service.metadata(id));}

 // ---- Content delivery --------------------------------------------------------
 @Operation(summary="Download original content (public for IMAGE/VIDEO/AUDIO)")
 @ApiResponse(responseCode="206",description="Partial content for a Range request")
 @ApiResponse(responseCode="302",description="Redirect to a short-lived object-store URL")
 @ApiResponse(responseCode="416",description="Requested range not satisfiable")
 @GetMapping("/{id}/content")
 public ResponseEntity<?> content(
   @PathVariable UUID id,
   @RequestParam(required=false) Long expires,
   @RequestParam(required=false) String sig,
   @RequestHeader(value=HttpHeaders.RANGE,required=false) String range){
  // DOCUMENT and CERTIFICATE require a valid signed URL
  var meta = service.metadata(id);
  if(meta.getType()==com.yeyamo_mobile.api.media_service.domain.model.MediaType.DOCUMENT
   ||meta.getType()==com.yeyamo_mobile.api.media_service.domain.model.MediaType.CERTIFICATE){
   if(expires==null||sig==null) throw new com.yeyamo_mobile.api.media_service.application.MediaException("SIGNED_URL_REQUIRED","A signed URL is required for this media type");
   // Same check protectedContent() performs, run before any response is chosen
   // so that a redirect can never bypass it.
   signedUrlService.validate(id,expires,sig);
   return stream(service.contentLocation(id,false),true,range);
  }
  return stream(service.contentLocation(id,false),false,range);}

 @Operation(summary="Download generated thumbnail")
 @GetMapping("/{id}/thumbnail")
 public ResponseEntity<?> thumbnail(@PathVariable UUID id,
   @RequestParam(required=false) Long expires,
   @RequestParam(required=false) String sig,
   @RequestHeader(value=HttpHeaders.RANGE,required=false) String range){
  var meta=service.metadata(id);
  boolean privateMedia=isPrivate(meta);
  if(privateMedia){
   if(expires==null||sig==null) throw new com.yeyamo_mobile.api.media_service.application.MediaException("SIGNED_URL_REQUIRED","A signed URL is required for this media type");
   signedUrlService.validate(id,expires,sig);
  }
  // C4 T1. Une miniature absente ou illisible rend 404 THUMBNAIL_NOT_READY.
  //
  // Avant, elle rendait 400 : soit THUMBNAIL_NOT_AVAILABLE (aucune cle), soit
  // LEGACY_LOCAL_STORAGE_UNAVAILABLE (une cle enregistree sans le marqueur du
  // magasin R2, donc relue comme un fichier local herite). Le mobile ne pouvait
  // pas distinguer ces 400 d'une requete fautive, et son `<Image>` ne retentait
  // jamais. 404 dit la verite : elle n'est pas prete.
  return service.thumbnailLocation(id)
    .map(location->stream(location,privateMedia,range))
    .orElseThrow(()->new com.yeyamo_mobile.api.media_service.application.MediaException(
      "THUMBNAIL_NOT_READY","Thumbnail is not ready yet"));}

 @Operation(summary="Generate a signed URL for protected media (DOCUMENT/CERTIFICATE)",
            security=@SecurityRequirement(name="bearerAuth"))
 @PostMapping("/{id}/signed-url")
 public Map<String,String> signedUrl(
   @PathVariable UUID id,
   @RequestParam(required=false) Long ttlMinutes,
   Authentication auth){
  var meta = service.metadata(id);
  // Only owner or admin may request a signed URL
  boolean admin=auth.getAuthorities().stream().map(GrantedAuthority::getAuthority)
   .anyMatch(a->a.equals("ROLE_ADMIN")||a.equals("ROLE_SUPER_ADMIN"));
  if(!admin&&!meta.getOwnerId().equals(auth.getName()))
   throw new com.yeyamo_mobile.api.media_service.application.MediaException("MEDIA_FORBIDDEN","Only the owner can create a signed URL");
  String url = signedUrlService.generate(id,"/api/v1/media",ttlMinutes);
  return Map.of("signedUrl",url);}

 // ---- Delete ------------------------------------------------------------------
 @Operation(summary="Delete owned media",security=@SecurityRequirement(name="bearerAuth"))
 @DeleteMapping("/{id}")@ResponseStatus(HttpStatus.NO_CONTENT)
 public void delete(
   @PathVariable UUID id,
   @RequestHeader(value="X-Correlation-Id",required=false) String correlationId,
   Authentication auth){
  boolean admin=auth.getAuthorities().stream().map(GrantedAuthority::getAuthority)
   .anyMatch(a->a.equals("ROLE_ADMIN")||a.equals("ROLE_SUPER_ADMIN"));
  service.delete(id,auth.getName(),admin,correlationId);}

 // ---- Helpers -----------------------------------------------------------------
 private boolean isPrivate(com.yeyamo_mobile.api.media_service.domain.model.MediaAsset media){
  return media.getType()==com.yeyamo_mobile.api.media_service.domain.model.MediaType.DOCUMENT
   ||media.getType()==com.yeyamo_mobile.api.media_service.domain.model.MediaType.CERTIFICATE;
 }
 /**
  * Delivers a stored object, choosing the cheapest correct transport.
  *
  * <p>Order of decision, after the caller has already run every access and
  * signature check:</p>
  * <ol>
  *   <li><b>302</b> to a presigned object-store URL when the store can sign one
  *       and redirects are enabled: the bytes never transit this service, and
  *       the store handles {@code Range} itself.</li>
  *   <li><b>200 / 206 / 416</b> from a repositionable resource (local disk).
  *       {@code Accept-Ranges: bytes} is advertised on every response of this
  *       branch so a player knows it may seek.</li>
  *   <li><b>200</b> full stream otherwise, which is the historical behaviour.</li>
  * </ol>
  *
  * <p>Only the <em>first</em> range of a multi-range request is honoured.
  * Multipart ranges would require a {@code multipart/byteranges} body, which no
  * YeYamo client asks for, and AVPlayer and every browser tested send a single
  * range. Serving the first range is a valid response to a range request and
  * keeps the implementation auditable.</p>
  *
  * <p><b>Why not {@code ResourceRegion}:</b> {@code ResourceRegionHttpMessageConverter}
  * only accepts a body whose <em>declared</em> generic type is {@code ResourceRegion}
  * (or a parameterized collection of it). This endpoint answers with four
  * different shapes — no body, a whole resource, a slice — so its declared type
  * cannot be {@code ResourceRegion}, and the converter then refuses to write,
  * raising {@code HttpMessageNotWritableException} (observed, 500). The slice is
  * therefore wrapped in {@link RangeResource}, which every
  * {@code ResourceHttpMessageConverter} can write, and the {@code Content-Range}
  * header is set here instead of by the converter.</p>
  */
 private ResponseEntity<?> stream(MediaApplicationService.ContentLocation location,boolean privateContent,String rangeHeader){
  CacheControl cache=privateContent?CacheControl.noStore():CacheControl.maxAge(Duration.ofDays(30)).cachePublic();
  MediaType mediaType=MediaType.parseMediaType(location.contentType());

  // 0. C3 M3.1. Une adresse PUBLIQUE et STABLE quand l'objet en a une.
  //
  // Prefere a l'adresse signee pour une raison mesuree : une adresse signee
  // expire au bout de `media.delivery.presigned-ttl` (dix minutes), et un lecteur
  // video qui rejoue la sienne apres l'expiration -- ce que fait tout lecteur
  // quand on revient sur une publication -- recoit un refus de R2. C'est le
  // « HTTP 401: Unauthorized » suivi d'un ecran noir que Daryl a mesure.
  //
  // Ne s'applique QU'au contenu public : `publicReadUrl` rend vide pour une cle
  // du seau prive, donc une piece d'identite ou un certificat garde son adresse
  // signee et sa duree de vie courte. Et rien ne change si
  // `R2_PUBLIC_BASE_URL` n'est pas renseignee.
  if(redirectEnabled&&!privateContent){
   Optional<URI> publicUrl=service.publicRead(location.storageKey());
   if(publicUrl.isPresent()){
    return ResponseEntity.status(HttpStatus.FOUND)
      .location(publicUrl.get())
      .cacheControl(cache)
      .build();
   }
  }

  // 1. Let the object store serve the bytes when it can sign a direct read.
  if(redirectEnabled){
   Optional<URI> presigned=service.presignedRead(location.storageKey(),presignedTtl,location.contentType());
   if(presigned.isPresent()){
    // Expire the cached redirect before the signature does, so a client never
    // replays a URL that R2 has started rejecting.
    long maxAge=Math.max(0L,presignedTtl.getSeconds()-60L);
    return ResponseEntity.status(HttpStatus.FOUND)
      .location(presigned.get())
      .cacheControl(CacheControl.maxAge(Duration.ofSeconds(maxAge)).cachePrivate())
      .build();
   }
  }

  // 2. Byte ranges, when the store exposes a repositionable resource.
  Optional<Resource> seekable=service.seekable(location.storageKey());
  if(seekable.isPresent()){
   Resource resource=seekable.get();
   long total;
   try{ total=resource.contentLength(); }
   catch(IOException unreadable){
    throw new com.yeyamo_mobile.api.media_service.application.MediaException("MEDIA_NOT_FOUND","Media not found");
   }

   List<HttpRange> ranges=List.of();
   if(rangeHeader!=null&&!rangeHeader.isBlank()){
    try{ ranges=HttpRange.parseRanges(rangeHeader); }
    catch(IllegalArgumentException malformed){
     // A malformed Range is answered with 416 rather than the full body.
     // Spring MVC would do this anyway: when the body is a Resource, the status
     // is 200 and a Range header is present, AbstractMessageConverterMethodProcessor
     // parses the header itself and rewrites the response to 416. Deciding it
     // here keeps the behaviour explicit instead of depending on that override.
     return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
       .header(HttpHeaders.ACCEPT_RANGES,"bytes")
       .header(HttpHeaders.CONTENT_RANGE,"bytes */"+total)
       .build();
    }
   }

   if(ranges.isEmpty()){
    return ResponseEntity.ok()
      .contentType(mediaType)
      .contentLength(total)
      .cacheControl(cache)
      .header(HttpHeaders.ACCEPT_RANGES,"bytes")
      .body(resource);
   }

   HttpRange range=ranges.get(0);
   // HttpRange already applies the two clamping rules of RFC 9110 §14.1.2:
   // an absent or out-of-bounds last-byte-pos becomes total-1, and a suffix
   // range "bytes=-N" starts at total-N. A first-byte-pos greater than
   // last-byte-pos is rejected earlier, by parseRanges.
   long start=range.getRangeStart(total);
   long end=range.getRangeEnd(total);
   if(start>=total||start>end){
    return ResponseEntity.status(HttpStatus.REQUESTED_RANGE_NOT_SATISFIABLE)
      .header(HttpHeaders.ACCEPT_RANGES,"bytes")
      .header(HttpHeaders.CONTENT_RANGE,"bytes */"+total)
      .build();
   }
   // The requested range is served in full. It must not be shortened: AVPlayer
   // asks for "bytes=0-1" to learn the length, then requests the whole file in
   // a single range, and rejects a truncated answer with
   // CoreMediaErrorDomain -12939 "content range mismatch". Memory stays bounded
   // because RangeResource streams instead of buffering.
   long sliceLength=end-start+1;
   return ResponseEntity.status(HttpStatus.PARTIAL_CONTENT)
     .contentType(mediaType)
     .contentLength(sliceLength)
     .cacheControl(cache)
     .header(HttpHeaders.ACCEPT_RANGES,"bytes")
     .header(HttpHeaders.CONTENT_RANGE,"bytes "+start+"-"+end+"/"+total)
     .body(new RangeResource(resource,start,sliceLength));
  }

  // 3. Neither ranges nor redirect available: historical full stream.
  log.warn("media_delivery_full_stream_fallback key_present=true reason=store_offers_neither_range_nor_presigned_url");
  ObjectStoragePort.StoredObject o=service.openForDelivery(location.storageKey(),location.contentType());
  return ResponseEntity.ok()
    .contentType(mediaType)
    .contentLength(o.length())
    .cacheControl(cache)
    .body(new InputStreamResource(o.content()));}

 /**
  * A bounded window over another resource, streamed rather than buffered.
  *
  * <p>This is what makes serving a full-file range safe. Holding the slice in a
  * byte array would allocate the whole range per concurrent request — up to
  * 6,4 MiB for one of the test videos, and far more for a 100 MiB upload, which
  * a handful of simultaneous viewers would turn into hundreds of megabytes
  * inside a 512 MiB container. Skipping to {@code start} and bounding the reads
  * keeps the footprint to the copy buffer the message converter owns
  * ({@code StreamUtils.BUFFER_SIZE}, 8 KiB — well under the 64 KiB ceiling this
  * endpoint is required to respect), whatever the size of the range.</p>
  */
 private static final class RangeResource extends org.springframework.core.io.AbstractResource{
  private final Resource delegate; private final long start; private final long length;
  private RangeResource(Resource delegate,long start,long length){this.delegate=delegate;this.start=start;this.length=length;}
  @Override public String getDescription(){return "byte range of "+delegate.getDescription();}
  @Override public long contentLength(){return length;}
  @Override public boolean exists(){return delegate.exists();}
  @Override public java.io.InputStream getInputStream() throws IOException{
   java.io.InputStream source=delegate.getInputStream();
   try{
    source.skipNBytes(start);
   }catch(IOException|RuntimeException failure){
    source.close();
    throw failure;
   }
   return new BoundedInputStream(source,length);
  }
 }

 /** Reads at most {@code remaining} bytes from the wrapped stream. */
 private static final class BoundedInputStream extends java.io.FilterInputStream{
  private long remaining;
  private BoundedInputStream(java.io.InputStream in,long limit){super(in);remaining=limit;}
  @Override public int read() throws IOException{
   if(remaining<=0)return -1;
   int value=super.read();
   if(value>=0)remaining--;
   return value;
  }
  @Override public int read(byte[] buffer,int offset,int requested) throws IOException{
   if(remaining<=0)return -1;
   int read=super.read(buffer,offset,(int)Math.min(requested,remaining));
   if(read>0)remaining-=read;
   return read;
  }
  @Override public int available() throws IOException{return (int)Math.min(super.available(),remaining);}
 }
}
