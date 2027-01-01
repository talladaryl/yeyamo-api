package com.yeyamo.security.hardening.mail;

import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Le gabarit unique des e-mails YeYamo (AP 3.3).
 *
 * <p><strong>Ce qu'il y avait avant.</strong> Deux gabarits sans rapport l'un
 * avec l'autre. {@code auth-service.EmailService} ecrivait du HTML a la main,
 * avec un {@code <h1>} orange {@code #ff6b35} qui n'est la couleur d'aucun jeton
 * du theme -- la marque est rouge. {@code notification-service.EmailChannelSender}
 * n'envoyait QUE du texte brut : {@code helper.setText(notification.body(),
 * false)}, donc un courriel sans titre, sans bandeau, sans bouton.</p>
 *
 * <p><strong>Pourquoi ici.</strong> {@code security-hardening-starter} est le
 * SEUL module dont auth-service et notification-service dependent tous les deux.
 * L'autre solution etait de recopier le gabarit dans chaque service, ce qui le
 * ferait diverger au premier changement. Cette classe est purement statique :
 * elle n'ajoute rien au contexte Spring, exactement comme
 * {@code ImageMetadataScrubber}.</p>
 *
 * <p><strong>Structure, et pourquoi elle est en tableaux.</strong> Outlook rend
 * encore le HTML avec le moteur de Word : ni flexbox, ni grille, ni feuille de
 * style externe, ni {@code <style>} fiable. Tout est donc en
 * {@code <table role="presentation">} avec le CSS EN LIGNE, attribut par
 * attribut.</p>
 *
 * <p><strong>Couleurs.</strong> Chacune vient d'un jeton de
 * {@code src/constants/theme.ts}, nomme en commentaire a cote. Aucun degrade,
 * aucun emoji, rayon de 12 partout.</p>
 *
 * <p><strong>Contraste.</strong> Le bandeau porte {@code primary} et un texte de
 * 22 points en gras : 3,76:1, au-dessus du seuil de 3:1 des grands textes. Le
 * BOUTON, lui, porte un libelle de 15 points, donc un texte normal, qui exige
 * 4,5:1 -- {@code primary} n'y suffirait pas. Il prend donc le rouge plus profond
 * {@code colors.yeyamo.secondary}, a 4,83:1. Les deux rouges sont officiels, et
 * l'ecart lit comme une hierarchie : le bandeau pose la marque, le bouton appelle
 * l'action.</p>
 *
 * <p><strong>Echappement.</strong> Passer du texte brut au HTML cree un risque
 * qui n'existait pas : {@code bodyPreview} et {@code conversationTitle} sont
 * ECRITS PAR DES UTILISATEURS et arrivent dans le corps du message. Tout ce qui
 * entre ici passe donc par {@link #escape(String)}. Une balise ecrite dans un
 * message prive s'affiche, elle ne s'execute pas.</p>
 */
public final class YeyamoEmail {

    /* --- Jetons du theme, recopies depuis src/constants/theme.ts --- */

    /** {@code themeColors.light.primary} -- le rouge de la marque. */
    private static final String BRAND = "#EF4444";
    /** {@code colors.yeyamo.secondary} -- le rouge profond du bouton, 4,83:1 avec du blanc. */
    private static final String BRAND_DEEP = "#DC2626";
    /** {@code themeColors.light.onPrimary} -- ce qui se pose sur la marque. */
    private static final String ON_BRAND = "#FFFFFF";
    /** {@code themeColors.light.background} -- le fond de la page. */
    private static final String PAGE = "#F1F5F9";
    /** {@code themeColors.light.card} -- la carte du message. */
    private static final String CARD = "#FCFDFE";
    /** {@code themeColors.light.surface} -- le pied de page. */
    private static final String FOOT = "#F7F9FC";
    /** {@code themeColors.light.text} -- le titre. */
    private static final String TITLE = "#162033";
    /** {@code themeColors.light.textSecondary} -- le corps, 6,88:1 sur la carte. */
    private static final String BODY = "#4B5A70";
    /** {@code themeColors.light.textMuted} -- le pied, 4,99:1 sur sa surface. */
    private static final String MUTED = "#6B7A90";
    /** {@code themeColors.light.border} -- le filet au-dessus du pied. */
    private static final String BORDER = "#D8E2EC";
    /** {@code themeColors.light.accentSoft} -- le fond du code, 13,9:1 avec le titre. */
    private static final String HIGHLIGHT = "#FDE8E8";

    /** Le rayon minimal impose par la charte. */
    private static final String RADIUS = "12px";

    private static final String FONT = "Arial,Helvetica,sans-serif";

    private YeyamoEmail() {
    }

    /** Un bouton plat : un libelle et une adresse. */
    public record Button(String label, String url) {
    }

    /**
     * Ce qu'un e-mail YeYamo contient.
     *
     * <p><strong>Pourquoi {@code afterHighlight} existe.</strong> L'apercu statique
     * de {@code deploy/design/emails/} a montre le defaut : avec une seule liste de
     * paragraphes, le code a usage unique s'affichait APRES
     * « ce code expire dans 10 minutes » et apres la phrase d'avertissement.
     * Un courriel a code se lit « voici votre code : [CODE] », puis les consignes --
     * pas l'inverse. Ce qui vient AVANT le code va dans {@code paragraphs}, ce qui
     * vient APRES dans {@code afterHighlight}.</p>
     *
     * @param title          le titre, en haut du contenu
     * @param paragraphs     le contenu, un paragraphe par entree, AVANT le code
     * @param highlight      un code a usage unique, en grand et espace, ou {@code null}
     * @param afterHighlight les paragraphes qui suivent le code -- sa duree de
     *                       validite, l'avertissement
     * @param button         le bouton plat, ou {@code null}
     * @param footerNote     une ligne de pied propre a ce message, ou {@code null}
     */
    public record Content(String title, List<String> paragraphs, String highlight,
            List<String> afterHighlight, Button button, String footerNote) {

        public Content {
            if (title == null || title.isBlank()) {
                throw new IllegalArgumentException("title is required");
            }
            paragraphs = paragraphs == null ? List.of() : List.copyOf(paragraphs);
            afterHighlight = afterHighlight == null ? List.of() : List.copyOf(afterHighlight);
        }

        /** Le cas courant : un titre et un corps. */
        public static Content of(String title, String... paragraphs) {
            return new Content(title, List.of(paragraphs), null, List.of(), null, null);
        }

        /**
         * Un courriel a code : ce qui introduit le code, le code, puis les consignes.
         */
        public static Content code(String title, String intro, String code, String... after) {
            return new Content(title, List.of("Bonjour,", intro), code, List.of(after), null, null);
        }

        /** Tous les paragraphes, dans l'ordre de lecture. */
        public List<String> allParagraphs() {
            return Stream.concat(paragraphs.stream(), afterHighlight.stream()).toList();
        }
    }

    /**
     * Le message en HTML, pret a poser dans la partie {@code text/html}.
     *
     * <p>Toujours accompagne de {@link #text(Content)} dans un
     * {@code multipart/alternative} : un client qui refuse le HTML doit lire le
     * message, pas une page vide.</p>
     */
    public static String html(Content content) {
        return html(content, "fr");
    }

    public static String html(Content content, String language) {
        boolean english = "en".equals(language);
        StringBuilder out = new StringBuilder(2048);
        out.append("<!doctype html>")
           .append("<html lang=\"").append(english ? "en" : "fr").append("\"><head>")
           .append("<meta charset=\"utf-8\">")
           .append("<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
           .append("<title>").append(escape(content.title())).append("</title>")
           .append("</head>")
           .append("<body style=\"margin:0;padding:0;background-color:").append(PAGE).append(";\">")
           .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"")
           .append(" style=\"background-color:").append(PAGE).append(";\"><tr>")
           .append("<td align=\"center\" style=\"padding:24px 12px;\">")
           .append("<table role=\"presentation\" width=\"560\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"")
           .append(" style=\"width:560px;max-width:100%;background-color:").append(CARD)
           .append(";border-radius:").append(RADIUS).append(";\">");

        // Le bandeau : plat, uni, « YeYamo » en TEXTE -- pas une image, qu'un
        // client sur deux bloque par defaut.
        out.append("<tr><td style=\"background-color:").append(BRAND)
           .append(";padding:20px 24px;font-family:").append(FONT)
           .append(";font-size:22px;font-weight:bold;color:").append(ON_BRAND)
           .append(";border-radius:").append(RADIUS).append(" ").append(RADIUS).append(" 0 0;\">YeYamo</td></tr>");

        out.append("<tr><td style=\"padding:28px 24px 10px 24px;font-family:").append(FONT)
           .append(";font-size:20px;font-weight:bold;line-height:28px;color:").append(TITLE)
           .append(";\">").append(escape(content.title())).append("</td></tr>");

        for (String paragraph : content.paragraphs()) {
            out.append("<tr><td style=\"padding:0 24px 12px 24px;font-family:").append(FONT)
               .append(";font-size:15px;line-height:24px;color:").append(BODY)
               .append(";\">").append(escape(paragraph)).append("</td></tr>");
        }

        if (content.highlight() != null && !content.highlight().isBlank()) {
            out.append("<tr><td style=\"padding:6px 24px 14px 24px;\">")
               .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"><tr>")
               .append("<td align=\"center\" style=\"background-color:").append(HIGHLIGHT)
               .append(";border-radius:").append(RADIUS)
               .append(";padding:18px 12px;font-family:").append(FONT)
               .append(";font-size:34px;font-weight:bold;letter-spacing:10px;color:").append(TITLE)
               .append(";\">").append(escape(content.highlight())).append("</td></tr></table></td></tr>");
        }

        for (String paragraph : content.afterHighlight()) {
            out.append("<tr><td style=\"padding:0 24px 12px 24px;font-family:").append(FONT)
               .append(";font-size:15px;line-height:24px;color:").append(BODY)
               .append(";\">").append(escape(paragraph)).append("</td></tr>");
        }

        if (content.button() != null) {
            out.append("<tr><td style=\"padding:6px 24px 28px 24px;\">")
               .append("<table role=\"presentation\" cellpadding=\"0\" cellspacing=\"0\" border=\"0\"><tr>")
               .append("<td style=\"background-color:").append(BRAND_DEEP)
               .append(";border-radius:").append(RADIUS).append(";\">")
               .append("<a href=\"").append(escape(content.button().url()))
               .append("\" style=\"display:inline-block;padding:13px 26px;font-family:").append(FONT)
               .append(";font-size:15px;font-weight:bold;color:").append(ON_BRAND)
               .append(";text-decoration:none;border-radius:").append(RADIUS).append(";\">")
               .append(escape(content.button().label())).append("</a>")
               .append("</td></tr></table></td></tr>");
        } else {
            out.append("<tr><td style=\"padding:0 24px 18px 24px;\"></td></tr>");
        }

        out.append("<tr><td style=\"background-color:").append(FOOT)
           .append(";padding:20px 24px;border-top:1px solid ").append(BORDER)
           .append(";border-radius:0 0 ").append(RADIUS).append(" ").append(RADIUS)
           .append(";font-family:").append(FONT)
           .append(";font-size:12px;line-height:19px;color:").append(MUTED).append(";\">");
        if (content.footerNote() != null && !content.footerNote().isBlank()) {
            out.append(escape(content.footerNote())).append("<br><br>");
        }
        out.append(escape(english ? "YeYamo — discover Cameroon." : FOOTER_LINE_1)).append("<br>")
           .append(escape(english ? "To manage your messages, open YeYamo and go to Settings > Notifications." : FOOTER_LINE_2))
           .append("</td></tr>");

        out.append("</table></td></tr></table></body></html>");
        return out.toString();
    }

    private static final String FOOTER_LINE_1 =
            "YeYamo — découvrez le Cameroun.";
    private static final String FOOTER_LINE_2 =
            "Pour choisir les messages que vous recevez, ouvrez YeYamo, puis Paramètres > Notifications.";

    /**
     * Le meme message en texte brut, pour la partie {@code text/plain}.
     *
     * <p>Ce n'est pas le HTML depouille de ses balises : c'est une version ecrite
     * pour etre lue telle quelle, l'adresse du bouton en toutes lettres.</p>
     */
    public static String text(Content content) {
        return text(content, "fr");
    }

    public static String text(Content content, String language) {
        boolean english = "en".equals(language);
        StringBuilder out = new StringBuilder(512);
        out.append("YeYamo\n\n").append(content.title()).append("\n\n");
        for (String paragraph : content.paragraphs()) {
            out.append(paragraph).append("\n\n");
        }
        if (content.highlight() != null && !content.highlight().isBlank()) {
            out.append(spaced(content.highlight())).append("\n\n");
        }
        for (String paragraph : content.afterHighlight()) {
            out.append(paragraph).append("\n\n");
        }
        if (content.button() != null) {
            out.append(content.button().label()).append(" : ")
               .append(content.button().url()).append("\n\n");
        }
        out.append("--\n");
        if (content.footerNote() != null && !content.footerNote().isBlank()) {
            out.append(content.footerNote()).append("\n");
        }
        out.append(english ? "YeYamo — discover Cameroon." : FOOTER_LINE_1).append("\n").append(english ? "To manage your messages, open YeYamo and go to Settings > Notifications." : FOOTER_LINE_2).append("\n");
        return out.toString();
    }

    /** « 123456 » devient « 1 2 3 4 5 6 » : un code se lit chiffre par chiffre. */
    private static String spaced(String code) {
        StringBuilder out = new StringBuilder(code.length() * 2);
        for (int index = 0; index < code.length(); index++) {
            if (index > 0) out.append(' ');
            out.append(code.charAt(index));
        }
        return out.toString();
    }

    /**
     * Rend un texte inoffensif dans du HTML.
     *
     * <p>Les cinq caracteres qui comptent. {@code &} d'abord, sinon on
     * re-echapperait les entites qu'on vient d'ecrire.</p>
     */
    static String escape(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    /** Vrai si ce texte contient un emoji, ce que la charte interdit. */
    public static boolean containsEmoji(String value) {
        if (value == null) return false;
        return value.codePoints().anyMatch(point ->
                (point >= 0x1F300 && point <= 0x1FAFF)
                        || (point >= 0x2600 && point <= 0x27BF)
                        || point == 0xFE0F);
    }

    /** La langue d'un e-mail, pour choisir le texte. Tout sauf l'anglais vaut francais. */
    public static boolean isEnglish(String locale) {
        return locale != null && locale.toLowerCase(Locale.ROOT).startsWith("en");
    }
}
