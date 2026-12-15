package com.yeyamo_mobile.api.discovery_service.infrastructure.maps;

import java.net.URI;
import java.time.Duration;
import java.util.Map;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import tools.jackson.databind.JsonNode;

/**
 * L'unique client HTTP vers les API de Google, partage par tous les adaptateurs
 * du service (cartes, lieux, itineraires).
 *
 * <p>C7 E3/E4. Trois defauts tenaient ensemble :</p>
 * <ul>
 *   <li>chaque adaptateur fabriquait son propre {@code RestClient}, avec 5 s de
 *       connexion et 10 s de lecture, et <strong>reessayait trois fois</strong> :
 *       une requete refusee par Google prenait donc jusqu'a 30 s, et la
 *       passerelle coupait a 18 s ({@code UPSTREAM_READ_TIMEOUT}) ;</li>
 *   <li>le corps etait desserialise vers {@code com.fasterxml.jackson.databind.JsonNode}
 *       (Jackson 2) alors que Spring Boot 4 configure le convertisseur de
 *       Jackson 3 ({@code tools.jackson}) : la reponse valide la plus simple
 *       levait {@code InvalidDefinitionException} et sortait en 500 ;</li>
 *   <li>chaque adaptateur traduisait les erreurs a sa facon.</li>
 * </ul>
 *
 * <p>Un seul client, 2 s de connexion, 5 s de lecture, aucun reessai, et une
 * seule traduction des erreurs. Le journal ne porte que le statut HTTP : jamais
 * la cle, jamais l'URL, jamais une coordonnee ni un texte saisi.</p>
 */
@Component
public class GoogleApiClient {
    private static final Logger log = LoggerFactory.getLogger(GoogleApiClient.class);

    /** Le message rendu a l'application pour toute indisponibilite du fournisseur. */
    static final String UNAVAILABLE_MESSAGE = "Service cartographique momentanément indisponible";

    private final RestClient client;

    public GoogleApiClient(@Value("${google.http.connect-timeout-ms:2000}") int connectTimeoutMs,
            @Value("${google.http.read-timeout-ms:5000}") int readTimeoutMs) {
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(Math.max(200, connectTimeoutMs)));
        factory.setReadTimeout(Duration.ofMillis(Math.max(500, readTimeoutMs)));
        this.client = RestClient.builder().requestFactory(factory).build();
    }

    /** Un GET, dont la reponse est lue en JSON. */
    public JsonNode get(URI uri, Map<String, String> headers) {
        return execute(() -> client.get().uri(uri)
                .headers(target -> headers.forEach(target::set))
                .retrieve().body(JsonNode.class));
    }

    /** Un POST JSON, dont la reponse est lue en JSON. */
    public JsonNode post(URI uri, Map<String, String> headers, Object body) {
        return execute(() -> client.post().uri(uri)
                .contentType(MediaType.APPLICATION_JSON)
                .headers(target -> headers.forEach(target::set))
                .body(body)
                .retrieve().body(JsonNode.class));
    }

    /**
     * Toute panne du fournisseur devient un 503 nomme, jamais un 500.
     *
     * <p>Aucun reessai : Google refuse pour une raison qui ne change pas d'une
     * seconde a l'autre -- cle non autorisee, facturation fermee, quota depasse --
     * et reessayer ne fait qu'allonger l'attente jusqu'au delai de la
     * passerelle.</p>
     */
    private JsonNode execute(Supplier<JsonNode> call) {
        try {
            return call.get();
        } catch (RestClientResponseException failure) {
            throw unavailable(failure.getStatusCode());
        } catch (RestClientException failure) {
            // Delai depasse, DNS, connexion refusee : la cause exacte n'apprend
            // rien a l'appelant, et son message peut contenir l'URL.
            log.warn("event=MAPS_PROVIDER_TRANSPORT_FAILED type={}", failure.getClass().getSimpleName());
            return fail();
        }
    }

    private JsonNode fail() {
        throw new ExternalMapsException("MAPS_UNAVAILABLE", UNAVAILABLE_MESSAGE, HttpStatus.SERVICE_UNAVAILABLE);
    }

    private ExternalMapsException unavailable(HttpStatusCode status) {
        // 401/403 : cle non autorisee ou facturation fermee. 429 : quota.
        // 5xx : panne chez Google. Un 4xx de requete reste un defaut de notre
        // cote, mais il n'est pas davantage actionnable par l'application.
        log.warn("event=MAPS_PROVIDER_REFUSED httpStatus={}", status.value());
        return new ExternalMapsException("MAPS_UNAVAILABLE", UNAVAILABLE_MESSAGE, HttpStatus.SERVICE_UNAVAILABLE);
    }

    /**
     * Traduit le champ {@code status} d'une reponse Geocoding, ou {@code error.status}
     * d'une reponse Places/Routes.
     *
     * @return l'exception a lever, ou {@code null} quand la reponse est exploitable.
     */
    public ExternalMapsException refusalOf(String googleStatus) {
        if (googleStatus == null || googleStatus.isBlank() || "OK".equals(googleStatus)) return null;
        if ("ZERO_RESULTS".equals(googleStatus)) {
            return new ExternalMapsException("ADDRESS_NOT_FOUND", "Adresse introuvable", HttpStatus.NOT_FOUND);
        }
        if ("INVALID_REQUEST".equals(googleStatus)) {
            return new ExternalMapsException("INVALID_REQUEST", "Requête cartographique invalide",
                    HttpStatus.BAD_REQUEST);
        }
        // REQUEST_DENIED, PERMISSION_DENIED, OVER_QUERY_LIMIT, UNKNOWN_ERROR…
        log.warn("event=MAPS_PROVIDER_REFUSED googleStatus={}", googleStatus);
        return new ExternalMapsException("MAPS_UNAVAILABLE", UNAVAILABLE_MESSAGE, HttpStatus.SERVICE_UNAVAILABLE);
    }
}
