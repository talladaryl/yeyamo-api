package com.yeyamo_mobile.api.media_service.application.thumbnail;

/**
 * L'orientation EXIF d'une image JPEG (T2-D 3.1).
 *
 * <p><strong>Le defaut.</strong> {@code ImageIO.read} IGNORE la balise
 * {@code Orientation}. {@code ImageThumbnailStrategy} enregistrait donc les
 * dimensions du capteur, et non celles de l'image telle qu'elle se regarde :
 * une photo de telephone prise en portrait arrive en 4000x3000 avec
 * {@code Orientation=6}, et c'est 3000x4000 qu'il faut stocker. Le fil, qui
 * calcule son cadre sur ces dimensions, posait un cadre paysage autour d'une
 * photo portrait.</p>
 *
 * <p><strong>Pourquoi ce lecteur est ecrit ici.</strong> Aucune dependance
 * nouvelle n'est permise, et le JDK n'expose pas la balise. Le format est
 * stable et la lecture tient en une passe : on cherche le segment APP1
 * « Exif\0\0 », on lit l'ordre des octets de son en-tete TIFF, puis la balise
 * {@code 0x0112} dans la premiere IFD. Rien d'autre n'est decode -- ni vignette
 * EXIF, ni GPS, ni fabricant.</p>
 *
 * <p><strong>Tolerant par construction.</strong> Toute anomalie -- fichier
 * tronque, segment absent, valeur hors bornes -- rend {@link #NORMAL}. Une
 * orientation illisible ne doit jamais empecher un envoi : la photo s'affichera
 * comme avant, pas moins bien.</p>
 */
public final class ExifOrientation {

    /** Aucune rotation : la valeur par defaut, et le repli de toute anomalie. */
    public static final int NORMAL = 1;

    /** Demi-tour. Les dimensions NE sont PAS inversees. */
    public static final int ROTATE_180 = 3;

    /** Quart de tour horaire. Largeur et hauteur s'inversent. */
    public static final int ROTATE_90_CW = 6;

    /** Quart de tour antihoraire. Largeur et hauteur s'inversent. */
    public static final int ROTATE_90_CCW = 8;

    private static final int JPEG_START_OF_IMAGE = 0xFFD8;
    private static final int MARKER_APP1 = 0xFFE1;
    private static final int MARKER_START_OF_SCAN = 0xFFDA;
    private static final int ORIENTATION_TAG = 0x0112;
    private static final byte[] EXIF_SIGNATURE = {'E', 'x', 'i', 'f', 0, 0};

    private ExifOrientation() {
    }

    /**
     * L'orientation declaree par ces octets, ou {@link #NORMAL}.
     *
     * @param bytes le fichier d'origine, tel qu'il a ete envoye
     */
    public static int read(byte[] bytes) {
        if (bytes == null || bytes.length < 4) {
            return NORMAL;
        }
        if (u16(bytes, 0) != JPEG_START_OF_IMAGE) {
            // Ni JPEG, donc pas d'EXIF a cet endroit : PNG et WebP n'en portent
            // pas dans ce format, et le reste n'est pas une image.
            return NORMAL;
        }
        int offset = 2;
        while (offset + 4 <= bytes.length) {
            int marker = u16(bytes, offset);
            if ((marker & 0xFF00) != 0xFF00 || marker == MARKER_START_OF_SCAN) {
                // Les donnees compressees commencent : il n'y a plus de segment.
                return NORMAL;
            }
            int length = u16(bytes, offset + 2);
            if (length < 2) {
                return NORMAL;
            }
            if (marker == MARKER_APP1 && startsWithExif(bytes, offset + 4)) {
                int orientation = readFromTiff(bytes, offset + 4 + EXIF_SIGNATURE.length,
                        Math.min(bytes.length, offset + 2 + length));
                return orientation;
            }
            offset += 2 + length;
        }
        return NORMAL;
    }

    /** Si largeur et hauteur doivent etre echangees pour cette orientation. */
    public static boolean swapsDimensions(int orientation) {
        // 5, 6, 7 et 8 sont les quatre quarts de tour, miroirs compris.
        return orientation >= 5 && orientation <= 8;
    }

    private static boolean startsWithExif(byte[] bytes, int at) {
        if (at + EXIF_SIGNATURE.length > bytes.length) {
            return false;
        }
        for (int index = 0; index < EXIF_SIGNATURE.length; index++) {
            if (bytes[at + index] != EXIF_SIGNATURE[index]) {
                return false;
            }
        }
        return true;
    }

    /**
     * La balise {@code Orientation} dans l'en-tete TIFF du segment.
     *
     * <p>{@code tiffStart} est l'origine des decalages du format : toutes les
     * adresses d'une IFD sont relatives a ce point, et non au debut du
     * fichier.</p>
     */
    private static int readFromTiff(byte[] bytes, int tiffStart, int limit) {
        if (tiffStart + 8 > limit) {
            return NORMAL;
        }
        boolean bigEndian;
        int byteOrder = u16(bytes, tiffStart);
        if (byteOrder == 0x4D4D) {
            bigEndian = true;
        } else if (byteOrder == 0x4949) {
            bigEndian = false;
        } else {
            return NORMAL;
        }
        if (value16(bytes, tiffStart + 2, bigEndian) != 42) {
            return NORMAL;
        }
        long ifdOffset = value32(bytes, tiffStart + 4, bigEndian);
        int ifd = (int) (tiffStart + ifdOffset);
        if (ifd < tiffStart || ifd + 2 > limit) {
            return NORMAL;
        }
        int entries = value16(bytes, ifd, bigEndian);
        for (int index = 0; index < entries; index++) {
            int entry = ifd + 2 + index * 12;
            if (entry + 12 > limit) {
                return NORMAL;
            }
            if (value16(bytes, entry, bigEndian) != ORIENTATION_TAG) {
                continue;
            }
            // La valeur d'un SHORT tient dans les quatre octets de l'entree,
            // alignee au debut quel que soit l'ordre des octets.
            int orientation = value16(bytes, entry + 8, bigEndian);
            return orientation >= 1 && orientation <= 8 ? orientation : NORMAL;
        }
        return NORMAL;
    }

    private static int u16(byte[] bytes, int at) {
        if (at + 2 > bytes.length) {
            return -1;
        }
        return ((bytes[at] & 0xFF) << 8) | (bytes[at + 1] & 0xFF);
    }

    private static int value16(byte[] bytes, int at, boolean bigEndian) {
        if (at + 2 > bytes.length) {
            return -1;
        }
        int first = bytes[at] & 0xFF;
        int second = bytes[at + 1] & 0xFF;
        return bigEndian ? (first << 8) | second : (second << 8) | first;
    }

    private static long value32(byte[] bytes, int at, boolean bigEndian) {
        if (at + 4 > bytes.length) {
            return -1;
        }
        long a = bytes[at] & 0xFFL;
        long b = bytes[at + 1] & 0xFFL;
        long c = bytes[at + 2] & 0xFFL;
        long d = bytes[at + 3] & 0xFFL;
        return bigEndian ? (a << 24) | (b << 16) | (c << 8) | d : (d << 24) | (c << 16) | (b << 8) | a;
    }
}
