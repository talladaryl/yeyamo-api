package com.yeyamo_mobile.api.catalog_service.interfaces.rest;
import java.time.Instant;
import java.util.Map;
import org.springframework.http.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import com.yeyamo_mobile.api.catalog_service.application.CatalogException;
import jakarta.validation.ConstraintViolationException;
@RestControllerAdvice
public class GlobalExceptionHandler {
    @ExceptionHandler(CatalogException.class) ResponseEntity<Map<String,Object>> catalog(CatalogException ex){
        /*
         * AP 1.2. `MEDIA_NOT_OWNED` doit repondre 403, et non 400.
         *
         * <p>La regle par suffixe aurait rendu 400 : un refus de propriete n'est
         * pas une requete mal formee, et l'application distingue les deux.
         * `MEDIA_SERVICE_UNAVAILABLE` repond 503 pour la meme raison -- ce n'est
         * pas la faute de l'appelant.</p>
         */
        HttpStatus status="MEDIA_NOT_OWNED".equals(ex.getCode())?HttpStatus.FORBIDDEN:
                ex.getCode().endsWith("UNAVAILABLE")?HttpStatus.SERVICE_UNAVAILABLE:
                ex.getCode().endsWith("NOT_FOUND")?HttpStatus.NOT_FOUND:
                ex.getCode().endsWith("EXISTS")?HttpStatus.CONFLICT:HttpStatus.BAD_REQUEST;
        return body(status,ex.getCode(),ex.getMessage());
    }
    /**
     * CP 6.3. Un refus d'autorisation, rendu en 403 et non en 500.
     *
     * <p>{@code ArtworkService.requireOwner} leve une {@code SecurityException}
     * quand l'artisan vise n'appartient pas a l'appelant. Aucun gestionnaire ne
     * la rattrapait : elle sortait en 500 nu, dont le corps RFC 7807 ne porte que
     * {@code "title": "Internal Server Error"}. L'application n'avait donc aucun
     * code a traduire et affichait « Impossible de publier l'oeuvre », sans
     * jamais dire que c'etait un probleme de droits.</p>
     */
    @ExceptionHandler(com.yeyamo_mobile.api.catalog_service.infrastructure.client.PartnerAuthorizationUnavailableException.class)
    ResponseEntity<Map<String,Object>> authorizationUnavailable(SecurityException ex){
        return body(HttpStatus.SERVICE_UNAVAILABLE,"UPSTREAM_UNAVAILABLE",
                "Un service necessaire est momentanement indisponible");}

    @ExceptionHandler(SecurityException.class)
    ResponseEntity<Map<String,Object>> forbidden(SecurityException ex){
        return body(HttpStatus.FORBIDDEN,"ARTWORK_PARTNER_FORBIDDEN",
                "Cet artisan n'est pas rattache a votre compte partenaire");}

    @ExceptionHandler({IllegalArgumentException.class,IllegalStateException.class})
    ResponseEntity<Map<String,Object>> domain(RuntimeException ex){return body(HttpStatus.BAD_REQUEST,"INVALID_CATALOG_OPERATION",ex.getMessage());}
    @ExceptionHandler(MethodArgumentNotValidException.class)
    ResponseEntity<Map<String,Object>> validation(MethodArgumentNotValidException ex){return body(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR","Request validation failed");}
    @ExceptionHandler(ConstraintViolationException.class)
    ResponseEntity<Map<String,Object>> constraint(ConstraintViolationException ex){return body(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR","Request validation failed");}
    private ResponseEntity<Map<String,Object>> body(HttpStatus s,String c,String m){
        return ResponseEntity.status(s).body(Map.of("code",c,"message",m,"timestamp",Instant.now().toString()));}
}
