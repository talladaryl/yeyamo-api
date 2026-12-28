package com.yeyamo_mobile.api.media_service.application.video;

import java.util.Locale;
import java.util.Set;

import com.yeyamo_mobile.api.media_service.application.MediaException;
import com.yeyamo_mobile.api.media_service.application.VideoProbe;

/**
 * Ce qu'une video doit etre pour etre lisible par tout le monde (partie 5).
 *
 * <p><strong>Le probleme, et pourquoi il ne se voit pas.</strong> Les iPhone
 * filment en HEVC (H.265) par defaut depuis iOS 11. De nombreux telephones
 * Android ne savent pas le decoder. Une video HEVC acceptee telle quelle
 * s'affiche donc, chez une partie des gens, comme un rectangle noir : pas
 * d'erreur, pas de message, rien a signaler au support. C'est le pire genre de
 * panne.</p>
 *
 * <p><strong>Le codec ne se devine pas depuis le conteneur.</strong> Un fichier
 * {@code .mp4} porte aussi bien du H.264 que du HEVC ou de l'AV1, et les octets
 * magiques ne disent que la boite {@code ftyp}. Seul ffprobe sait.</p>
 *
 * <p><strong>Aucun reencodage.</strong> Reencoder une video de 100 Mo prend des
 * minutes de processeur, bloquerait l'envoi, et degraderait l'image. Le choix est
 * donc de REFUSER, avec un message qui dit quoi faire -- et de regler le probleme
 * a la source, dans le selecteur du mobile, qui demande desormais un export en
 * H.264.</p>
 *
 * <p><strong>Pourquoi la regle vaut pour TOUTE video, et pas seulement pour
 * celles des evenements.</strong> Une video de publication illisible sur la
 * moitie des Android est exactement le meme defaut. Les limites de duree et de
 * poids sont deja partagees entre une publication et la couverture d'un evenement
 * ({@code video-limits.ts} cote mobile : \u00ab une regle recopiee est une regle qui
 * diverge \u00bb). Celle-ci suit le meme principe.</p>
 *
 * <p><strong>Et le conteneur, alors ?</strong> La consigne demande mp4 ou mov. La
 * regle de codec s'en charge SEULE : un WebM porte du VP8, du VP9 ou de l'AV1, et
 * un Matroska de l'AV1 -- aucun n'est du H.264, donc tous sont refuses ici, avec
 * un message qui parle du format plutot que du codec. Une regle de moins a tenir,
 * et aucune faille entre les deux.</p>
 */
public final class EventVideoPolicy {

    /** Le seul codec video accepte. {@code h264} est le nom que ffprobe emploie. */
    private static final String ACCEPTED_VIDEO_CODEC = "h264";

    /**
     * Les codecs audio acceptes, et l'absence d'audio.
     *
     * <p>{@code aac} est ce que produisent les deux plateformes. {@code mp3} est
     * ajoute parce qu'il se lit partout et qu'une video venue d'un montage ancien
     * peut en porter ; le refuser n'apporterait rien.</p>
     */
    private static final Set<String> ACCEPTED_AUDIO_CODECS = Set.of("aac", "mp3");

    /**
     * Les codecs qu'on nomme dans le message, parce qu'ils sont frequents.
     *
     * <p>Dire \u00ab votre video est en HEVC \u00bb aide ; dire \u00ab codec non pris en charge \u00bb
     * n'aide pas.</p>
     */
    private static final Set<String> KNOWN_CONTAINERS_WITHOUT_H264 =
            Set.of("vp8", "vp9", "av1", "theora");

    private final long maxDurationSeconds;

    public EventVideoPolicy(long maxDurationSeconds) {
        this.maxDurationSeconds = Math.max(1, maxDurationSeconds);
    }

    /**
     * Verifie une video sondee.
     *
     * <p><strong>Une sonde vide ne bloque PAS l'envoi.</strong> ffprobe peut etre
     * absent de l'image, expirer, ou ne rien comprendre au fichier.
     * {@code VideoProbe} rend alors {@code Optional.empty()}, et refuser a ce
     * moment-la reviendrait a casser tous les envois de video le jour ou ffprobe
     * tombe. La verification est une amelioration, pas un point de passage
     * obligatoire : c'est un choix assume, et il est teste.</p>
     *
     * @throws MediaException si le codec ou la duree sont refuses
     */
    public void validate(VideoProbe.Probe probe) {
        if (probe == null) {
            return;
        }
        validateCodec(probe.videoCodec(), probe.audioCodec());
        validateDuration(probe.durationSeconds());
    }

    private void validateCodec(String videoCodec, String audioCodec) {
        if (videoCodec == null || videoCodec.isBlank()) {
            // ffprobe n'a pas su le dire : on ne refuse pas sur une ignorance.
            return;
        }
        String codec = videoCodec.toLowerCase(Locale.ROOT);
        if (!ACCEPTED_VIDEO_CODEC.equals(codec)) {
            throw new MediaException("EVENT_VIDEO_CODEC_UNSUPPORTED", messageForVideoCodec(codec));
        }
        if (audioCodec != null && !audioCodec.isBlank()
                && !ACCEPTED_AUDIO_CODECS.contains(audioCodec.toLowerCase(Locale.ROOT))) {
            throw new MediaException("EVENT_VIDEO_CODEC_UNSUPPORTED",
                    "La bande son de cette vidéo est dans un format que tous les téléphones ne "
                            + "lisent pas. Réenregistrez-la depuis votre galerie, ou publiez-la sans le son.");
        }
    }

    /**
     * Le message de refus : il dit QUOI FAIRE, pas seulement ce qui ne va pas.
     *
     * <p>Trois cas, parce que la marche a suivre n'est pas la meme. Pour une
     * video HEVC venue d'un iPhone, le reglage existe et il faut le nommer. Pour
     * un WebM, c'est le format du fichier qu'il faut changer.</p>
     */
    private static String messageForVideoCodec(String codec) {
        if ("hevc".equals(codec) || "h265".equals(codec)) {
            return "Cette vidéo est enregistrée en HEVC, un format que tous les téléphones ne "
                    + "lisent pas. Sur iPhone, ouvrez Réglages, Appareil photo, Formats, puis "
                    + "choisissez « Plus compatible », et refilmez-la.";
        }
        if (KNOWN_CONTAINERS_WITHOUT_H264.contains(codec)) {
            return "Ce format de vidéo n'est pas pris en charge. Choisissez une vidéo au format "
                    + "MP4 ou MOV, enregistrée par votre téléphone.";
        }
        return "Le format de cette vidéo n'est pas pris en charge. Choisissez une vidéo "
                + "enregistrée par votre téléphone, au format MP4 ou MOV.";
    }

    private void validateDuration(Long seconds) {
        if (seconds == null) {
            return;
        }
        if (seconds > maxDurationSeconds) {
            throw new MediaException("EVENT_VIDEO_TOO_LONG",
                    "Cette vidéo dure " + seconds + " secondes. La limite est de "
                            + maxDurationSeconds + " secondes.");
        }
    }
}
