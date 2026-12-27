package com.yeyamo_mobile.api.place_service.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.place_service.dto.PlaceRequest;
import com.yeyamo_mobile.api.place_service.enums.MediaType;

/**
 * P2 a - Un etablissement publie par un partenaire a une couverture.
 *
 * <p><strong>Ce qu'on a constate.</strong> Le parcours de creation d'un lieu ne
 * demandait AUCUNE image : ni a l'etape des references, ni a celle de la
 * localisation, ni a l'apercu. Les six lieux publies en production n'ont donc
 * aucune photo, et {@code place_media} est vide pour chacun.</p>
 *
 * <p><strong>Pourquoi le controle est au SERVEUR.</strong> L'ecran desactive
 * « Publier » sans couverture, mais un ecran n'est pas une regle : la route
 * {@code POST /places} reste appelable directement. Et c'est bien la publication
 * qui est en jeu -- un partenaire approuve PUBLIE d'emblee depuis T2-B 1.2.</p>
 *
 * <p>Ce test n'instancie pas le service entier -- il demanderait sept
 * collaborateurs dont aucun n'intervient ici. Il verifie la regle la ou elle
 * vit : le code source de la branche partenaire, et le comportement des bornes
 * que la galerie doit respecter.</p>
 */
class PlaceCoverIsRequiredToPublishTest {

    private static final Path SERVICE = Path.of(
            "src/main/java/com/yeyamo_mobile/api/place_service/service/PlaceService.java");

    private static String service() throws IOException {
        return Files.readString(SERVICE, StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    @Test
    @DisplayName("la creation par un partenaire refuse un lieu sans photo")
    void thePartnerCreationRefusesAPlaceWithoutAPhoto() throws IOException {
        String source = service();

        assertTrue(source.contains("PLACE_COVER_REQUIRED"),
                "la branche partenaire doit refuser une galerie vide");
        assertTrue(source.contains("\"Ajoutez une photo de couverture\""),
                "le message doit etre exactement celui que l'ecran annonce");
        int guard = source.indexOf("PLACE_COVER_REQUIRED");
        int publish = source.indexOf("place.setStatus(PlaceStatus.PUBLISHED)");
        assertTrue(guard > 0 && publish > guard,
                "le refus doit precedier la publication, sinon un lieu sans photo passe quand meme");
    }

    /**
     * La route d'ADMINISTRATION n'est pas concernee.
     *
     * <p>Elle importe des lieux de reference, qui n'ont pas de partenaire pour les
     * photographier. Exiger une couverture la bloquerait sans raison.</p>
     */
    @Test
    @DisplayName("la route d'administration n'exige aucune photo")
    void theAdministrationRouteRequiresNoPhoto() throws IOException {
        String source = service();
        int guard = source.indexOf("PLACE_COVER_REQUIRED");
        int actorBranch = source.lastIndexOf("if (actorId != null) {", guard);

        assertTrue(actorBranch > 0, "le refus doit vivre dans la branche qui a un acteur");
    }

    @Test
    @DisplayName("la borne de cinq photos vit au serveur")
    void theLimitOfFivePhotosLivesOnTheServer() throws IOException {
        assertEquals(5, PlaceService.MAX_PLACE_MEDIA);
        assertTrue(service().contains("PLACE_MEDIA_LIMIT"),
                "un client peut toujours envoyer davantage : la borne doit etre verifiee ici");
    }

    /**
     * Une photo sans identifiant NI url n'est pas une photo.
     *
     * <p>{@code place_media.url} est {@code NOT NULL} depuis V1 : accepter une
     * entree vide ferait echouer l'insertion avec une erreur de base, et non avec
     * un message lisible.</p>
     */
    @Test
    @DisplayName("une photo sans identifiant ni url est refusee")
    void aphotoWithoutAnIdentifierOrAUrlIsRefused() throws IOException {
        assertTrue(service().contains("PLACE_MEDIA_INVALID"),
                "la regle doit etre explicite, pas deleguee a la contrainte NOT NULL");
    }

    /** Le DTO accepte desormais un identifiant de media-service. */
    @Test
    @DisplayName("la requete accepte un identifiant de media")
    void therequestAcceptsAMediaIdentifier() {
        PlaceRequest.PlaceMediaRequest media = new PlaceRequest.PlaceMediaRequest();
        UUID mediaId = UUID.randomUUID();
        media.setMediaId(mediaId);
        media.setType(MediaType.IMAGE);

        assertEquals(mediaId, media.getMediaId());
        assertEquals(null, media.getUrl(), "l'url n'est plus obligatoire : le serveur la compose");
    }

    /** Et la route dediee aux photos exige au moins une photo. */
    @Test
    @DisplayName("la route des photos refuse une liste vide")
    void themediaRouteRefusesAnEmptyList() throws IOException {
        String dto = Files.readString(Path.of(
                "src/main/java/com/yeyamo_mobile/api/place_service/dto/PlaceMediaUpdateRequest.java"),
                StandardCharsets.UTF_8);
        assertTrue(dto.contains("@NotEmpty(message = \"Ajoutez une photo de couverture\")"),
                "vider la galerie d'un lieu publie n'est pas une operation prevue");
    }

    /** La borne du serveur et celle de l'application disent le meme nombre. */
    @Test
    @DisplayName("le serveur et l'application annoncent la meme borne")
    void theServerAndTheApplicationAnnounceTheSameLimit() throws IOException {
        String editor = Files.readString(Path.of(
                "../yeyamo-mobile-expo58/src/components/places/PlacePhotosEditor.tsx"), StandardCharsets.UTF_8);
        assertTrue(editor.contains("export const MAX_PLACE_PHOTOS = " + PlaceService.MAX_PLACE_MEDIA + ";"),
                "deux bornes differentes feraient echouer un envoi que l'ecran autorise");
        assertTrue(editor.contains("Ajoutez une photo de couverture"),
                "le meme message des deux cotes");
    }

    /** Un type de media reste obligatoire : il decide de l'affichage. */
    @Test
    @DisplayName("le type du media reste obligatoire")
    void themediaTypeStaysRequired() throws IOException {
        String dto = Files.readString(Path.of(
                "src/main/java/com/yeyamo_mobile/api/place_service/dto/PlaceRequest.java"), StandardCharsets.UTF_8);
        int typeField = dto.indexOf("private MediaType type;");
        assertTrue(typeField > 0);
        assertTrue(dto.lastIndexOf("@NotNull", typeField) > dto.lastIndexOf("private String url;", typeField),
                "le type doit rester annote, meme si l'url ne l'est plus");
    }

}
