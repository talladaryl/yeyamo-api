package com.yeyamo_mobile.api.partner_service.application;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import com.yeyamo_mobile.api.partner_service.domain.model.DocumentSide;
import com.yeyamo_mobile.api.partner_service.domain.model.IdentityDocumentKind;
import com.yeyamo_mobile.api.partner_service.infrastructure.persistence.CountryKycRequirementEntity;
import com.yeyamo_mobile.api.partner_service.infrastructure.persistence.CountryKycRequirementRepository;

/**
 * Les exigences KYC sont configurees en base. Les lignes portant le pays {@code **}
 * et le type {@code *} valent pour tous les pays et tous les types de partenaire ;
 * une ligne propre a un pays et a un type les remplace, document par document.
 */
@Service
public class CountryKycRequirementsService {
    /** Pays joker : la regle vaut pour tous les pays. */
    public static final String ANY_COUNTRY = "**";
    /** Type de partenaire joker : la regle vaut pour tous les types. */
    public static final String ANY_PARTNER_TYPE = "*";
    /** Seule piece exigee en V1, quels que soient le pays et le type de partenaire. */
    public static final String OWNER_IDENTITY = "OWNER_IDENTITY";

    private final CountryKycRequirementRepository repository;

    public CountryKycRequirementsService(CountryKycRequirementRepository repository) {
        this.repository = repository;
    }

    public Requirements requirements(String country, String partnerType, Set<String> received) {
        if (country == null || !country.matches("[A-Za-z]{2}")) {
            throw new PartnerException("COUNTRY_REQUIRED", "countryCode ISO-2 is required", HttpStatus.BAD_REQUEST);
        }
        if (partnerType == null || partnerType.isBlank()) {
            throw new PartnerException("PARTNER_TYPE_REQUIRED", "partnerType is required", HttpStatus.BAD_REQUEST);
        }
        String code = country.toUpperCase(Locale.ROOT);
        String type = partnerType.toUpperCase(Locale.ROOT);
        List<Rule> rules = new ArrayList<>(resolve(code, type).stream().map(Rule::from).toList());
        if (rules.stream().noneMatch(rule -> OWNER_IDENTITY.equals(rule.documentType()))) {
            rules.add(0, defaultIdentityRule());
        }
        Set<String> documents = received == null ? Set.of() : Set.copyOf(received);
        Set<String> missing = rules.stream()
                .filter(rule -> rule.required() && !documents.contains(rule.documentType()))
                .map(Rule::documentType)
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        long version = resolve(code, type).stream().mapToLong(rule -> rule.configurationVersion).max().orElse(0);
        return new Requirements(code, type, version, List.copyOf(rules), documents, missing);
    }

    /** Types de piece acceptes pour {@code OWNER_IDENTITY}, avec leurs faces. */
    public List<AcceptedKind> acceptedKinds(String country, String partnerType) {
        String code = country == null ? ANY_COUNTRY : country.toUpperCase(Locale.ROOT);
        String type = partnerType == null ? ANY_PARTNER_TYPE : partnerType.toUpperCase(Locale.ROOT);
        return resolve(code, type).stream()
                .filter(rule -> OWNER_IDENTITY.equals(rule.documentType))
                .findFirst()
                .map(rule -> parseKinds(rule.acceptedKinds))
                .orElseGet(CountryKycRequirementsService::defaultKinds);
    }

    /** Les regles du joker, remplacees document par document par celles du pays et du type. */
    private List<CountryKycRequirementEntity> resolve(String country, String partnerType) {
        Map<String, CountryKycRequirementEntity> byDocument = new LinkedHashMap<>();
        for (CountryKycRequirementEntity rule
                : repository.findByCountryCodeAndPartnerTypeAndActiveTrueOrderByDocumentType(ANY_COUNTRY, ANY_PARTNER_TYPE)) {
            byDocument.put(rule.documentType, rule);
        }
        for (CountryKycRequirementEntity rule
                : repository.findByCountryCodeAndPartnerTypeAndActiveTrueOrderByDocumentType(country, partnerType)) {
            byDocument.put(rule.documentType, rule);
        }
        return List.copyOf(byDocument.values());
    }

    /**
     * Decode {@code NATIONAL_ID_CARD:FRONT,BACK|PASSPORT:FRONT}. Une valeur illisible
     * retombe sur la configuration par defaut plutot que de bloquer une soumission.
     */
    static List<AcceptedKind> parseKinds(String encoded) {
        if (encoded == null || encoded.isBlank()) {
            return defaultKinds();
        }
        List<AcceptedKind> kinds = new ArrayList<>();
        for (String entry : encoded.split("\\|")) {
            String[] parts = entry.split(":", 2);
            if (parts.length != 2) {
                continue;
            }
            IdentityDocumentKind kind = read(IdentityDocumentKind.class, parts[0].trim());
            if (kind == null) {
                continue;
            }
            List<DocumentSide> sides = new ArrayList<>();
            for (String side : parts[1].split(",")) {
                DocumentSide value = read(DocumentSide.class, side.trim());
                if (value != null && !sides.contains(value)) {
                    sides.add(value);
                }
            }
            if (!sides.isEmpty()) {
                kinds.add(new AcceptedKind(kind, List.copyOf(sides)));
            }
        }
        return kinds.isEmpty() ? defaultKinds() : List.copyOf(kinds);
    }

    /** L'exigence par defaut, utilisee tant qu'aucune ligne ne la decrit en base. */
    static Rule defaultIdentityRule() {
        return new Rule(OWNER_IDENTITY, true, null, "Piece d'identite du responsable", defaultKinds());
    }

    static List<AcceptedKind> defaultKinds() {
        return List.of(
                new AcceptedKind(IdentityDocumentKind.NATIONAL_ID_CARD, IdentityDocumentKind.NATIONAL_ID_CARD.requiredSides()),
                new AcceptedKind(IdentityDocumentKind.PASSPORT, IdentityDocumentKind.PASSPORT.requiredSides()));
    }

    private static <T extends Enum<T>> T read(Class<T> type, String value) {
        try {
            return Enum.valueOf(type, value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    public record AcceptedKind(IdentityDocumentKind kind, List<DocumentSide> sides) {}

    public record Rule(String documentType, boolean required, Integer validityPeriodDays, String description,
            List<AcceptedKind> acceptedKinds) {
        static Rule from(CountryKycRequirementEntity entity) {
            return new Rule(entity.documentType, entity.required, entity.validityPeriodDays, entity.description,
                    OWNER_IDENTITY.equals(entity.documentType) ? parseKinds(entity.acceptedKinds) : List.of());
        }
    }

    public record Requirements(String countryCode, String partnerType, long configurationVersion, List<Rule> rules,
            Set<String> receivedDocuments, Set<String> missingDocuments) {}
}
