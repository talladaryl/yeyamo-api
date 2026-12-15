package com.yeyamo_mobile.api.notification_service.infrastructure.web;
import java.time.Instant;import java.util.*;import org.springframework.http.*;import org.springframework.web.bind.MethodArgumentNotValidException;import org.springframework.web.bind.annotation.*;
/**
 * Les erreurs de notification-service, rendues avec leur vrai statut.
 *
 * <p>C6b-2 X4.1. Les trois methodes declaraient un parametre
 * {@code @RequestHeader("X-Correlation-Id") String}. Spring 7 ne sait pas
 * resoudre un argument de requete sur une methode {@code @ExceptionHandler} :
 * le gestionnaire echouait lui-meme (« Could not resolve parameter [1] ... No
 * suitable resolver »), et TOUT 400, 404 et 409 de ce service ressortait en
 * 500. C'est le meme defaut que celui corrige en C7 E3 sur discovery-service.</p>
 *
 * <p>L'identifiant de correlation vient desormais du MDC, ou
 * {@code SecurityHardeningFilter} le place pour toute la duree de la requete.
 * Le corps de la reponse est inchange, champ pour champ et dans le meme ordre --
 * {@code correlationId} y figure toujours, nul compris.</p>
 */
@RestControllerAdvice public class ApiExceptionHandler {
 @ExceptionHandler({IllegalArgumentException.class,MethodArgumentNotValidException.class})
 ResponseEntity<Map<String,Object>> bad(Exception e){return response(400,"VALIDATION_ERROR",e.getMessage());}
 @ExceptionHandler(NoSuchElementException.class)
 ResponseEntity<Map<String,Object>> missing(Exception e){return response(404,"RESOURCE_NOT_FOUND",e.getMessage());}
 @ExceptionHandler(IllegalStateException.class)
 ResponseEntity<Map<String,Object>> conflict(Exception e){return response(409,"INVALID_STATE",e.getMessage());}
 /** L'identifiant pose par le filtre de durcissement, ou {@code null} hors requete filtree. */
 private static String correlationId(){return org.slf4j.MDC.get("correlationId");}
 private ResponseEntity<Map<String,Object>> response(int status,String code,String message){Map<String,Object>body=new LinkedHashMap<>();body.put("timestamp",Instant.now());body.put("status",status);body.put("code",code);body.put("message",Objects.toString(message,code));body.put("correlationId",correlationId());body.put("errors",List.of());return ResponseEntity.status(status).body(body);}
}
