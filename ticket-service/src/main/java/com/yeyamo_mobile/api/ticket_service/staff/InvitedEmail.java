package com.yeyamo_mobile.api.ticket_service.staff;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;

/**
 * L'adresse invitee, normalisee puis empreintee (T2-D 5.1).
 *
 * <p><strong>Pourquoi une empreinte.</strong> Le cahier demande de garder
 * « l'e-mail normalise ». La normalisation est bien celle du cahier, mais c'est
 * son empreinte qui est conservee : la comparaison a la creation d'un compte
 * marche a l'identique -- on empreinte l'adresse recue et on compare --, alors
 * qu'une copie de la table ne donne plus aucune liste d'adresses invitees.
 * L'adresse en clair n'est utile qu'a l'instant d'envoyer le courriel, et le
 * service l'a deja a ce moment-la.</p>
 *
 * <p><strong>La normalisation, et ses limites.</strong> Espaces retires,
 * minuscules. Rien d'autre : retirer les points d'un nom Gmail ou ce qui suit un
 * {@code +} ferait correspondre des adresses que le fournisseur considere comme
 * differentes chez d'autres hebergeurs, et deux personnes distinctes pourraient
 * alors se voir attribuer la meme invitation. Mieux vaut ne pas correspondre que
 * correspondre a tort.</p>
 *
 * <p>Classe pure : aucune entree/sortie, donc verifiable telle quelle.</p>
 */
public final class InvitedEmail {

    private InvitedEmail() {
    }

    /** L'adresse telle qu'on la compare : espaces retires, minuscules. */
    public static String normalize(String email) {
        if (email == null) {
            return "";
        }
        return email.strip().toLowerCase(Locale.ROOT);
    }

    /**
     * L'empreinte SHA-256 de l'adresse normalisee, en hexadecimal minuscule.
     *
     * @return une chaine vide quand l'adresse est vide, pour qu'aucune
     *   correspondance ne puisse jamais se faire sur du vide
     */
    public static String hash(String email) {
        String normalized = normalize(email);
        if (normalized.isEmpty()) {
            return "";
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(normalized.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte value : bytes) {
                hex.append(Character.forDigit((value >> 4) & 0xF, 16));
                hex.append(Character.forDigit(value & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            // SHA-256 est exige de toute implementation Java.
            throw new IllegalStateException("SHA-256 indisponible", impossible);
        }
    }
}
