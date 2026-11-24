package com.yeyamo_mobile.api.payment_service.infrastructure.aggregator;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import java.math.RoundingMode;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.payment_service.domain.PaymentException;

@Component
public class HrSkillsPayClient {

    private static final Logger log = LoggerFactory.getLogger(HrSkillsPayClient.class);
    /**
     * Delai de lecture de l'initiation : 15 s.
     *
     * <p>L'initiation declenche une demande chez l'operateur, qui peut etre
     * lente. Elle part d'un consommateur Kafka, hors de toute requete HTTP
     * entrante : aucun TimeLimiter de passerelle ne la contraint.</p>
     */
    private static final Duration INITIATE_TIMEOUT = Duration.ofSeconds(15);

    /** Delai de lecture du statut : 10 s. Une simple lecture. */
    private static final Duration STATUS_TIMEOUT = Duration.ofSeconds(10);

    /** Au plus une alerte KYC par heure : l'anomalie est de configuration. */
    private static final Duration KYC_ALERT_INTERVAL = Duration.ofHours(1);

    /** Horodatage de la derniere alerte KYC, pour n'en emettre qu'une par heure. */
    private final AtomicReference<Instant> lastKycAlertAt = new AtomicReference<>();

    private final WebClient webClient;
    private final HrSkillsPayTokenManager tokenManager;
    private final HrSkillsPayProperties properties;
    private final ObjectMapper objectMapper;

    @Autowired
    public HrSkillsPayClient(
            @Autowired(required = false) WebClient.Builder webClientBuilder,
            HrSkillsPayTokenManager tokenManager,
            HrSkillsPayProperties properties,
            ObjectMapper objectMapper) {
        this.webClient = webClientBuilder != null ? webClientBuilder.build() : WebClient.builder().build();
        this.tokenManager = tokenManager;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public HrSkillsPayClient(
            WebClient webClient,
            HrSkillsPayTokenManager tokenManager,
            HrSkillsPayProperties properties,
            ObjectMapper objectMapper) {
        this.webClient = webClient;
        this.tokenManager = tokenManager;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public CashInResponse initiateCashIn(CashInRequest request) {
        // Valide la présence des champs obligatoires HR-Skills Pay
        request.validateContract();

        String transactionToken = tokenManager.getTransactionToken();

        String base = properties.getBaseUrl();
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        // Attention : URL avec /api/v1 pour les endpoints métier (distincte de /v1/auth/transaction-token)
        String url = base + "/api/v1/payin/mobile-money";

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("operator", request.operator());
        body.put("country", request.country());
        body.put("phone_number", request.phoneNumber());
        // Montant entier sans décimales selon la spécification HR-Skills Pay
        body.put("amount", request.amount().setScale(0, RoundingMode.HALF_UP).longValue());
        body.put("currency", request.currency());

        log.info("Initiating Cash-In on {} for country={}, operator={}, amount={} {}, idempotencyKey={}",
                url, request.country(), request.operator(), request.amount(), request.currency(), request.idempotencyKey());

        try {
            String responseBody = webClient.post()
                    .uri(url)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.getKeyA())
                    .header("X-Transaction-Token", transactionToken)
                    .header("Idempotency-Key", request.idempotencyKey())
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(body)
                    .retrieve()
                    .bodyToMono(String.class)
                    .timeout(INITIATE_TIMEOUT)
                    .block();

            if (responseBody == null || responseBody.isBlank()) {
                throw new PaymentException("AGGREGATOR_EMPTY_RESPONSE", "Empty response from HR-Skills Pay cash-in endpoint");
            }

            JsonNode root = objectMapper.readTree(responseBody);
            String reference = text(root, "reference");
            String transactionId = text(root, "transaction_id");
            if (transactionId == null) {
                transactionId = text(root, "transactionId");
            }
            String status = text(root, "status");
            if (status == null) {
                status = "PENDING";
            }

            log.info("Cash-In initiated successfully: reference={}, transactionId={}, status={}",
                    reference, transactionId, status);

            return new CashInResponse(reference, transactionId, status);
        } catch (WebClientResponseException ex) {
            String errorBody = ex.getResponseBodyAsString();
            log.warn("HR-Skills Pay cash-in HTTP error status={}", ex.getStatusCode());
            throw mapAggregatorError(ex.getStatusCode().value(), errorBody);
        } catch (PaymentException pe) {
            throw pe;
        } catch (Exception ex) {
            log.error("HR-Skills Pay cash-in execution error: {}", ex.getMessage());
            throw new PaymentException("PAYMENT_GATEWAY_ERROR", "Cash-In initiation failed: " + ex.getMessage());
        }
    }

    /**
     * Relit le statut d'un paiement aupres de l'agregateur.
     *
     * <p>{@code GET {base}/v1/payments/{reference}}, avec la cle publique en
     * {@code Authorization} et le jeton de transaction en en-tete.</p>
     *
     * <p><strong>Lecture defensive.</strong> La forme de cette reponse n'est
     * pas decrite par la documentation : les champs sont donc cherches dans
     * l'objet {@code data} s'il existe, sinon a la racine — comme la reponse
     * d'initiation, qui est documentee sous la forme
     * {@code {"success": true, "data": {...}}}. Un {@code status} absent ou
     * hors des cinq valeurs connues donne {@code UNKNOWN}, qui ne change
     * aucun etat.</p>
     *
     * <p><strong>Ne leve jamais.</strong> Une lecture de statut qui echoue ne
     * doit pas interrompre un balayage de reconciliation ni faire echouer un
     * webhook : elle rend {@code UNKNOWN} et sera retentee.</p>
     */
    public AggregatorPaymentStatus readStatus(String reference) {
        if (reference == null || reference.isBlank()) {
            log.error("event=PAYMENT_STATUS_UNREADABLE reason=MISSING_REFERENCE");
            return AggregatorPaymentStatus.unknown(reference);
        }
        return readStatus(reference, true);
    }

    /**
     * @param mayRetry faux au second essai, pour qu'un 401 ne boucle pas
     */
    private AggregatorPaymentStatus readStatus(String reference, boolean mayRetry) {
        String url = baseUrl() + "/v1/payments/" + reference;
        try {
            String responseBody = webClient.get()
                    .uri(url)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.getKeyA())
                    .header("X-Transaction-Token", tokenManager.getTransactionToken())
                    .retrieve()
                    .bodyToMono(String.class)
                    .timeout(STATUS_TIMEOUT)
                    .block();

            if (responseBody == null || responseBody.isBlank()) {
                log.error("event=PAYMENT_STATUS_UNREADABLE reference={} reason=EMPTY_RESPONSE", reference);
                return AggregatorPaymentStatus.unknown(reference);
            }
            return parseStatus(reference, objectMapper.readTree(responseBody));

        } catch (WebClientResponseException ex) {
            return handleStatusHttpError(reference, mayRetry, ex);
        } catch (Exception ex) {
            // Reseau coupe, delai depasse, JSON illisible : on ne sait pas.
            log.warn("event=PAYMENT_STATUS_UNREADABLE reference={} reason=TRANSPORT", reference);
            return AggregatorPaymentStatus.unknown(reference);
        }
    }

    /**
     * Les erreurs documentees (§14), au format
     * {@code {"error": "CODE", "message": "...", "details": {...}}}.
     */
    private AggregatorPaymentStatus handleStatusHttpError(String reference, boolean mayRetry,
            WebClientResponseException ex) {
        int status = ex.getStatusCode().value();
        String code = errorCodeOf(ex.getResponseBodyAsString());

        // Jeton refuse : un seul renouvellement, puis un seul nouvel essai.
        boolean tokenRejected = status == 401
                && ("INVALID_TRANSACTION_TOKEN".equals(code) || "MISSING_TRANSACTION_TOKEN".equals(code));
        if (tokenRejected && mayRetry) {
            log.info("event=PAYMENT_STATUS_TOKEN_REJECTED reference={} (renouvellement puis un nouvel essai)",
                    reference);
            tokenManager.invalidateToken();
            return readStatus(reference, false);
        }

        // Dossier non approuve : anomalie de configuration, pas de paiement.
        // Aucun changement d'etat, et au plus une alerte par heure.
        if (status == 403 && "KYC_NOT_APPROVED".equals(code)) {
            Instant now = Instant.now();
            Instant last = lastKycAlertAt.get();
            if (last == null || now.isAfter(last.plus(KYC_ALERT_INTERVAL))) {
                if (lastKycAlertAt.compareAndSet(last, now)) {
                    log.error("event=AGGREGATOR_KYC_NOT_APPROVED (le compte HR-Skills Pay n'est pas approuve : "
                            + "aucun paiement ne peut aboutir)");
                }
            }
            return AggregatorPaymentStatus.unknown(reference);
        }

        // Limite de debit et pannes : reessai au prochain passage.
        if (status == 429 || status >= 500) {
            log.warn("event=PAYMENT_STATUS_UNREADABLE reference={} httpStatus={} code={}",
                    reference, status, code == null ? "-" : code);
            return AggregatorPaymentStatus.unknown(reference);
        }

        log.error("event=PAYMENT_STATUS_UNREADABLE reference={} httpStatus={} code={}",
                reference, status, code == null ? "-" : code);
        return AggregatorPaymentStatus.unknown(reference);
    }

    /** Le code d'erreur documente, s'il est lisible. */
    private String errorCodeOf(String body) {
        if (body == null || body.isBlank()) return null;
        try {
            return text(objectMapper.readTree(body), "error");
        } catch (Exception unreadable) {
            return null;
        }
    }

    /**
     * Extrait les champs du statut, dans {@code data} ou a la racine.
     */
    private AggregatorPaymentStatus parseStatus(String reference, JsonNode root) {
        JsonNode payload = root.has("data") && root.get("data").isObject() ? root.get("data") : root;

        AggregatorPaymentStatus.State state = AggregatorPaymentStatus.State.parse(text(payload, "status"));
        if (state == AggregatorPaymentStatus.State.UNKNOWN) {
            // La reference seule : jamais le corps, qui porterait le numero.
            log.error("event=PAYMENT_STATUS_UNREADABLE reference={} reason=UNEXPECTED_STATUS", reference);
            return AggregatorPaymentStatus.unknown(reference);
        }

        String readReference = text(payload, "reference");
        return new AggregatorPaymentStatus(
                state,
                readReference != null ? readReference : reference,
                decimal(payload, "amount"),
                text(payload, "currency"),
                decimal(payload, "fee"),
                decimal(payload, "net_amount") != null ? decimal(payload, "net_amount")
                        : decimal(payload, "netAmount"));
    }

    /** L'adresse de base, sans barre oblique finale. */
    private String baseUrl() {
        String base = properties.getBaseUrl();
        return base != null && base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    private BigDecimal decimal(JsonNode node, String field) {
        JsonNode child = node.get(field);
        if (child == null || child.isNull()) return null;
        try {
            return child.isNumber() ? child.decimalValue() : new BigDecimal(child.asText().trim());
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }

    private PaymentException mapAggregatorError(int httpStatus, String errorBody) {
        if (errorBody != null && !errorBody.isBlank()) {
            try {
                JsonNode root = objectMapper.readTree(errorBody);
                if (root.hasNonNull("error")) {
                    String code = root.get("error").asText();
                    String message = root.hasNonNull("message") ? root.get("message").asText() : "Aggregator rejected request";
                    return new PaymentException("AGGREGATOR_" + code, message);
                }
            } catch (Exception ignored) {
                // Pas du JSON valide, on retombe sur le statut HTTP
            }
        }
        return new PaymentException("PAYMENT_GATEWAY_ERROR", "Payment aggregator returned HTTP " + httpStatus);
    }

    private String text(JsonNode node, String field) {
        JsonNode child = node.get(field);
        return child == null || child.isNull() ? null : child.asText();
    }
}
