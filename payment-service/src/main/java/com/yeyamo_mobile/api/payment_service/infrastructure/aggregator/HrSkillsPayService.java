package com.yeyamo_mobile.api.payment_service.infrastructure.aggregator;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.yeyamo_mobile.api.payment_service.application.port.PaymentOutboxPort;
import com.yeyamo_mobile.api.payment_service.domain.PaymentAttemptStatus;
import com.yeyamo_mobile.api.payment_service.domain.MobileMoneyPhoneNumber;
import com.yeyamo_mobile.api.payment_service.application.AggregatorStatusApplier;
import com.yeyamo_mobile.api.payment_service.domain.PaymentException;
import com.yeyamo_mobile.api.payment_service.infrastructure.persistence.PaymentAttemptEntity;
import com.yeyamo_mobile.api.payment_service.infrastructure.persistence.PaymentAttemptRepository;

@Service
public class HrSkillsPayService {

    private static final Logger log = LoggerFactory.getLogger(HrSkillsPayService.class);

    private final HrSkillsPayClient client;
    private final PaymentAttemptRepository attemptRepository;
    private final HrSkillsPayProperties properties;
    private final ObjectMapper objectMapper;
    private final PaymentOutboxPort outbox;
    /** Decide des changements d'etat, a partir d'un statut relu (X7 §3.3). */
    private final AggregatorStatusApplier statusApplier;
    private final String selectedProvider;

    @Autowired
    public HrSkillsPayService(
            HrSkillsPayClient client,
            PaymentAttemptRepository attemptRepository,
            HrSkillsPayProperties properties,
            ObjectMapper objectMapper,
            PaymentOutboxPort outbox,
            AggregatorStatusApplier statusApplier,
            @Value("${payment.provider.name:}") String selectedProvider) {
        this.client = client;
        this.attemptRepository = attemptRepository;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.outbox = outbox;
        this.statusApplier = statusApplier;
        this.selectedProvider = selectedProvider;
    }

    public boolean isEnabled() {
        return "hr-skills-pay".equalsIgnoreCase(selectedProvider)
                && properties.getKeyA() != null && !properties.getKeyA().isBlank()
                && properties.getKeyB() != null && !properties.getKeyB().isBlank();
    }

    @Transactional
    public PaymentAttemptEntity handleAuthorizationCommand(JsonNode event, JsonNode payload, String correlationId) {
        UUID sourceId = UUID.fromString(required(payload, "sourceId"));
        String sourceType = required(payload, "sourceType");
        String idempotencyKey = required(payload, "idempotencyKey");
        BigDecimal amount = decimal(payload, "amount");
        String currency = required(payload, "currency");

        String sourceService = sourceType;

        // Détection des champs spécifiques HR-Skills Pay (operator, country, phone_number)
        String operator = text(payload, "operator");
        String country = text(payload, "country");
        String phoneNumber = text(payload, "phone_number");
        if (phoneNumber == null) {
            phoneNumber = text(payload, "phoneNumber");
        }

        // Si des champs requis sont absents du contrat producteur
        if (operator == null || country == null || phoneNumber == null) {
            String gapMessage = String.format(
                    "CONTRACT_GAP_MISSING_PAYMENT_DETAILS: producer '%s' payload does not provide required "
                            + "cash-in fields (operator=%s, country=%s, phone_number=%s)",
                    sourceService, operator, country,
                    phoneNumber == null ? "[ABSENT]" : MobileMoneyPhoneNumber.mask(phoneNumber));
            log.warn(gapMessage);

            // Publication immédiate de l'échec vers le topic de retour
            publishPaymentFailed(sourceType, sourceId, correlationId, gapMessage);
            return null;
        }
        if (!cashInCapabilityAllowed(country, operator)) {
            String gapMessage = String.format(
                    "EXTERNAL_PROVIDER_CAPABILITY_UNCONFIRMED: no deployed HR-Skills Pay capability for country=%s operator=%s",
                    country, operator);
            log.warn(gapMessage);
            publishPaymentFailed(sourceType, sourceId, correlationId, gapMessage);
            return null;
        }

        // Normalisation du numero avant tout appel (X7). L'agregateur attend
        // `2376XXXXXXXX` ; une saisie `691234567`, `0691234567` ou
        // `+237 69 12 34 56 7` est la meme chose. Un numero mal forme echoue
        // ici, avec son propre code, plutot que de partir chez l'agregateur
        // pour en revenir avec un message qu'on ne peut pas traduire.
        String normalizedPhone;
        try {
            normalizedPhone = MobileMoneyPhoneNumber.normalize(country, phoneNumber);
        } catch (PaymentException invalidPhone) {
            log.warn("event=PAYMENT_PHONE_INVALID sourceType={} sourceId={} phone={}",
                    sourceType, sourceId, MobileMoneyPhoneNumber.mask(phoneNumber));
            publishPaymentFailed(sourceType, sourceId, correlationId, invalidPhone.getCode());
            return null;
        }

        // Vérification de réutilisation de clé d'idempotence pour un même paiement logique
        Optional<PaymentAttemptEntity> existingOpt = attemptRepository.findByIdempotencyKey(idempotencyKey);
        String cashInKey = existingOpt.map(PaymentAttemptEntity::getIdempotencyKey).orElse(idempotencyKey);

        CashInResponse response;
        try {
            CashInRequest request = new CashInRequest(operator, country, normalizedPhone, amount, currency, cashInKey);
            response = client.initiateCashIn(request);
        } catch (Exception ex) {
            log.error("Immediate failure during HR-Skills Pay Cash-In initiation: {}", ex.getMessage());
            publishPaymentFailed(sourceType, sourceId, correlationId, ex.getMessage());
            return null;
        }

        PaymentAttemptEntity attempt = existingOpt.orElseGet(() ->
                PaymentAttemptEntity.initiated(
                        response.reference(), response.transactionId(), sourceService, sourceId,
                        amount, currency, idempotencyKey));
        return attemptRepository.save(attempt);
    }

    /**
     * Traite un webhook de l'agregateur.
     *
     * <p><strong>Le corps n'est pas la source de verite.</strong> Sa forme
     * n'est pas decrite par la documentation, et il arrive par un canal
     * public : seuls la <strong>reference</strong> et le type d'evenement en
     * sont extraits. L'etat vient ensuite d'une relecture authentifiee
     * ({@code readStatus}), appliquee par {@link AggregatorStatusApplier}.</p>
     *
     * <p>Auparavant, ce code lisait {@code status} et {@code event} du corps et
     * en deduisait directement l'etat : un corps forge avec une signature
     * valide — secret fuite, rejeu modifie — pouvait donc confirmer un paiement
     * jamais encaisse. La signature protege l'integrite, pas la veracite.</p>
     *
     * <p>Les quatre evenements documentes sont {@code payment.succeeded},
     * {@code payment.failed}, {@code payment.hold} et
     * {@code payment.refunded}. Ils ne servent qu'a dire « regarde ce paiement
     * maintenant » : la reconciliation fait la meme chose sans eux.</p>
     */
    @Transactional
    public void processWebhook(byte[] rawBody, String signatureHeader) throws Exception {
        verifyHmacSignature(rawBody, signatureHeader);

        JsonNode root = objectMapper.readTree(rawBody);
        // `data.reference` d'abord, comme la reponse d'initiation documentee
        // (§3), puis la racine.
        JsonNode payload = root.has("data") && root.get("data").isObject() ? root.get("data") : root;
        String reference = text(payload, "reference");
        if (reference == null || reference.isBlank()) {
            reference = text(root, "reference");
        }
        if (reference == null || reference.isBlank()) {
            throw new PaymentException("INVALID_WEBHOOK_PAYLOAD", "Missing reference in webhook payload");
        }

        String eventType = text(root, "event");
        if (eventType == null) eventType = text(root, "type");

        // `reference` est reaffectee plus haut : une copie finale pour la lambda.
        final String paymentReference = reference;
        PaymentAttemptEntity attempt = attemptRepository.findByReference(paymentReference)
                .orElseThrow(() -> new PaymentException("PAYMENT_NOT_FOUND",
                        "No payment attempt found for reference " + paymentReference));

        // Rejeu d'un etat terminal : rien a faire, et on repond 200 — un
        // webhook rejoue ne doit pas faire reessayer l'agregateur. Le
        // remboursement est la seule suite possible, et il passe par
        // l'applicateur ci-dessous.
        if (attempt.isTerminal() && !"payment.refunded".equalsIgnoreCase(String.valueOf(eventType))) {
            log.info("event=WEBHOOK_IGNORED_TERMINAL reference={} state={} eventType={}",
                    paymentReference, attempt.getStatus(), eventType == null ? "-" : eventType);
            return;
        }

        // La relecture decide. Le corps du webhook n'a servi qu'a nommer le
        // paiement a regarder.
        AggregatorStatusApplier.Outcome outcome =
                statusApplier.apply(attempt, client.readStatus(paymentReference), null);
        log.info("event=WEBHOOK_PROCESSED reference={} eventType={} outcome={}",
                paymentReference, eventType == null ? "-" : eventType, outcome);
    }

    public void verifyHmacSignature(byte[] rawBody, String signatureHeader) {
        if (signatureHeader == null || signatureHeader.isBlank()) {
            throw new PaymentException("INVALID_WEBHOOK_SIGNATURE", "Missing X-Hub-Signature header");
        }

        String secret = properties.getWebhookSecret();
        if (secret == null || secret.isBlank()) {
            throw new PaymentException("INVALID_WEBHOOK_SIGNATURE", "Webhook secret is not configured");
        }

        String providedHex = signatureHeader.trim();
        if (providedHex.startsWith("sha256=")) {
            providedHex = providedHex.substring(7);
        }

        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            SecretKeySpec secretKeySpec = new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256");
            mac.init(secretKeySpec);
            byte[] expectedHmac = mac.doFinal(rawBody);
            byte[] actualHmac = HexFormat.of().parseHex(providedHex);

            // Comparaison en temps constant obligatoire
            if (!MessageDigest.isEqual(expectedHmac, actualHmac)) {
                throw new PaymentException("INVALID_WEBHOOK_SIGNATURE", "HMAC signature mismatch");
            }
        } catch (PaymentException pe) {
            throw pe;
        } catch (Exception ex) {
            throw new PaymentException("INVALID_WEBHOOK_SIGNATURE", "Error verifying webhook signature: " + ex.getMessage());
        }
    }

    private boolean cashInCapabilityAllowed(String country, String operator) {
        String rawCapabilities = properties.getCashInCapabilities();
        if (rawCapabilities == null || rawCapabilities.isBlank()) return false;
        try {
            JsonNode operators = objectMapper.readTree(rawCapabilities)
                    .path(country.trim().toUpperCase(Locale.ROOT));
            if (!operators.isArray()) return false;
            for (JsonNode configuredOperator : operators) {
                if (operator.trim().equalsIgnoreCase(configuredOperator.asText())) return true;
            }
            return false;
        } catch (Exception exception) {
            log.error("Invalid payment.aggregator.cash-in-capabilities configuration", exception);
            return false;
        }
    }

    private void publishPaymentAuthorized(String sourceType, UUID sourceId, String reference, BigDecimal amount, String currency) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sourceType", sourceType);
        payload.put("sourceId", sourceId.toString());
        payload.put("paymentId", reference);
        payload.put("amount", amount);
        payload.put("currency", currency);
        outbox.append("payment.authorized", sourceId.toString(), UUID.randomUUID().toString(), payload);
    }

    private void publishPaymentFailed(String sourceType, UUID sourceId, String correlationId, String reason) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sourceType", sourceType);
        payload.put("sourceId", sourceId.toString());
        payload.put("reason", reason != null ? reason : "Payment failed");
        outbox.append("payment.failed", sourceId.toString(),
                correlationId != null ? correlationId : UUID.randomUUID().toString(), payload);
    }

    private String required(JsonNode n, String f) {
        String v = text(n, f);
        if (v == null || v.isBlank()) throw new IllegalArgumentException(f + " is required");
        return v;
    }

    private BigDecimal decimal(JsonNode n, String f) {
        String v = required(n, f);
        try {
            return new BigDecimal(v);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(f + " is invalid");
        }
    }

    private String text(JsonNode n, String f) {
        JsonNode v = n.get(f);
        return v == null || v.isNull() ? null : v.asText();
    }
}
