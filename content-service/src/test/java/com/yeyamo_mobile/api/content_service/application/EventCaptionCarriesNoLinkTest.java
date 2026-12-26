package com.yeyamo_mobile.api.content_service.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * H2 2.2 - La publication automatique d'un evenement ne porte aucun lien.
 *
 * <p><strong>Ou etait le lien.</strong> Nulle part dans le code : ni
 * content-service a la creation -- {@code socialCaption()} rendait la description
 * telle quelle --, ni le mobile a l'affichage, qui rend {@code post.caption}
 * verbatim. L'URL vient de la description que l'organisateur a SAISIE. Le fil n'a
 * pourtant pas a la montrer : son bouton d'action mene a la page de l'evenement,
 * et une URL en clair y est au mieux inutile, au pire une sortie vers une
 * billetterie que YeYamo ne verifie pas.</p>
 *
 * <p>La page de l'evenement, elle, garde sa description entiere : ce test ne
 * porte que sur la copie publiee dans le fil.</p>
 */
class EventCaptionCarriesNoLinkTest {

    @Test
    @DisplayName("Une URL complete est retiree, le reste du texte est garde")
    void aFullUrlIsRemovedAndTheRestIsKept() {
        String caption = caption("Concert Tayc au Palais des sports.\nBillets : https://billetterie.example.cm/tayc");

        assertEquals("Concert Tayc au Palais des sports.\nBillets :", caption, "seule l'URL part");
        assertFalse(caption.contains("http"));
        assertTrue(caption.contains("Palais des sports"));
    }

    @Test
    @DisplayName("Les trois formes de lien qui se tapent vraiment sont retirees")
    void theThreeFormsThatPeopleActuallyTypeAreRemoved() {
        for (String link : List.of(
                "https://example.cm/page",
                "http://example.cm",
                "www.example.cm",
                "example.cm/billets")) {
            String caption = caption("Venez nombreux " + link + " merci");
            assertFalse(caption.contains("example"), "lien non retire : " + link);
            assertTrue(caption.startsWith("Venez nombreux"), link);
            assertTrue(caption.endsWith("merci"), link);
        }
    }

    /**
     * Un domaine SANS chemin n'est pas traite comme un lien.
     *
     * <p>Sans cette limite, « Rendez-vous a 18h. Merci. » perdrait « 18h. Merci »
     * -- le point suivi de lettres ressemble a un domaine. Mieux vaut laisser
     * passer « example.cm » seul que mutiler une phrase.</p>
     */
    @Test
    @DisplayName("Une phrase ordinaire n'est jamais mutilee")
    void anOrdinarySentenceIsNeverMutilated() {
        assertEquals("Rendez-vous a 18h. Merci.", caption("Rendez-vous a 18h. Merci."));
        assertEquals("Entree 2.500 FCFA, sur place.", caption("Entree 2.500 FCFA, sur place."));
        assertEquals("Soiree a Douala. Ambiance garantie.", caption("Soiree a Douala. Ambiance garantie."));
    }

    /** Une adresse e-mail n'est pas un lien : l'organisateur la donne pour qu'on l'ecrive. */
    @Test
    @DisplayName("Une adresse e-mail reste intacte")
    void anEmailAddressIsLeftAlone() {
        String caption = caption("Infos : contact@exemple.cm");
        assertTrue(caption.contains("contact@exemple.cm"));
    }

    /**
     * Une ligne qui n'etait QUE le lien ne laisse pas sa puce derriere elle.
     */
    @Test
    @DisplayName("Une puce videe de son lien disparait avec lui")
    void abulletEmptiedOfItsLinkDisappearsWithIt() {
        String caption = caption("Au programme :\n- Tayc\n- https://example.cm/tayc\n- Locko");

        assertEquals("Au programme :\n- Tayc\n\n- Locko", caption);
        assertFalse(caption.contains("http"));
    }

    /**
     * Une description reduite a un lien retombe sur le titre.
     *
     * <p>Une publication sans aucune legende serait pire qu'un titre seul.</p>
     */
    @Test
    @DisplayName("Une description qui n'etait qu'un lien retombe sur le titre")
    void aDescriptionThatWasOnlyALinkFallsBackToTheTitle() {
        assertEquals("Concert Tayc", captionOf("Concert Tayc", "https://example.cm/tayc"));
        assertEquals("Concert Tayc", captionOf("Concert Tayc", "   www.example.cm   "));
    }

    /** Un titre lui-meme reduit a un lien ne donne pas de legende du tout. */
    @Test
    @DisplayName("Sans rien d'autre qu'un lien, il n'y a pas de legende")
    void withNothingButALinkThereIsNoCaption() {
        assertNull(captionOf("https://example.cm", "https://example.cm/tayc"));
    }

    @Test
    @DisplayName("Une description absente ou vide reste sans legende, comme avant")
    void anAbsentDescriptionBehavesAsBefore() {
        assertEquals("Concert Tayc", captionOf("Concert Tayc", null));
        assertEquals("Concert Tayc", captionOf("Concert Tayc", "   "));
        assertNull(captionOf(null, null));
    }

    // ---- outillage -------------------------------------------------------

    private static String caption(String description) {
        return captionOf("Concert Tayc", description);
    }

    private static String captionOf(String title, String description) {
        return new EventPublishedSocialCommand(
                UUID.randomUUID(), UUID.randomUUID(), "57", title, description,
                Instant.parse("2026-12-29T18:00:00Z"), Instant.parse("2026-12-29T23:00:00Z"),
                true, UUID.randomUUID(), true, false, "CM", "fr", "correlation", "EVENT")
                .socialCaption();
    }
}
