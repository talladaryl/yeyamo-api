package com.yeyamo.security.hardening.mail;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Locale;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * AP 3.3 - Le gabarit d'e-mail respecte la charte, et n'execute rien.
 *
 * <p><strong>Ce qu'il y avait.</strong> Deux gabarits sans rapport : du HTML
 * ecrit a la main dans auth-service, avec un titre orange {@code #ff6b35} qui
 * n'est le jeton d'aucun theme, et RIEN dans notification-service, qui envoyait
 * du texte brut.</p>
 *
 * <p><strong>Le risque cree par le passage au HTML.</strong> Le corps d'une
 * notification contient du texte ecrit par des utilisateurs -- l'apercu d'un
 * message prive, le nom d'un groupe. En texte brut, aucun probleme. En HTML, une
 * balise ecrite dans un message deviendrait du balisage. C'est pour cela que le
 * premier test ci-dessous existe.</p>
 */
class EmailTemplateIsFlatAndSafeTest {

    /**
     * Le test qui compte le plus.
     *
     * <p>Un apercu de message prive contenant du HTML doit s'AFFICHER, pas
     * s'executer. Le chemin est reel : {@code EmailChannelSender} pose
     * {@code notification.body()} dans un paragraphe, et ce corps vient du modele
     * <code>{{actorName}} : {{bodyPreview}}</code>.</p>
     */
    @Test
    @DisplayName("un message contenant du HTML est affiche, pas execute")
    void userWrittenHtmlIsShownNotRun() {
        String hostile = "<script>alert(1)</script> et <img src=x onerror=alert(2)>";
        String html = YeyamoEmail.html(YeyamoEmail.Content.of("Nouveau message", hostile));

        /*
         * Ce qui rend une injection inoffensive, ce n'est PAS l'absence des mots
         * « script » ou « onerror » -- ils restent la, en toutes lettres, et c'est
         * normal : ils sont devenus du TEXTE. C'est l'absence de leurs delimiteurs
         * de balise. Une premiere version de ce test cherchait « onerror=alert »
         * et tombait a tort sur le texte echappe.
         */
        assertFalse(html.contains("<script>"), "une balise script a survecu dans le corps");
        assertFalse(html.contains("<img"), "une balise img a survecu, donc son onerror s'executerait");
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt;"),
                "le texte doit rester lisible, echappe");
        assertTrue(html.contains("&lt;img src=x onerror=alert(2)&gt;"),
                "la seconde balise doit s'afficher telle quelle, inerte");
    }

    @Test
    @DisplayName("un titre hostile est echappe aussi, y compris dans l'element title")
    void aHostileTitleIsEscapedEverywhere() {
        String html = YeyamoEmail.html(YeyamoEmail.Content.of("</title><script>x</script>", "Corps."));

        assertFalse(html.contains("<script>"));
        assertTrue(html.contains("&lt;/title&gt;"));
    }

    @Test
    @DisplayName("l'adresse d'un bouton est echappee : pas d'evasion d'attribut")
    void aButtonUrlCannotBreakOutOfItsAttribute() {
        String html = YeyamoEmail.html(new YeyamoEmail.Content("Titre", List.of("Corps."), null, List.of(),
                new YeyamoEmail.Button("Ouvrir", "https://x\" onclick=\"alert(1)"), null));

        assertFalse(html.contains("onclick=\"alert"), "l'adresse s'est echappee de son attribut");
        assertTrue(html.contains("&quot;"));
    }

    @Test
    @DisplayName("aucun degrade, aucun emoji, et le rayon vaut 12")
    void theTemplateIsFlat() {
        String html = YeyamoEmail.html(new YeyamoEmail.Content("Titre", List.of("Corps."), "123456", List.of(),
                new YeyamoEmail.Button("Ouvrir", "https://yeyamo.test/a"), "Note de pied."));

        String lower = html.toLowerCase(Locale.ROOT);
        assertFalse(lower.contains("gradient"), "la charte interdit les degrades");
        assertFalse(lower.contains("box-shadow"), "un fond plat n'a pas d'ombre portee");
        assertFalse(YeyamoEmail.containsEmoji(html), "la charte interdit les emojis");
        assertTrue(html.contains("border-radius:12px"), "le rayon minimal est de 12");
        assertFalse(html.contains("border-radius:8px"));
        assertFalse(html.contains("border-radius:4px"));
    }

    /**
     * Tableaux et CSS en ligne : c'est ce qu'exige le moteur de rendu d'Outlook,
     * qui est celui de Word -- ni flexbox, ni grille, ni feuille de style.
     */
    @Test
    @DisplayName("la mise en page est en tableaux, avec le CSS en ligne")
    void theLayoutIsTablesWithInlineCss() {
        String html = YeyamoEmail.html(YeyamoEmail.Content.of("Titre", "Corps."));

        assertTrue(html.contains("<table role=\"presentation\""), "la mise en page doit etre en tableaux");
        assertFalse(html.contains("<style"), "aucune feuille de style : Outlook l'ignore");
        assertFalse(html.contains("display:flex"), "flexbox n'est pas rendu par Outlook");
        assertFalse(html.contains("display:grid"));
        assertFalse(html.contains("class="), "les classes n'ont aucun effet sans feuille de style");
        assertTrue(html.contains("style=\""), "le CSS doit etre en ligne");
    }

    @Test
    @DisplayName("le bandeau porte YeYamo en texte, pas en image")
    void theBannerCarriesTheNameAsText() {
        String html = YeyamoEmail.html(YeyamoEmail.Content.of("Titre", "Corps."));

        assertTrue(html.contains(">YeYamo</td>"), "le nom doit etre du texte dans le bandeau");
        assertFalse(html.contains("<img"), "une image de bandeau est bloquee par un client sur deux");
    }

    @Test
    @DisplayName("le titre, le contenu et le pied de page sont tous presents")
    void titleBodyAndFooterAreAllThere() {
        String html = YeyamoEmail.html(YeyamoEmail.Content.of("Reservation confirmee",
                "C'est confirme.", "Bon sejour."));

        assertTrue(html.contains("Reservation confirmee"));
        assertTrue(html.contains("C&#39;est confirme."));
        assertTrue(html.contains("Bon sejour."));
        assertTrue(html.contains("Param"), "le pied doit renvoyer vers Parametres > Notifications");
        assertTrue(html.contains("Notifications"));
    }

    /**
     * Le code a usage unique : grand et espace, dans les deux versions.
     *
     * <p>Un code se recopie chiffre par chiffre. En HTML c'est
     * {@code letter-spacing} ; en texte brut, ou cette propriete n'existe pas, ce
     * sont de vraies espaces.</p>
     */
    @Test
    @DisplayName("le code a usage unique est grand et espace")
    void theOneTimeCodeIsLargeAndSpaced() {
        YeyamoEmail.Content content = YeyamoEmail.Content.code("Votre code de verification",
                "Voici votre code :", "483915", "Ce code expire dans 10 minutes.");

        String html = YeyamoEmail.html(content);
        assertTrue(html.contains("letter-spacing:10px"), "le code doit etre espace");
        assertTrue(html.contains("font-size:34px"), "le code doit etre grand");
        assertTrue(html.contains(">483915</td>"));

        String text = YeyamoEmail.text(content);
        assertTrue(text.contains("4 8 3 9 1 5"),
                "la version texte doit espacer le code a la main : " + text);
    }

    /**
     * La version texte n'est pas le HTML depouille.
     *
     * <p>Elle doit se lire telle quelle, l'adresse du bouton en toutes lettres, et
     * ne contenir aucune balise ni aucune entite -- un {@code &amp;amp;} dans un
     * courriel texte est une faute visible.</p>
     */
    @Test
    @DisplayName("la version texte se lit telle quelle")
    void thePlainTextVersionReadsOnItsOwn() {
        String text = YeyamoEmail.text(new YeyamoEmail.Content("Titre",
                List.of("Premier paragraphe.", "Second paragraphe."), null, List.of(),
                new YeyamoEmail.Button("Ouvrir YeYamo", "https://yeyamo.test/a"), null));

        assertTrue(text.startsWith("YeYamo"));
        assertTrue(text.contains("Premier paragraphe."));
        assertTrue(text.contains("Second paragraphe."));
        assertTrue(text.contains("https://yeyamo.test/a"), "l'adresse doit etre lisible en toutes lettres");
        assertFalse(text.contains("<"), "aucune balise dans la version texte");
        assertFalse(text.contains("&amp;"), "aucune entite HTML dans la version texte");
        assertFalse(text.contains("&#39;"));
    }

    @Test
    @DisplayName("le gabarit est en francais, et bascule en anglais sur demande")
    void theTemplateIsFrenchAndKnowsEnglish() {
        assertTrue(YeyamoEmail.html(YeyamoEmail.Content.of("Titre", "Corps.")).contains("lang=\"fr\""));
        assertTrue(YeyamoEmail.isEnglish("en"));
        assertTrue(YeyamoEmail.isEnglish("en-GB"));
        assertFalse(YeyamoEmail.isEnglish("fr"));
        assertFalse(YeyamoEmail.isEnglish(null));
    }

    /**
     * Le vieux gabarit portait {@code #ff6b35}, un orange qui n'est le jeton
     * d'aucun theme. La marque YeYamo est rouge.
     */
    @Test
    @DisplayName("aucune couleur hors des jetons du theme")
    void everyColourComesFromTheTheme() {
        String html = YeyamoEmail.html(new YeyamoEmail.Content("Titre", List.of("Corps."), "123456", List.of(),
                new YeyamoEmail.Button("Ouvrir", "https://yeyamo.test/a"), null));

        assertFalse(html.toLowerCase(Locale.ROOT).contains("#ff6b35"),
                "l'orange du vieux gabarit est revenu");
        for (String token : List.of("#EF4444", "#DC2626", "#FFFFFF", "#F1F5F9", "#FCFDFE",
                "#F7F9FC", "#162033", "#4B5A70", "#6B7A90", "#D8E2EC", "#FDE8E8")) {
            assertTrue(html.contains(token), "le jeton " + token + " a disparu du gabarit");
        }
        // Et aucune autre couleur que celles-la.
        java.util.regex.Matcher colours = java.util.regex.Pattern.compile("#[0-9a-fA-F]{6}\\b").matcher(html);
        java.util.Set<String> allowed = java.util.Set.of("#EF4444", "#DC2626", "#FFFFFF", "#F1F5F9",
                "#FCFDFE", "#F7F9FC", "#162033", "#4B5A70", "#6B7A90", "#D8E2EC", "#FDE8E8");
        while (colours.find()) {
            assertTrue(allowed.contains(colours.group().toUpperCase(Locale.ROOT)),
                    "couleur hors jetons : " + colours.group());
        }
    }
}
