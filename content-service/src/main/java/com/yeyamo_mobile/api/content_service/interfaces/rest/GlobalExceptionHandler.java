package com.yeyamo_mobile.api.content_service.interfaces.rest;
import java.time.Instant;import java.util.Map;import org.springframework.http.*;import org.springframework.web.bind.MethodArgumentNotValidException;import org.springframework.web.bind.MissingRequestHeaderException;import org.springframework.web.bind.MissingServletRequestParameterException;import org.springframework.web.bind.annotation.*;import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import com.yeyamo_mobile.api.content_service.application.ContentException;import jakarta.validation.ConstraintViolationException;
@RestControllerAdvice
public class GlobalExceptionHandler{
 @ExceptionHandler(ContentException.class)ResponseEntity<Map<String,Object>> content(ContentException e){HttpStatus s=e.getCode().endsWith("NOT_FOUND")?HttpStatus.NOT_FOUND:e.getCode().endsWith("FORBIDDEN")?HttpStatus.FORBIDDEN:e.getCode().endsWith("TARGET_INVALID")?HttpStatus.UNPROCESSABLE_ENTITY:HttpStatus.BAD_REQUEST;return body(s,e.getCode(),e.getMessage());}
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
 private ResponseEntity<Map<String,Object>> body(HttpStatus s,String c,String m){return ResponseEntity.status(s).body(Map.of("code",c,"message",m,"timestamp",Instant.now().toString()));}
}
