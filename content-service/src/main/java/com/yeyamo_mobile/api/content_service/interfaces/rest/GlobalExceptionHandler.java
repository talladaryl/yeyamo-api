package com.yeyamo_mobile.api.content_service.interfaces.rest;
import java.time.Instant;import java.util.Map;import org.springframework.http.*;import org.springframework.web.bind.MethodArgumentNotValidException;import org.springframework.web.bind.MissingRequestHeaderException;import org.springframework.web.bind.MissingServletRequestParameterException;import org.springframework.web.bind.annotation.*;import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import com.yeyamo_mobile.api.content_service.application.ContentException;import jakarta.validation.ConstraintViolationException;
@RestControllerAdvice
public class GlobalExceptionHandler{
 /**
  * C5 K1.3. `PARTNER_NOT_APPROVED` est nomme explicitement.
  *
  * <p>Le reste de ce mapping se decide sur le SUFFIXE du code, et
  * `PARTNER_NOT_APPROVED` se termine par « APPROVED » : il tombait donc en 400,
  * alors qu'un refus de droit est un 403. Un cas nomme plutot qu'un suffixe de
  * plus : la regle par suffixe est deja assez implicite.</p>
  *
  * <p>C6c P3. `PIN_LIMIT_REACHED` est nomme pour la meme raison : trois
  * epingles deja posees, c'est l'etat courant qui refuse l'operation, donc 409.</p>
  *
  * <p>CP 3.3. Le suffixe `UNAVAILABLE` rend 503, comme le gestionnaire de
  * `RestClientException` plus bas : un service en aval indisponible n'est pas une
  * requete invalide, et le client doit savoir que reessayer a un sens.</p>
  */
 @ExceptionHandler(ContentException.class)ResponseEntity<Map<String,Object>> content(ContentException e){HttpStatus s="PARTNER_NOT_APPROVED".equals(e.getCode())?HttpStatus.FORBIDDEN:"MEDIA_NOT_OWNED".equals(e.getCode())?HttpStatus.FORBIDDEN:"PIN_LIMIT_REACHED".equals(e.getCode())?HttpStatus.CONFLICT:e.getCode().endsWith("NOT_FOUND")?HttpStatus.NOT_FOUND:e.getCode().endsWith("FORBIDDEN")?HttpStatus.FORBIDDEN:e.getCode().endsWith("TARGET_INVALID")?HttpStatus.UNPROCESSABLE_ENTITY:e.getCode().endsWith("UNAVAILABLE")?HttpStatus.SERVICE_UNAVAILABLE:HttpStatus.BAD_REQUEST;return body(s,e.getCode(),e.getMessage());}
 @ExceptionHandler({IllegalArgumentException.class,IllegalStateException.class})ResponseEntity<Map<String,Object>> domain(RuntimeException e){return body(HttpStatus.BAD_REQUEST,"INVALID_POST_OPERATION",e.getMessage());}
 @ExceptionHandler({MethodArgumentNotValidException.class,ConstraintViolationException.class})ResponseEntity<Map<String,Object>> validation(Exception e){return body(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR","Request validation failed");}
 /**
  * Les 400 de liaison de requete, avec un code explicite (C1 S3).
  *
  * <p>Sans ces deux gestionnaires, un parametre au mauvais format ou un en-tete
  * requis absent tombait sur la gestion par defaut de Spring Boot. Avec
  * {@code spring.mvc.problemdetails.enabled=true}, celle-ci renvoie un corps
  * RFC 7807 dont le seul libelle est {@code "title": "Bad Request"} : aucun code,
  * donc rien que le mobile puisse traduire. Les codes {@code INVALID_PARAMETER} et
  * {@code MISSING_HEADER} sont ceux que ads-delivery-service et commerce-service
  * emettent deja pour les memes causes.</p>
  *
  * <p>Le nom du parametre ou de l'en-tete est rendu, jamais sa valeur : une valeur
  * de requete peut porter une donnee personnelle.</p>
  */
 @ExceptionHandler({MissingServletRequestParameterException.class,MethodArgumentTypeMismatchException.class})ResponseEntity<Map<String,Object>> parameter(Exception e){String name=e instanceof MissingServletRequestParameterException m?m.getParameterName():((MethodArgumentTypeMismatchException)e).getName();return body(HttpStatus.BAD_REQUEST,"INVALID_PARAMETER","Invalid request parameter: "+name);}
 @ExceptionHandler(MissingRequestHeaderException.class)ResponseEntity<Map<String,Object>> header(MissingRequestHeaderException e){return body(HttpStatus.BAD_REQUEST,"MISSING_HEADER","Missing request header: "+e.getHeaderName());}
 /**
  * Un corps de requete illisible : JSON malforme, ou valeur hors enumeration.
  *
  * <p>C6c L2. Un {@code referenceType} inconnu -- « BANANE » -- tombait sur la
  * gestion par defaut de Spring Boot, dont le corps RFC 7807 ne porte que
  * {@code "title": "Bad Request"} : le statut etait bon, mais le mobile n'avait
  * aucun code a traduire. {@code INVALID_REQUEST_BODY} le nomme.</p>
  *
  * <p>Aucune valeur du corps n'est rendue, seulement le fait qu'il est invalide :
  * un corps de publication porte une legende, donc du texte de la personne.</p>
  */
 @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
 ResponseEntity<Map<String,Object>> unreadable(org.springframework.http.converter.HttpMessageNotReadableException e){
  LOG.warn("event=CONTENT_REQUEST_BODY_UNREADABLE");
  return body(HttpStatus.BAD_REQUEST,"INVALID_REQUEST_BODY","Request body is invalid or contains an unsupported value");}
 /**
  * Un service en aval injoignable ou trop lent (C3 M5).
  *
  * <p>Sortait en {@code 500} nu, dont le corps RFC 7807 ne porte que
  * {@code "title": "Internal Server Error"} : le mobile n'avait que « Une erreur
  * est survenue » a montrer, et rien ne disait que reessayer avait un sens.</p>
  *
  * <p>Ce n'est pas un masquage. Le statut reste un echec, la cause est journalisee
  * en entier cote serveur, et {@code UPSTREAM_UNAVAILABLE} la nomme. Quand elle
  * vient d'un delai depasse, la cause reelle est la charge de la machine -- traitee
  * en C3 I0 -- et ce code-ci ne fait que la rendre lisible au client.</p>
  */
 @ExceptionHandler(org.springframework.web.client.RestClientException.class)
 ResponseEntity<Map<String,Object>> upstream(org.springframework.web.client.RestClientException e){
  LOG.warn("event=CONTENT_UPSTREAM_UNAVAILABLE cause={}",e.getMessage());
  return body(HttpStatus.SERVICE_UNAVAILABLE,"UPSTREAM_UNAVAILABLE","Un service nécessaire est momentanément indisponible");}
 private static final org.slf4j.Logger LOG=org.slf4j.LoggerFactory.getLogger(GlobalExceptionHandler.class);
 private ResponseEntity<Map<String,Object>> body(HttpStatus s,String c,String m){return ResponseEntity.status(s).body(Map.of("code",c,"message",m,"timestamp",Instant.now().toString()));}
}
