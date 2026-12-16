package com.yeyamo_mobile.api.partner_service.interfaces.rest;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.InputStreamResource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import tools.jackson.databind.JsonNode;
import com.yeyamo_mobile.api.partner_service.application.AdminPartnerService;
import com.yeyamo_mobile.api.partner_service.domain.model.PartnerStatus;

@RestController
@RequestMapping("/api/v1/admin/partners")
public class AdminPartnerController {
    private static final Logger audit = LoggerFactory.getLogger("yeyamo.audit.partner");
    private final AdminPartnerService service;

    public AdminPartnerController(AdminPartnerService service) {
        this.service = service;
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('SUPPORT','ADMIN','SUPER_ADMIN')")
    public Page<AdminPartnerResponse.Summary> list(@RequestParam(required = false) String search,
            @RequestParam(required = false) PartnerStatus status,
            @RequestParam(required = false) Instant createdFrom, @RequestParam(required = false) Instant createdTo,
            Pageable pageable) {
        return service.search(search, status, createdFrom, createdTo, pageable);
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPPORT','ADMIN','SUPER_ADMIN')")
    public AdminPartnerResponse.Detail detail(@PathVariable UUID id) {
        return service.detail(id);
    }

    @GetMapping("/{id}/kyc")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN')")
    public List<AdminPartnerResponse.Document> kyc(@PathVariable UUID id) {
        return service.kyc(id);
    }

    @GetMapping("/{id}/validation-history")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN')")
    public List<AdminPartnerResponse.History> history(@PathVariable UUID id) {
        return service.validationHistory(id);
    }

    /**
     * Les etablissements d'un partenaire, relayes depuis place-service.
     *
     * <p>C6 0.2. Le corps est rendu tel quel, champ pour champ : ce n'est pas une
     * reprojection, c'est le meme document. Seule la classe qui le porte change
     * -- {@code tools.jackson.databind.JsonNode} au lieu de celle de Jackson 2,
     * que le convertisseur HTTP de Spring Boot 4.1 ne sait pas serialiser.</p>
     */
    @GetMapping("/{id}/establishments")
    @PreAuthorize("hasAnyRole('SUPPORT','ADMIN','SUPER_ADMIN')")
    public JsonNode establishments(@PathVariable UUID id,
            @RequestHeader(HttpHeaders.AUTHORIZATION) String authorization) {
        return service.establishments(id, authorization);
    }

    /**
     * Les pieces sont privees : seuls ADMIN et SUPER_ADMIN les ouvrent, la piece doit
     * appartenir a ce partenaire, la reponse n'est jamais mise en cache et chaque
     * ouverture laisse une trace. Rien du contenu ni du nom du fichier n'est journalise.
     */
    @GetMapping("/{partnerId}/kyc/documents/{documentId}")
    @PreAuthorize("hasAnyRole('ADMIN','SUPER_ADMIN')")
    public ResponseEntity<InputStreamResource> document(@PathVariable UUID partnerId, @PathVariable UUID documentId,
            Authentication authentication) throws IOException {
        AdminPartnerService.StoredDocument file = service.open(partnerId, documentId);
        audit.info("event=PARTNER_KYC_DOCUMENT_VIEWED adminId={} partnerId={} documentId={}",
                authentication == null ? "unknown" : authentication.getName(), partnerId, documentId);
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(file.contentType()))
                .contentLength(file.size())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.inline().filename(documentId + extension(file.contentType())).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .header(HttpHeaders.PRAGMA, "no-cache")
                .header("X-Content-Type-Options", "nosniff")
                .body(new InputStreamResource(file.content()));
    }

    private static String extension(String contentType) {
        return "image/png".equalsIgnoreCase(contentType) ? ".png" : ".jpg";
    }
}
