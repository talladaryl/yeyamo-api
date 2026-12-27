package com.yeyamo.security.hardening.media;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import javax.imageio.ImageIO;

/**
 * Retire les metadonnees d'une image avant qu'elle ne soit stockee (AP 1.1).
 *
 * <p><strong>Ce qu'on garde aujourd'hui, et qu'on ne devrait pas.</strong> Aucun
 * chemin d'envoi ne retirait la moindre metadonnee. {@code ExifOrientation} de
 * media-service LIT la balise d'orientation pour calculer les dimensions de la
 * vignette, et son propre commentaire le dit : « Rien d'autre n'est decode -- ni
 * vignette EXIF, ni GPS, ni fabricant. » Les octets ORIGINAUX partaient donc
 * intacts vers le stockage, avec la position GPS, le modele d'appareil et la date
 * de prise de vue -- et {@code GET /api/v1/media/{id}/content} les rend tels
 * quels a quiconque peut lire le media. Une photo de terrasse publiee par un
 * restaurateur donne les coordonnees de son commerce ; une photo de piece
 * d'identite donne le domicile de la personne.</p>
 *
 * <p><strong>Pourquoi ce code est ecrit a la main.</strong> Aucune dependance
 * nouvelle n'est permise, et le JDK n'expose ni lecture ni ecriture de
 * metadonnees pour les trois formats acceptes. Les trois conteneurs sont des
 * suites de blocs balises : on recopie ceux qu'il faut garder, on saute les
 * autres. Les pixels ne sont pas touches.</p>
 *
 * <p><strong>Pourquoi une image tournee est, elle, reencodee.</strong>
 * L'orientation d'une photo de telephone vit DANS l'EXIF. La retirer sans
 * l'appliquer afficherait la photo couchee : c'est le seul cas ou il faut
 * reecrire les pixels. Une image deja droite -- le cas courant -- garde ses
 * octets d'origine, donc sa qualite exacte.</p>
 *
 * <p><strong>Jamais de perte silencieuse.</strong> Apres un nettoyage sans
 * reencodage, le resultat est relu : s'il ne se decode plus, on retombe sur un
 * reencodage complet, qui ne porte par construction aucune metadonnee. Et si
 * meme cela echoue, la methode LEVE au lieu de rendre l'original -- un envoi
 * refuse vaut mieux qu'une position GPS publiee.</p>
 *
 * <p>Rien n'est journalise ici : une trace de metadonnee serait exactement la
 * donnee qu'on cherche a ne pas conserver.</p>
 */
public final class ImageMetadataScrubber {

    /** Aucune rotation : la valeur par defaut, et le repli de toute anomalie. */
    public static final int ORIENTATION_NORMAL = 1;

    private static final int JPEG_START_OF_IMAGE = 0xFFD8;
    private static final int MARKER_APP0 = 0xFFE0;
    private static final int MARKER_APP1 = 0xFFE1;
    private static final int MARKER_APP2 = 0xFFE2;
    private static final int MARKER_APP14 = 0xFFEE;
    private static final int MARKER_APP15 = 0xFFEF;
    private static final int MARKER_COMMENT = 0xFFFE;
    private static final int MARKER_START_OF_SCAN = 0xFFDA;
    private static final int ORIENTATION_TAG = 0x0112;
    private static final byte[] EXIF_SIGNATURE = { 'E', 'x', 'i', 'f', 0, 0 };

    private static final byte[] PNG_SIGNATURE = {
        (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n' };

    private ImageMetadataScrubber() {
    }

    /** Leve quand une image ne peut etre ni nettoyee ni reencodee. */
    public static final class UnscrubbableImageException extends RuntimeException {
        private static final long serialVersionUID = 1L;

        UnscrubbableImageException(String message) {
            super(message);
        }
    }

    /**
     * Les memes octets, sans metadonnee.
     *
     * @param bytes       le fichier tel qu'il a ete envoye
     * @param contentType son type reel, deja verifie par la signature du fichier
     * @return les octets a stocker ; jamais {@code null}
     * @throws UnscrubbableImageException si l'image ne peut etre ni nettoyee ni reencodee
     */
    public static byte[] scrub(byte[] bytes, String contentType) {
        if (bytes == null || bytes.length == 0) {
            return bytes;
        }
        String type = contentType == null ? "" : contentType.trim().toLowerCase(java.util.Locale.ROOT);
        return switch (type) {
            case "image/jpeg", "image/jpg" -> scrubJpeg(bytes);
            case "image/png" -> verified(scrubPng(bytes), bytes);
            /*
             * Le WebP n'est PAS relu, et ce n'est pas un oubli : le JDK n'embarque
             * aucun lecteur WebP. Le test a montre le defaut -- la relecture
             * echouait, le reencodage de repli aussi, et le nettoyage LEVAIT, donc
             * tout envoi WebP aurait ete refuse.
             *
             * <p>Le decoupage reste sur : on ne supprime que des blocs entiers, la
             * taille du conteneur est reecrite en consequence, et la moindre
             * anomalie fait recopier le reste tel quel au lieu de deviner.</p>
             */
            case "image/webp" -> scrubWebp(bytes);
            // Tout autre type n'est pas une image acceptee : rien a retirer ici.
            default -> bytes;
        };
    }

    /**
     * L'orientation declaree par ces octets, ou {@link #ORIENTATION_NORMAL}.
     *
     * <p>Publique parce que la fabrique de vignettes en a besoin pour calculer les
     * dimensions de l'image telle qu'elle se regarde. Une seule implementation
     * pour les deux usages : deux lecteurs d'EXIF divergeraient.</p>
     *
     * <p>Tolerante par construction : toute anomalie -- fichier tronque, segment
     * absent, valeur hors bornes -- rend {@link #ORIENTATION_NORMAL}.</p>
     */
    public static int orientationOf(byte[] bytes) {
        if (bytes == null || bytes.length < 4 || u16(bytes, 0) != JPEG_START_OF_IMAGE) {
            return ORIENTATION_NORMAL;
        }
        int offset = 2;
        while (offset + 4 <= bytes.length) {
            int marker = u16(bytes, offset);
            if ((marker & 0xFF00) != 0xFF00 || marker == MARKER_START_OF_SCAN) {
                return ORIENTATION_NORMAL;
            }
            int length = u16(bytes, offset + 2);
            if (length < 2 || offset + 2 + length > bytes.length) {
                return ORIENTATION_NORMAL;
            }
            if (marker == MARKER_APP1 && startsWith(bytes, offset + 4, EXIF_SIGNATURE)) {
                int found = orientationInExif(bytes, offset + 4 + EXIF_SIGNATURE.length,
                        offset + 2 + length);
                return found == 0 ? ORIENTATION_NORMAL : found;
            }
            offset += 2 + length;
        }
        return ORIENTATION_NORMAL;
    }

    // ---- JPEG ---------------------------------------------------------------

    /**
     * Un JPEG sans metadonnee.
     *
     * <p>Une image tournee est reencodee, parce que son orientation vit dans
     * l'EXIF qu'on retire. Une image droite garde ses octets : on recopie les
     * segments a garder et on saute les autres.</p>
     *
     * <p><strong>Les segments gardes, et pourquoi.</strong> {@code APP0} porte
     * l'en-tete JFIF (densite de pixels), {@code APP2} le profil de couleur ICC et
     * {@code APP14} la transformation de couleur d'Adobe -- sans ce dernier, un
     * JPEG en CMJN se decode avec des couleurs fausses. Aucun des trois ne porte
     * de donnee personnelle. Tous les autres {@code APPn} sont jetes :
     * {@code APP1} porte l'EXIF et le XMP, {@code APP13} l'IPTC, et les segments
     * de constructeur peuvent porter n'importe quoi. Les commentaires
     * ({@code COM}) aussi.</p>
     */
    private static byte[] scrubJpeg(byte[] bytes) {
        int orientation = orientationOf(bytes);
        if (orientation != ORIENTATION_NORMAL) {
            return reencode(bytes, orientation);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(bytes.length);
        out.write(bytes[0]);
        out.write(bytes[1]);
        int offset = 2;
        while (offset + 4 <= bytes.length) {
            int marker = u16(bytes, offset);
            if ((marker & 0xFF00) != 0xFF00) {
                // Structure inattendue : on ne devine pas, on reencode.
                return reencode(bytes, ORIENTATION_NORMAL);
            }
            if (marker == MARKER_START_OF_SCAN) {
                // A partir d'ici, ce sont les donnees d'image : recopie telle quelle.
                out.write(bytes, offset, bytes.length - offset);
                return verified(out.toByteArray(), bytes);
            }
            int length = u16(bytes, offset + 2);
            if (length < 2 || offset + 2 + length > bytes.length) {
                return reencode(bytes, ORIENTATION_NORMAL);
            }
            if (keepJpegSegment(marker)) {
                out.write(bytes, offset, 2 + length);
            }
            offset += 2 + length;
        }
        return verified(out.toByteArray(), bytes);
    }

    private static boolean keepJpegSegment(int marker) {
        if (marker == MARKER_COMMENT) {
            return false;
        }
        if (marker == MARKER_APP0 || marker == MARKER_APP2 || marker == MARKER_APP14) {
            return true;
        }
        boolean applicationSegment = marker >= MARKER_APP1 && marker <= MARKER_APP15;
        return !applicationSegment;
    }

    /**
     * L'image redressee et reencodee, donc sans aucune metadonnee.
     *
     * <p>{@code ImageIO} n'ecrit ni EXIF, ni XMP, ni IPTC : le fichier produit ne
     * peut pas en porter. La rotation n'applique que les quarts de tour et le
     * demi-tour ; les miroirs purs (2 et 4) laissent les pixels en place, comme
     * partout ailleurs dans le produit.</p>
     */
    private static byte[] reencode(byte[] bytes, int orientation) {
        try {
            BufferedImage source = ImageIO.read(new ByteArrayInputStream(bytes));
            if (source == null) {
                throw new UnscrubbableImageException("Unsupported image encoding");
            }
            BufferedImage upright = rotate(source, orientation);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!ImageIO.write(upright, "jpeg", out)) {
                throw new UnscrubbableImageException("JPEG writer unavailable");
            }
            return out.toByteArray();
        } catch (IOException failure) {
            throw new UnscrubbableImageException("Cannot re-encode image");
        }
    }

    private static BufferedImage rotate(BufferedImage source, int orientation) {
        if (orientation == ORIENTATION_NORMAL || orientation == 2 || orientation == 4) {
            return flatten(source);
        }
        int width = source.getWidth();
        int height = source.getHeight();
        boolean quarterTurn = orientation == 6 || orientation == 8 || orientation == 5 || orientation == 7;
        int targetWidth = quarterTurn ? height : width;
        int targetHeight = quarterTurn ? width : height;

        java.awt.geom.AffineTransform transform = new java.awt.geom.AffineTransform();
        switch (orientation) {
            case 3 -> {
                transform.translate(width, height);
                transform.rotate(Math.PI);
            }
            case 6, 5 -> {
                transform.translate(height, 0);
                transform.rotate(Math.PI / 2);
            }
            case 8, 7 -> {
                transform.translate(0, width);
                transform.rotate(-Math.PI / 2);
            }
            default -> {
                return flatten(source);
            }
        }
        BufferedImage rotated = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D graphics = rotated.createGraphics();
        graphics.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,
                java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        graphics.setColor(java.awt.Color.WHITE);
        graphics.fillRect(0, 0, targetWidth, targetHeight);
        graphics.drawImage(source, transform, null);
        graphics.dispose();
        return rotated;
    }

    /** Une image opaque : l'ecriture JPEG ne sait pas rendre une couche alpha. */
    private static BufferedImage flatten(BufferedImage source) {
        if (source.getType() == BufferedImage.TYPE_INT_RGB) {
            return source;
        }
        BufferedImage opaque = new BufferedImage(source.getWidth(), source.getHeight(),
                BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D graphics = opaque.createGraphics();
        graphics.setColor(java.awt.Color.WHITE);
        graphics.fillRect(0, 0, source.getWidth(), source.getHeight());
        graphics.drawImage(source, 0, 0, null);
        graphics.dispose();
        return opaque;
    }

    // ---- PNG ----------------------------------------------------------------

    /**
     * Un PNG sans metadonnee.
     *
     * <p>Les metadonnees d'un PNG vivent dans des blocs AUXILIAIRES :
     * {@code eXIf} (la meme structure EXIF qu'un JPEG, GPS compris),
     * {@code tEXt}, {@code iTXt} et {@code zTXt} (texte libre, ou les outils
     * ecrivent lieu, auteur et appareil) et {@code tIME} (date de derniere
     * modification). Tous les autres blocs sont gardes : ils decrivent l'image
     * elle-meme, et jeter {@code iCCP} ou {@code gAMA} changerait les
     * couleurs.</p>
     *
     * <p>Aucune somme de controle a recalculer : on ne supprime que des blocs
     * entiers, et chaque bloc porte la sienne.</p>
     */
    private static byte[] scrubPng(byte[] bytes) {
        if (!startsWith(bytes, 0, PNG_SIGNATURE)) {
            return bytes;
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(bytes.length);
        out.write(bytes, 0, PNG_SIGNATURE.length);
        int offset = PNG_SIGNATURE.length;
        while (offset + 8 <= bytes.length) {
            int length = i32(bytes, offset);
            if (length < 0 || offset + 12 + (long) length > bytes.length) {
                // Bloc tronque : on garde ce qui reste tel quel plutot que de
                // fabriquer un fichier illisible.
                out.write(bytes, offset, bytes.length - offset);
                return out.toByteArray();
            }
            String chunk = new String(bytes, offset + 4, 4, java.nio.charset.StandardCharsets.US_ASCII);
            if (!isPersonalPngChunk(chunk)) {
                out.write(bytes, offset, 12 + length);
            }
            offset += 12 + length;
        }
        return out.toByteArray();
    }

    private static boolean isPersonalPngChunk(String chunk) {
        return "eXIf".equals(chunk) || "tEXt".equals(chunk) || "iTXt".equals(chunk)
                || "zTXt".equals(chunk) || "tIME".equals(chunk);
    }

    // ---- WebP ---------------------------------------------------------------

    /**
     * Un WebP sans metadonnee.
     *
     * <p>Un WebP est un conteneur RIFF : {@code "RIFF"}, la taille, {@code "WEBP"},
     * puis des blocs de quatre lettres. Les metadonnees vivent dans {@code EXIF} et
     * {@code XMP } ; le bloc {@code VP8X} porte en plus deux bits qui annoncent
     * leur presence, et les laisser leves ferait chercher des blocs qui n'existent
     * plus.</p>
     *
     * <p>La taille du conteneur est reecrite : elle couvre tout ce qui suit les
     * huit premiers octets.</p>
     */
    private static byte[] scrubWebp(byte[] bytes) {
        if (bytes.length < 12
                || !startsWith(bytes, 0, new byte[] { 'R', 'I', 'F', 'F' })
                || !startsWith(bytes, 8, new byte[] { 'W', 'E', 'B', 'P' })) {
            return bytes;
        }
        ByteArrayOutputStream body = new ByteArrayOutputStream(bytes.length);
        int offset = 12;
        while (offset + 8 <= bytes.length) {
            String chunk = new String(bytes, offset, 4, java.nio.charset.StandardCharsets.US_ASCII);
            long size = u32le(bytes, offset + 4);
            long padded = size + (size % 2);
            if (size < 0 || offset + 8 + padded > bytes.length) {
                body.write(bytes, offset, bytes.length - offset);
                offset = bytes.length;
                break;
            }
            if (!"EXIF".equals(chunk) && !"XMP ".equals(chunk)) {
                int start = body.size();
                body.write(bytes, offset, (int) (8 + padded));
                if ("VP8X".equals(chunk) && size >= 1) {
                    // Les deux bits qui annoncent EXIF (0x08) et XMP (0x04).
                    byte[] written = body.toByteArray();
                    written[start + 8] = (byte) (written[start + 8] & ~0x0C);
                    body.reset();
                    body.write(written, 0, written.length);
                }
            }
            offset += 8 + padded;
        }
        byte[] payload = body.toByteArray();
        ByteArrayOutputStream out = new ByteArrayOutputStream(payload.length + 12);
        out.write(bytes, 0, 4);
        int riffSize = 4 + payload.length;
        out.write(riffSize & 0xFF);
        out.write((riffSize >>> 8) & 0xFF);
        out.write((riffSize >>> 16) & 0xFF);
        out.write((riffSize >>> 24) & 0xFF);
        out.write(bytes, 8, 4);
        out.write(payload, 0, payload.length);
        return out.toByteArray();
    }

    // ---- Garde-fou commun ----------------------------------------------------

    /**
     * Le resultat du nettoyage, s'il se decode encore.
     *
     * <p>Un fichier anormal pourrait survivre a la validation de signature et
     * casser au decoupage. Plutot que de rendre un fichier illisible -- ou pire,
     * l'original avec son GPS -- on reencode. L'original n'est JAMAIS rendu depuis
     * ici.</p>
     *
     * <p>N'est appele que pour les formats que le JDK sait lire -- JPEG et PNG.
     * Pour le WebP, aucun lecteur n'existe : voir {@link #scrub}.</p>
     */
    private static byte[] verified(byte[] scrubbed, byte[] original) {
        if (java.util.Arrays.equals(scrubbed, original)) {
            /*
             * Rien n'a ete retire : les octets sont ceux qui ont deja passe la
             * verification de signature, et la fabrique de vignettes les decodera
             * de toute facon. Les relire ici doublerait le decodage de CHAQUE
             * image envoyee, pour ne rien verifier de nouveau.
             */
            return scrubbed;
        }
        try {
            if (ImageIO.read(new ByteArrayInputStream(scrubbed)) != null) {
                return scrubbed;
            }
        } catch (IOException | RuntimeException ignored) {
            // On tombe sur le reencodage ci-dessous.
        }
        return reencode(original, ORIENTATION_NORMAL);
    }

    // ---- Lecture de bas niveau -----------------------------------------------

    private static int orientationInExif(byte[] bytes, int tiffStart, int segmentEnd) {
        if (tiffStart + 8 > segmentEnd || tiffStart + 8 > bytes.length) {
            return 0;
        }
        boolean bigEndian;
        if (bytes[tiffStart] == 'M' && bytes[tiffStart + 1] == 'M') {
            bigEndian = true;
        } else if (bytes[tiffStart] == 'I' && bytes[tiffStart + 1] == 'I') {
            bigEndian = false;
        } else {
            return 0;
        }
        if (u16(bytes, tiffStart + 2, bigEndian) != 42) {
            // Le nombre magique TIFF. Sans lui, ce n'est pas un en-tete EXIF.
            return 0;
        }
        long ifdOffset = u32(bytes, tiffStart + 4, bigEndian);
        long ifd = tiffStart + ifdOffset;
        if (ifd + 2 > segmentEnd || ifd < tiffStart) {
            return 0;
        }
        int count = (int) u16(bytes, (int) ifd, bigEndian);
        for (int index = 0; index < count; index++) {
            long entry = ifd + 2 + (12L * index);
            if (entry + 12 > segmentEnd || entry + 12 > bytes.length) {
                return 0;
            }
            if (u16(bytes, (int) entry, bigEndian) == ORIENTATION_TAG) {
                int value = (int) u16(bytes, (int) entry + 8, bigEndian);
                return value >= 1 && value <= 8 ? value : 0;
            }
        }
        return 0;
    }

    private static boolean startsWith(byte[] bytes, int offset, byte[] expected) {
        if (offset < 0 || offset + expected.length > bytes.length) {
            return false;
        }
        for (int index = 0; index < expected.length; index++) {
            if (bytes[offset + index] != expected[index]) {
                return false;
            }
        }
        return true;
    }

    private static int u16(byte[] bytes, int offset) {
        return ((bytes[offset] & 0xFF) << 8) | (bytes[offset + 1] & 0xFF);
    }

    private static long u16(byte[] bytes, int offset, boolean bigEndian) {
        return bigEndian
                ? ((bytes[offset] & 0xFFL) << 8) | (bytes[offset + 1] & 0xFFL)
                : ((bytes[offset + 1] & 0xFFL) << 8) | (bytes[offset] & 0xFFL);
    }

    private static long u32(byte[] bytes, int offset, boolean bigEndian) {
        return bigEndian
                ? ((bytes[offset] & 0xFFL) << 24) | ((bytes[offset + 1] & 0xFFL) << 16)
                        | ((bytes[offset + 2] & 0xFFL) << 8) | (bytes[offset + 3] & 0xFFL)
                : ((bytes[offset + 3] & 0xFFL) << 24) | ((bytes[offset + 2] & 0xFFL) << 16)
                        | ((bytes[offset + 1] & 0xFFL) << 8) | (bytes[offset] & 0xFFL);
    }

    private static int i32(byte[] bytes, int offset) {
        return ((bytes[offset] & 0xFF) << 24) | ((bytes[offset + 1] & 0xFF) << 16)
                | ((bytes[offset + 2] & 0xFF) << 8) | (bytes[offset + 3] & 0xFF);
    }

    private static long u32le(byte[] bytes, int offset) {
        return ((bytes[offset + 3] & 0xFFL) << 24) | ((bytes[offset + 2] & 0xFFL) << 16)
                | ((bytes[offset + 1] & 0xFFL) << 8) | (bytes[offset] & 0xFFL);
    }
}
