package com.yeyamo_mobile.api.media_service.interfaces.rest;
import java.time.Instant;import java.util.Map;import org.slf4j.Logger;import org.slf4j.LoggerFactory;import org.springframework.http.*;import org.springframework.web.HttpMediaTypeNotSupportedException;import org.springframework.web.bind.annotation.*;import org.springframework.web.multipart.MaxUploadSizeExceededException;
import com.yeyamo_mobile.api.media_service.application.MediaException;
@RestControllerAdvice
public class GlobalExceptionHandler{
 private static final Logger log=LoggerFactory.getLogger(GlobalExceptionHandler.class);
 @ExceptionHandler(MediaException.class)ResponseEntity<Map<String,Object>> media(MediaException e){
  HttpStatus s=switch(e.getCode()){
   case "MEDIA_NOT_FOUND",
   // C4 T1. Une miniature pas encore fabriquee, ou enregistree dans un magasin
   // qui n'est plus actif : elle n'existe pas pour le client. 404, et non 400 --
   // un 400 accuse la requete, qui est pourtant correcte.
        "THUMBNAIL_NOT_READY",
        "THUMBNAIL_NOT_AVAILABLE" -> HttpStatus.NOT_FOUND;
   // C4 T1. Le magasin herite est indisponible : c'est une panne de
   // configuration du service, pas une faute du client.
   case "LEGACY_LOCAL_STORAGE_UNAVAILABLE" -> HttpStatus.SERVICE_UNAVAILABLE;
   case "MEDIA_FORBIDDEN"        -> HttpStatus.FORBIDDEN;
   case "MEDIA_DUPLICATE",
        "MEDIA_DUPLICATE_VISIBILITY_MISMATCH" -> HttpStatus.CONFLICT;
   case "QUOTA_EXCEEDED"         -> HttpStatus.TOO_MANY_REQUESTS;
   case "STORAGE_UNAVAILABLE"    -> HttpStatus.SERVICE_UNAVAILABLE;
   case "SIGNED_URL_EXPIRED",
        "SIGNED_URL_INVALID",
        "SIGNED_URL_REQUIRED"    -> HttpStatus.UNAUTHORIZED;
   // G1. Un refus de la garde video est un 422, pas un 400.
   //
   // La requete est bien formee -- le fichier est un vrai media, la route et le
   // type de contenu sont corrects : ce qui est refuse, c'est le CONTENU. C'est
   // la meme famille que USAGE_TYPE_MISMATCH juste en dessous. Avant, les deux
   // codes tombaient dans le `default` et sortaient en 400, ce qui accusait la
   // requete. Ils ne sont jamais sortis en 500 : MediaException est bien
   // attrapee ici, et la recette ne montre pas de 500 sur ce chemin.
   case "EVENT_VIDEO_TOO_LONG",
        "EVENT_VIDEO_CODEC_UNSUPPORTED",
        "USAGE_TYPE_MISMATCH",
        "UNSUPPORTED_DOCUMENT_TYPE" -> HttpStatus.UNPROCESSABLE_ENTITY;
   default                       -> HttpStatus.BAD_REQUEST;
  };
  return body(s,e.getCode(),e.getMessage(),e.getDetails());}
 @ExceptionHandler(MaxUploadSizeExceededException.class)ResponseEntity<Map<String,Object>> size(MaxUploadSizeExceededException e){return body(HttpStatus.PAYLOAD_TOO_LARGE,"MEDIA_TOO_LARGE","Uploaded media is too large");}
 @ExceptionHandler(HttpMediaTypeNotSupportedException.class)ResponseEntity<Map<String,Object>> unsupportedMediaType(HttpMediaTypeNotSupportedException e){
  // Deliberately log only the rejected protocol header: never the bytes, file
  // name, body or bearer token of an upload request.
  log.warn("Rejected media upload with unsupported Content-Type={}", e.getContentType());
  return body(HttpStatus.UNSUPPORTED_MEDIA_TYPE,"UNSUPPORTED_MEDIA_TYPE","This endpoint accepts multipart/form-data uploads");}
 private ResponseEntity<Map<String,Object>> body(HttpStatus s,String c,String m){return body(s,c,m,Map.of());}
 /**
  * Keeps the historical three-field shape and adds the exception's own details
  * on top. {@code code}, {@code message} and {@code timestamp} are written last
  * so a detail can never overwrite them.
  */
 private ResponseEntity<Map<String,Object>> body(HttpStatus s,String c,String m,Map<String,Object> details){
  java.util.Map<String,Object> payload=new java.util.LinkedHashMap<>();
  if(details!=null)payload.putAll(details);
  payload.put("code",c);payload.put("message",m);payload.put("timestamp",Instant.now().toString());
  return ResponseEntity.status(s).body(payload);}
}
