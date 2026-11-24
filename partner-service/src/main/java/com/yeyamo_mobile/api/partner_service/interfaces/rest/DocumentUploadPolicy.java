package com.yeyamo_mobile.api.partner_service.interfaces.rest;

import java.util.Locale;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import com.yeyamo_mobile.api.partner_service.application.PartnerException;

/**
 * Les pieces deposees par un partenaire sont des photos. Le type reel est verifie
 * sur les octets magiques, jamais sur le seul en-tete {@code Content-Type}, qui est
 * choisi par le client.
 */
@Component
public class DocumentUploadPolicy {
    private static final String JPEG = "image/jpeg";
    private static final String PNG = "image/png";
    private final long maximumSize;

    public DocumentUploadPolicy(@Value("${yeyamo.documents.max-size-bytes:8388608}") long maximumSize) {
        this.maximumSize = maximumSize;
    }

    public long maximumSize() {
        return maximumSize;
    }

    /** Renvoie le type reellement reconnu dans les octets, ou leve une erreur metier. */
    public String validate(String contentType, byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            throw new PartnerException("PARTNER_DOCUMENT_TYPE_UNSUPPORTED",
                    "Format non pris en charge. Utilisez une photo JPEG ou PNG.", HttpStatus.BAD_REQUEST);
        }
        if (bytes.length > maximumSize) {
            throw new PartnerException("PARTNER_DOCUMENT_TOO_LARGE",
                    "Photo trop lourde (8 Mo au maximum).", HttpStatus.PAYLOAD_TOO_LARGE);
        }
        String declared = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT).split(";")[0].trim();
        String actual = isJpeg(bytes) ? JPEG : isPng(bytes) ? PNG : null;
        if (actual == null || !actual.equals(declared)) {
            throw new PartnerException("PARTNER_DOCUMENT_TYPE_UNSUPPORTED",
                    "Format non pris en charge. Utilisez une photo JPEG ou PNG.", HttpStatus.BAD_REQUEST);
        }
        return actual;
    }

    /**
     * Nom de fichier genere. Le nom d'origine n'est ni conserve ni journalise :
     * il peut porter le nom de la personne.
     */
    public String generatedFilename(String contentType) {
        return "piece-" + java.util.UUID.randomUUID() + (PNG.equals(contentType) ? ".png" : ".jpg");
    }

    private boolean isJpeg(byte[] b) {
        return b.length > 3 && (b[0] & 0xff) == 0xff && (b[1] & 0xff) == 0xd8 && (b[2] & 0xff) == 0xff;
    }

    private boolean isPng(byte[] b) {
        return b.length > 8 && (b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G';
    }
}
