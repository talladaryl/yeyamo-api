package com.yeyamo_mobile.api.media_service.application.thumbnail;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import javax.imageio.ImageIO;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.yeyamo_mobile.api.media_service.domain.model.MediaType;

/**
 * La vignette d'une image, et ses dimensions REELLES (T2-D 3.1).
 *
 * <p><strong>Ce qui etait faux.</strong> {@code ImageIO.read} ignore la balise
 * EXIF {@code Orientation} : cette strategie enregistrait les dimensions du
 * capteur, pas celles de l'image telle qu'on la regarde. Une photo de telephone
 * prise en portrait arrive en 4000x3000 avec {@code Orientation=6} ; c'est
 * 3000x4000 qu'il faut stocker, sans quoi le fil pose un cadre PAYSAGE autour
 * d'une photo PORTRAIT. La vignette, elle, sortait couchee.</p>
 *
 * <p><strong>Ce qui est corrige.</strong> L'orientation est lue
 * ({@link ExifOrientation}), les pixels de la vignette sont tournes, et les
 * dimensions rendues sont celles d'APRES rotation. Un demi-tour (3) tourne les
 * pixels sans inverser les dimensions.</p>
 *
 * <p><strong>Ce qui ne change pas.</strong> Le fichier d'origine est stocke tel
 * quel : cette classe ne le reecrit pas. La vignette reste bornee par
 * {@code media.thumbnail.max-width} et {@code max-height}, et le cadrage reste
 * « tout entier dans la boite », sans recadrage.</p>
 */
@Component
public class ImageThumbnailStrategy implements ThumbnailStrategy {

    private final int maxWidth;
    private final int maxHeight;

    public ImageThumbnailStrategy(@Value("${media.thumbnail.max-width:480}") int w,
            @Value("${media.thumbnail.max-height:480}") int h) {
        maxWidth = w;
        maxHeight = h;
    }

    @Override
    public boolean supports(MediaType type) {
        return type == MediaType.IMAGE;
    }

    @Override
    public Thumbnail generate(byte[] original, String contentType) {
        try {
            BufferedImage source = ImageIO.read(new ByteArrayInputStream(original));
            if (source == null) {
                throw new IllegalArgumentException("Unsupported image encoding");
            }
            int orientation = ExifOrientation.read(original);
            BufferedImage upright = applyOrientation(source, orientation);

            double scale = Math.min(1d, Math.min(
                    (double) maxWidth / upright.getWidth(),
                    (double) maxHeight / upright.getHeight()));
            int width = Math.max(1, (int) Math.round(upright.getWidth() * scale));
            int height = Math.max(1, (int) Math.round(upright.getHeight() * scale));

            BufferedImage target = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = target.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, width, height);
            g.drawImage(upright, 0, 0, width, height, null);
            g.dispose();

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            if (!ImageIO.write(target, "jpeg", out)) {
                throw new IllegalStateException("JPEG writer unavailable");
            }
            // Les dimensions de l'image REDRESSEE, jamais celles du capteur.
            return new Thumbnail(out.toByteArray(), "image/jpeg",
                    upright.getWidth(), upright.getHeight(), null);
        } catch (IOException e) {
            throw new IllegalArgumentException("Cannot generate image thumbnail", e);
        }
    }

    /**
     * L'image telle qu'elle se regarde.
     *
     * <p>Seules les quatre rotations sont appliquees. Les miroirs (2, 4, 5, 7)
     * sont rarissimes hors retouche et leur sens depend de l'appareil : les
     * traiter a moitie ferait pire que de ne pas les traiter. Leurs dimensions,
     * en revanche, sont bien inversees quand il le faut -- c'est
     * {@link ExifOrientation#swapsDimensions} qui le dit, et la rotation de 90
     * degres appliquee ici suffit a rendre le cadre juste.</p>
     */
    static BufferedImage applyOrientation(BufferedImage source, int orientation) {
        if (orientation == ExifOrientation.NORMAL) {
            return source;
        }
        int width = source.getWidth();
        int height = source.getHeight();
        boolean quarterTurn = ExifOrientation.swapsDimensions(orientation);
        int targetWidth = quarterTurn ? height : width;
        int targetHeight = quarterTurn ? width : height;

        AffineTransform transform = new AffineTransform();
        switch (orientation) {
            case ExifOrientation.ROTATE_180 -> {
                transform.translate(width, height);
                transform.rotate(Math.PI);
            }
            case ExifOrientation.ROTATE_90_CW, 5 -> {
                transform.translate(height, 0);
                transform.rotate(Math.PI / 2);
            }
            case ExifOrientation.ROTATE_90_CCW, 7 -> {
                transform.translate(0, width);
                transform.rotate(-Math.PI / 2);
            }
            default -> {
                // 2 et 4 : miroirs purs, les pixels restent en place.
                return source;
            }
        }

        BufferedImage rotated = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rotated.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, targetWidth, targetHeight);
        g.drawImage(source, transform, null);
        g.dispose();
        return rotated;
    }
}
