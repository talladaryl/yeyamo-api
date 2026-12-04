package com.yeyamo_mobile.api.recommendation_service.infrastructure.web;import java.time.Instant;import java.util.Map;import org.springframework.http.*;import org.springframework.web.bind.annotation.*;import com.yeyamo_mobile.api.recommendation_service.application.adventure.AdventurePlanException;import org.springframework.dao.DataAccessException;import org.slf4j.*;
/**
 * C3 I0.3. Une panne de base sortait en 500 nu, sans code, et le mobile n'avait
 * que « Une erreur est survenue » a montrer. Elle sort maintenant en 503 nomme.
 *
 * <p>Ce n'est pas un masquage : le statut reste un echec, la cause est journalisee
 * en entier cote serveur, et le code `RECOMMENDATIONS_UNAVAILABLE` dit exactement
 * de quoi il s'agit. Ce qui change, c'est que le client sait qu'il peut reessayer.
 * « Rien a recommander » n'emprunte pas ce chemin -- une liste vide est un succes,
 * et `RecommendationQueryService.generate` rend alors 200 avec `items` vide.</p>
 */
@RestControllerAdvice public class ApiExceptionHandler{private static final Logger log=LoggerFactory.getLogger(ApiExceptionHandler.class);@ExceptionHandler(DataAccessException.class)ResponseEntity<Map<String,Object>>unavailable(DataAccessException e){log.error("recommendation_data_access_failure",e);return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(Map.of("timestamp",Instant.now(),"status",503,"code","RECOMMENDATIONS_UNAVAILABLE","message","Recommendations are temporarily unavailable"));}@ExceptionHandler(IllegalArgumentException.class)ResponseEntity<Map<String,Object>>bad(IllegalArgumentException e){return ResponseEntity.badRequest().body(Map.of("timestamp",Instant.now(),"status",400,"code","INVALID_REQUEST","message",e.getMessage()));}@ExceptionHandler(AdventurePlanException.class)ResponseEntity<Map<String,Object>>adventure(AdventurePlanException e){return ResponseEntity.status(e.getStatus()).body(Map.of("timestamp",Instant.now(),"status",e.getStatus().value(),"code",e.getCode(),"message",e.getMessage()));}}
