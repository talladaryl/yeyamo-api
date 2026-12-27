package com.yeyamo_mobile.api.media_service.application.thumbnail;

import com.yeyamo.security.hardening.media.ImageMetadataScrubber;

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
 * <p><strong>Ou vit le lecteur depuis AP 1.1.</strong> Dans
 * {@code security-hardening-starter}, parce que le retrait des metadonnees avant
 * stockage a besoin exactement du meme decoupage, et qu'il doit servir aussi a
 * partner-service. Cette classe garde son contrat et s'y adresse. Aucune
 * dependance nouvelle : le JDK n'expose pas la balise. Le format est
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


    private ExifOrientation() {
    }

    /**
     * L'orientation declaree par ces octets, ou {@link #NORMAL}.
     *
     * <p><strong>AP 1.1 : une seule implementation du lecteur EXIF.</strong> Le
     * decoupage du segment APP1 vivait ici ET il a fallu le meme pour retirer les
     * metadonnees avant stockage -- or ce nettoyage doit servir aussi a
     * partner-service, qui ne peut pas dependre de media-service. Le lecteur a donc
     * demenage dans {@code security-hardening-starter}, dont les deux services
     * dependent deja, et cette methode s'y adresse. Deux lecteurs d'EXIF auraient
     * diverge a la premiere correction.</p>
     *
     * <p>Le contrat ne change pas : meme valeur rendue, meme tolerance, et le
     * test {@code ImageDimensionsFollowExifOrientationTest} le verifie sur de
     * vraies images.</p>
     *
     * @param bytes le fichier d'origine, tel qu'il a ete envoye
     */
    public static int read(byte[] bytes) {
        return ImageMetadataScrubber.orientationOf(bytes);
    }

    /** Si largeur et hauteur doivent etre echangees pour cette orientation. */
    public static boolean swapsDimensions(int orientation) {
        // 5, 6, 7 et 8 sont les quatre quarts de tour, miroirs compris.
        return orientation >= 5 && orientation <= 8;
    }

}
