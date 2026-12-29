package com.yeyamo_mobile.api.content_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.yeyamo_mobile.api.content_service.domain.model.Post;
import com.yeyamo_mobile.api.content_service.domain.model.PostVisibility;

/**
 * F1.6 - La publication automatique d'un evenement porte TOUS ses medias.
 *
 * <p><strong>Ce que la production a montre (preuve P5, seconde moitie).</strong>
 * Un evenement avec cinq images produisait une publication qui n'en portait
 * qu'une. La cause tenait a une seule expression, a
 * {@code EventSocialDistributionTargetService:187} : la liste de medias du
 * brouillon valait {@code List.of(cover.mediaId())}. Tout le reste de la chaine
 * -- le message de domaine, la commande, le modele -- ignorait simplement la
 * galerie, qui n'y figurait pas.</p>
 *
 * <p>Ce test couvre les deux bouts : l'ORDRE que la commande impose, et le
 * rattrapage IDEMPOTENT des publications deja creees.</p>
 */
class AutoPostCarriesAllEventMediaTest {

    private static final String AUTHOR = "auth-5";

    private static EventPublishedSocialCommand command(UUID cover, List<UUID> gallery) {
        return new EventPublishedSocialCommand(
                UUID.randomUUID(), UUID.randomUUID(), AUTHOR, "Falaise", "Description",
                Instant.parse("2027-01-10T10:00:00Z"), Instant.parse("2027-01-10T18:00:00Z"),
                true, cover, true, false, "CM", "fr", "corr-1", "EVENT", gallery);
    }

    @Test
    @DisplayName("La couverture est en premier, puis la galerie, sans doublon")
    void theCoverComesFirstAndNothingIsDuplicated() {
        UUID cover = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID third = UUID.randomUUID();

        // La galerie porte DEJA la couverture en position 0, comme event-service
        // la rend : elle ne doit pas apparaitre deux fois.
        List<UUID> ordered = command(cover, List.of(cover, second, third)).orderedMediaIds();

        assertEquals(List.of(cover, second, third), ordered);
    }

    /**
     * Le cadre du carrousel se calcule sur le PREMIER media : la couverture doit
     * donc etre remise en tete meme si le message la place ailleurs.
     */
    @Test
    @DisplayName("La couverture est remise en tete si la galerie la place ailleurs")
    void theCoverIsMovedToTheFront() {
        UUID cover = UUID.randomUUID();
        UUID other = UUID.randomUUID();

        List<UUID> ordered = command(cover, List.of(other, cover)).orderedMediaIds();

        assertEquals(List.of(cover, other), ordered);
    }

    @Test
    @DisplayName("Un message sans galerie rend la seule couverture")
    void amessageWithoutGalleryFallsBackToTheCover() {
        UUID cover = UUID.randomUUID();

        assertEquals(List.of(cover), command(cover, List.of()).orderedMediaIds());
        // Un message d'AVANT F1.6 : la liste est nulle, pas vide.
        assertEquals(List.of(cover), command(cover, null).orderedMediaIds());
    }

    @Test
    @DisplayName("Un evenement sans aucun media rend une liste vide")
    void anEventWithoutMediaYieldsNothing() {
        assertTrue(command(null, List.of()).orderedMediaIds().isEmpty());
    }

    /**
     * Le rattrapage : ajouter ce qui manque, et RIEN d'autre.
     *
     * <p>C'est la partie qui touche des publications deja en ligne, donc celle
     * qui doit etre la plus prudente.</p>
     */
    @Test
    @DisplayName("Le rattrapage ajoute les medias manquants sans toucher au texte")
    void thebackfillAddsMissingMediaAndLeavesTheTextAlone() {
        UUID cover = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        Post post = Post.draft(AUTHOR, "Falaise, samedi", PostVisibility.PUBLIC, null,
                List.of(cover), List.of());
        post.publish();
        String captionBefore = post.getCaption();

        boolean changed = post.addMissingMedia(List.of(cover, second));

        assertTrue(changed, "le second media devait etre ajoute");
        assertEquals(List.of(cover, second), post.getMediaIds());
        assertEquals(captionBefore, post.getCaption(), "le texte ne doit pas bouger");
    }

    @Test
    @DisplayName("Le rattrapage est idempotent : un second passage n'ecrit rien")
    void thebackfillIsIdempotent() {
        UUID cover = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        Post post = Post.draft(AUTHOR, "Falaise", PostVisibility.PUBLIC, null, List.of(cover), List.of());
        post.publish();
        post.addMissingMedia(List.of(cover, second));

        assertFalse(post.addMissingMedia(List.of(cover, second)),
                "tout etait deja la : rien ne doit etre ecrit");
        assertEquals(List.of(cover, second), post.getMediaIds());
    }

    /**
     * Le rattrapage ne RETIRE jamais rien.
     *
     * <p>Contrairement a {@code applyReferenceUpdate}, qui vide la liste avant de
     * poser la couverture. Une publication qu'on aurait completee autrement ne
     * doit pas etre defaite.</p>
     */
    @Test
    @DisplayName("Le rattrapage ne retire aucun média déjà présent")
    void thebackfillNeverRemovesAnything() {
        UUID cover = UUID.randomUUID();
        UUID extra = UUID.randomUUID();
        UUID fromGallery = UUID.randomUUID();
        Post post = Post.draft(AUTHOR, "Falaise", PostVisibility.PUBLIC, null,
                List.of(cover, extra), List.of());
        post.publish();

        post.addMissingMedia(List.of(cover, fromGallery));

        assertEquals(List.of(cover, extra, fromGallery), post.getMediaIds(),
                "l'existant garde sa place, le nouveau vient a la suite");
    }

    /** Une galerie vide ou nulle ne declenche aucune ecriture. */
    @Test
    @DisplayName("Une galerie absente ne déclenche aucune écriture")
    void anabsentGalleryWritesNothing() {
        Post post = Post.draft(AUTHOR, "Falaise", PostVisibility.PUBLIC, null, List.of(), List.of());

        assertFalse(post.addMissingMedia(List.of()));
        assertFalse(post.addMissingMedia(null));
    }

    /**
     * Chaque media est inspecte, pas seulement la couverture.
     *
     * <p>Lu dans la source : un media retire de media-service entre la creation
     * de l'evenement et sa publication ne doit pas atterrir sur une page
     * publique, et c'est un controle qu'il serait facile de perdre en passant de
     * un media a plusieurs.</p>
     */
    @Test
    @DisplayName("Chaque média de la galerie passe le contrôle d'éligibilité")
    void everyMediaIsInspected() throws IOException {
        Path source = Path.of("src", "main", "java", "com", "yeyamo_mobile", "api", "content_service",
                "application", "EventSocialDistributionTargetService.java");
        String body = Files.readString(source, StandardCharsets.UTF_8).lines()
                .filter(line -> !line.strip().startsWith("*") && !line.strip().startsWith("//"))
                .reduce("", (left, right) -> left + "\n" + right);

        assertTrue(body.contains("usableMedia(command)"),
                "le brouillon ne porte plus la seule couverture");
        assertTrue(body.contains("for (java.util.UUID mediaId : command.orderedMediaIds())"),
                "la galerie n'est pas parcourue");
        assertTrue(body.contains("eligibility.usableForSocialContent()"),
                "le controle d'eligibilite a disparu du parcours");
        assertFalse(body.contains("List.of(cover.mediaId())"),
                "la liste a un seul media est revenue");
    }
}
