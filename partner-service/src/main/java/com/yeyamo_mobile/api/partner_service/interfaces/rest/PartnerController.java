package com.yeyamo_mobile.api.partner_service.interfaces.rest;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;

import com.yeyamo.security.hardening.media.ImageMetadataScrubber;
import com.yeyamo_mobile.api.partner_service.application.PartnerException;
import org.springframework.web.multipart.MultipartFile;

import com.yeyamo_mobile.api.partner_service.application.PartnerService;
import com.yeyamo_mobile.api.partner_service.domain.model.DocumentSide;
import com.yeyamo_mobile.api.partner_service.domain.model.DocumentType;
import com.yeyamo_mobile.api.partner_service.domain.model.IdentityDocumentKind;
import com.yeyamo_mobile.api.partner_service.domain.model.Partner;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/v1/partners")
public class PartnerController {
    private final PartnerService service;
    private final DocumentUploadPolicy uploadPolicy;

    public PartnerController(PartnerService service, DocumentUploadPolicy uploadPolicy) {
        this.service = service;
        this.uploadPolicy = uploadPolicy;
    }

    @PostMapping
    public ResponseEntity<PartnerResponse> create(@Valid @RequestBody PartnerRequest request,
            JwtAuthenticationToken authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        Partner partner = service.create(authentication.getName(), request.legalName(), request.tradeName(),
                request.businessType(), request.registrationNumber(), request.taxId(), request.contactEmail(),
                request.contactPhone(), request.websiteUrl(), request.description(), request.primaryCountryCode(), request.operatingCountries(), correlationId);
        return ResponseEntity.status(HttpStatus.CREATED).body(PartnerResponse.from(partner));
    }

    @GetMapping("/me")
    public PartnerResponse me(Authentication authentication) {
        return PartnerResponse.from(service.me(authentication.getName()));
    }

    @PutMapping("/me")
    public PartnerResponse update(@Valid @RequestBody PartnerRequest request, Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        return PartnerResponse.from(service.update(authentication.getName(), request.legalName(), request.tradeName(),
                request.businessType(), request.registrationNumber(), request.taxId(), request.contactEmail(),
                request.contactPhone(), request.websiteUrl(), request.description(), request.primaryCountryCode(), request.operatingCountries(), correlationId));
    }

    @GetMapping("/me/documents")
    public List<DocumentResponse> documents(Authentication authentication) {
        return service.myDocuments(authentication.getName()).stream().map(DocumentResponse::from).toList();
    }

    @PostMapping(value = "/me/documents", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<DocumentResponse> upload(@RequestParam DocumentType type,
            @RequestParam(required = false) IdentityDocumentKind identityKind,
            @RequestParam(required = false) DocumentSide side,
            @RequestPart("file") MultipartFile file, Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) throws IOException {
        byte[] uploaded = file.getBytes();
        String contentType = uploadPolicy.validate(file.getContentType(), uploaded);
        /*
         * AP 1.1. Les metadonnees partent AVANT le stockage.
         *
         * <p><strong>Pourquoi ce chemin est le plus sensible des trois.</strong>
         * Ce sont des pieces d'identite et des justificatifs de domicile,
         * photographies au telephone. L'EXIF d'une telle photo porte la position
         * GPS du lieu de la prise de vue -- c'est-a-dire, le plus souvent, le
         * domicile de la personne --, le modele de l'appareil et l'heure. Rien de
         * tout cela n'est utile a la verification d'un dossier, et tout cela
         * partait vers le stockage avec le fichier.</p>
         *
         * <p>Le nettoyage vient APRES la validation du type reel : on ne decoupe
         * que ce dont on a verifie la signature. Il est strictement identique a
         * celui de media-service -- meme classe, dans le starter dont les deux
         * services dependent deja.</p>
         */
        byte[] content;
        try {
            content = ImageMetadataScrubber.scrub(uploaded, contentType);
        } catch (ImageMetadataScrubber.UnscrubbableImageException notAnImage) {
            /*
             * AP 1.1. Un fichier qui porte les octets magiques d'un JPEG sans etre
             * une image decodable est REFUSE, proprement.
             *
             * <p>`DocumentUploadPolicy.validate` ne verifie que les trois premiers
             * octets : un fichier quelconque commencant par `FF D8 FF` passait
             * jusqu'ici et etait stocke tel quel. Le nettoyage, lui, doit decoder
             * l'image ; quand il n'y arrive pas, la bonne reponse est le meme refus
             * de format que la politique rend deja -- et non un 500, qui ne dit
             * rien a la personne.</p>
             */
            throw new PartnerException("PARTNER_DOCUMENT_TYPE_UNSUPPORTED",
                    "Format non pris en charge. Utilisez une photo JPEG ou PNG.", HttpStatus.BAD_REQUEST);
        }
        String filename = uploadPolicy.generatedFilename(contentType);
        return ResponseEntity.status(HttpStatus.CREATED).body(DocumentResponse.from(service.addDocument(
                authentication.getName(), type, identityKind, side, filename, contentType, content.length,
                new ByteArrayInputStream(content), correlationId)));
    }

    @DeleteMapping("/me/documents/{id}")
    public ResponseEntity<Void> remove(@PathVariable UUID id, Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) throws IOException {
        service.removeDocument(authentication.getName(), id, correlationId);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/me/submit")
    public PartnerResponse submit(Authentication authentication,
            @RequestHeader(value = "X-Correlation-ID", required = false) String correlationId) {
        return PartnerResponse.from(service.submit(authentication.getName(), correlationId));
    }

    @GetMapping("/{id}")
    public PublicPartnerResponse byId(@PathVariable UUID id) {
        return PublicPartnerResponse.from(service.publicPartner(id));
    }

    @GetMapping
    public Page<PublicPartnerResponse> search(@RequestParam(defaultValue = "") String query, Pageable pageable) {
        return service.search(query, pageable).map(PublicPartnerResponse::from);
    }
}
