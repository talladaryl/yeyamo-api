import { useState } from 'react';
import { Text, View, type StyleProp, type ViewStyle } from 'react-native';
import { Image, type ImageContentFit, type ImageStyle } from 'expo-image';
import { Icon } from '@/components/ui/Icon';
import { traceMediaRuntime } from '@/features/media/media.runtime-trace';
import { useTypedT as useT } from '@/features/language/useT';

/**
 * L'affichage d'un média de YeYamo. Un seul composant, partout.
 *
 * <p>C6b M3. Trois rendus différents mémorisaient leur échec dans un état React
 * qui ne repartait jamais : {@code CarouselImagePage.failed},
 * {@code PublicationGridItem.fallback} et le poster d'une vidéo. Une liste
 * recyclée garde l'instance du composant et lui donne un AUTRE média : l'échec
 * du précédent restait affiché pour le suivant, et plus rien ne revenait sans
 * fermer l'application. C'est ce qui explique des miniatures absentes alors que
 * le serveur répond bien (302 puis 200 image/jpeg).</p>
 *
 * <p>Ici, l'état est indexé sur le média : dès que l'identifiant ou l'adresse
 * change, la tentative repart de zéro. Un échec n'est donc jamais définitif --
 * il dure le temps d'un affichage, pas celui d'une session.</p>
 */

export type MediaImageKind = 'content' | 'thumbnail';

export interface MediaImageProps {
  /** L'identifiant du média : il sert de clé d'état et de trace, jamais d'URL. */
  mediaId: string;
  /** L'adresse à charger. Absente, la vue indisponible s'affiche directement. */
  uri?: string | null;
  /** Essayée une seule fois si la première échoue (vignette -> original). */
  fallbackUri?: string | null;
  kind?: MediaImageKind;
  /** Affichée pendant le chargement, sans jamais remplacer l'image. */
  placeholderUri?: string | null;
  /** Le meme style sert a l'image et au fond plat de la vue indisponible. */
  style?: StyleProp<ImageStyle>;
  contentFit?: ImageContentFit;
  /** L'icône Feather de la vue indisponible. */
  icon?: string;
  iconSize?: number;
  /** Affiche sous l'icone quand la place le permet (carte du fil). */
  label?: string;
  accessibilityLabel?: string;
  /** Le fond plat de la vue indisponible. */
  unavailableBackground?: string;
  transition?: number;
}

const UNAVAILABLE_BACKGROUND = '#1F1F1F';
const UNAVAILABLE_ICON = '#9CA3AF';

/**
 * Le CHEMIN d'une adresse, sans hôte ni paramètre.
 *
 * <p>Une adresse signée de seau privé porte sa signature en paramètre : elle ne
 * doit apparaître dans aucun journal. Le chemin suffit à identifier la route en
 * cause.</p>
 */
export function mediaPathOf(uri?: string | null): string {
  if (!uri) return '';
  return uri.replace(/^[a-z]+:\/\/[^/]+/i, '').split('?')[0];
}

export function MediaImage({
  mediaId,
  uri,
  fallbackUri,
  kind = 'content',
  placeholderUri,
  style,
  contentFit = 'cover',
  icon = 'image',
  iconSize = 24,
  label,
  accessibilityLabel,
  unavailableBackground = UNAVAILABLE_BACKGROUND,
  transition,
}: MediaImageProps) {
  const t = useT();
  const key = `${mediaId}|${uri ?? ''}|${fallbackUri ?? ''}`;
  const [attempt, setAttempt] = useState(() => ({ key, source: uri ?? fallbackUri ?? null, failed: false }));

  // Le média a changé : on repart de zéro, sans attendre un démontage. C'est le
  // réglage d'état pendant le rendu recommandé par React pour une prop qui
  // change, et c'est lui qui empêche un échec de survivre au recyclage.
  if (attempt.key !== key) {
    setAttempt({ key, source: uri ?? fallbackUri ?? null, failed: false });
  }

  const source = attempt.key === key ? attempt.source : uri ?? fallbackUri ?? null;
  const failed = attempt.key === key && attempt.failed;

  if (!source || failed) {
    return (
      <View
        style={[style as StyleProp<ViewStyle>, { backgroundColor: unavailableBackground, alignItems: 'center', justifyContent: 'center' }]}
        accessibilityRole="image"
        accessibilityLabel={accessibilityLabel ?? t('media.mediaUnavailable')}
      >
        <Icon library="feather" name={icon} size={iconSize} color={UNAVAILABLE_ICON} />
        {label ? <Text className="mt-2 text-center text-sm" style={{ color: UNAVAILABLE_ICON }}>{label}</Text> : null}
      </View>
    );
  }

  return (
    <Image
      source={{ uri: source }}
      placeholder={placeholderUri ? { uri: placeholderUri } : undefined}
      placeholderContentFit="cover"
      // La clé de recyclage d'expo-image : elle vide la vue native quand la
      // ligne est réutilisée pour un autre média.
      recyclingKey={key}
      cachePolicy="memory-disk"
      style={style}
      contentFit={contentFit}
      transition={transition}
      accessibilityLabel={accessibilityLabel}
      onError={() => {
        const retryWithFallback = Boolean(fallbackUri) && source !== fallbackUri;
        traceMediaRuntime('MEDIA_IMAGE_LOAD_ERROR', {
          mediaId,
          kind,
          // Le CHEMIN seulement : jamais de jeton, jamais de paramètre signé.
          path: mediaPathOf(source),
          retrying: retryWithFallback,
        });
        setAttempt(retryWithFallback
          ? { key, source: fallbackUri ?? null, failed: false }
          : { key, source, failed: true });
      }}
    />
  );
}
