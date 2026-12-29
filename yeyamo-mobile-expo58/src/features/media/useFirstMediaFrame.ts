import { useMemo } from 'react';
import { mediaFrame, hasUsableDimensions, type MediaFrame } from '@/features/feed/media-frame';
import { useMediaAttachment } from '@/features/media/media.hooks';
import { useMeasuredMediaSize } from '@/features/media/useMeasuredMediaSize';

/**
 * Le cadre d'un carrousel, pose sur la proportion reelle du PREMIER media (F1.1).
 *
 * <p><strong>Une seule regle de cadre, partagee.</strong> F1.1 demande que la page
 * d'un evenement, celle d'un lieu, celle d'une offre et le detail d'une
 * publication posent leur cadre de la MEME facon. Avant, chacune faisait autrement :
 * la page d'une offre appelait `mediaFrame` SANS dimensions
 * (`(offers)/[id].tsx`), donc toujours le repli 4:5 avec `contain` -- d'ou les
 * grandes bandes vides au-dessus et au-dessous d'un paysage, et sur les cotes
 * d'un portrait, qui est exactement la preuve P2. La couverture d'un evenement,
 * elle, posait une hauteur fixe de 280 points.</p>
 *
 * <p><strong>Le PREMIER media decide, et lui seul.</strong> Un carrousel a un seul
 * cadre : prendre celui de la page courante le ferait changer de taille a chaque
 * glissement, ce qui ferait sauter tout ce qui est en dessous. La couverture est
 * en position 0, donc c'est elle qui decide.</p>
 *
 * <p><strong>Deux sources de dimensions, dans cet ordre.</strong> D'abord celles
 * que media-service a enregistrees (orientation EXIF et ffprobe deja
 * appliquees), lues par `useMediaAttachment` et gardees une heure. Si elles
 * manquent, le client MESURE l'en-tete du fichier. Entre les deux, le repli 4:5
 * s'applique -- qui est aussi la borne la plus haute depuis F1.1, donc la
 * correction ne peut qu'elargir le cadre et la page ne remonte jamais sous le
 * doigt.</p>
 *
 * <p>Aucune requete quand il n'y a pas de media : `useMediaAttachment` est
 * desactive sur un identifiant vide, et la mesure ne part pas sans adresse.</p>
 */
export function useFirstMediaFrame({
  mediaId,
  url,
  frameWidth,
  visibleHeight,
}: {
  /** L'identifiant du PREMIER media du carrousel, ou `null`. */
  mediaId: string | null | undefined;
  /** Son adresse, pour la mesure de repli. */
  url: string | null | undefined;
  frameWidth: number;
  visibleHeight: number;
}): MediaFrame & { isVideo: boolean } {
  const attachment = useMediaAttachment(mediaId).data;

  const serverKnows = hasUsableDimensions(attachment?.width, attachment?.height);
  // La mesure ne part QUE si le serveur n'a rien : c'est le chemin rare.
  const measured = useMeasuredMediaSize(url, Boolean(mediaId) && !serverKnows);

  const width = serverKnows ? attachment?.width : measured?.width;
  const height = serverKnows ? attachment?.height : measured?.height;

  return useMemo(
    () => ({
      ...mediaFrame({ width, height, frameWidth, visibleHeight }),
      isVideo: attachment?.type === 'video',
    }),
    [attachment?.type, frameWidth, height, visibleHeight, width],
  );
}
