import type { ReactNode } from 'react';
import { Text, View, type StyleProp, type TextStyle } from 'react-native';
import { CertifiedBadge, type CertifiedBadgeSize } from './CertifiedBadge';
import { VerifiedBadge } from './VerifiedBadge';

/**
 * Un nom, et ses badges — toujours APRÈS lui (T2-D D1).
 *
 * <p><strong>Le défaut corrigé.</strong> `CertifiedBadge` était appelé
 * directement par 12 écrans, chacun plaçant le badge à la main et choisissant sa
 * taille : six valeurs différentes (11, 13, 14, 15, 17, 18) et, sur l'écran de
 * son propre profil, un badge placé **avant** le nom
 * (`(tabs)/profile.tsx:222`, dont le commentaire l'assumait). Il n'y avait
 * aucune raison pour que ces 12 endroits restent cohérents — et ils ne l'étaient
 * déjà plus.</p>
 *
 * <p>Ce composant est le seul endroit qui décide de l'ordre et de l'espacement.
 * Un écran passe un nom et deux booléens ; il ne place plus rien.</p>
 *
 * <p>Les deux badges coexistent, dans cet ordre : vérifié d'abord, certifié
 * ensuite. Ils ne disent pas la même chose — l'un marque un compte vérifié,
 * l'autre un dossier partenaire approuvé — et un compte peut porter les
 * deux.</p>
 */
export type NameWithBadgeProps = {
  name: string;
  /** Dossier partenaire approuvé : le sceau bleu. */
  certified?: boolean | null;
  /** Compte vérifié : la coche de `VerifiedBadge`. */
  verified?: boolean | null;
  /** Taille des badges ; le texte, lui, est porté par `textClassName`. */
  size?: CertifiedBadgeSize;
  textClassName?: string;
  textStyle?: StyleProp<TextStyle>;
  numberOfLines?: number;
  /** Ce qui suit les badges : une étiquette de rôle, une heure, un point. */
  children?: ReactNode;
};

/** La taille de la coche « vérifié », alignée sur celle du sceau. */
const VERIFIED_PIXELS: Record<CertifiedBadgeSize, number> = { sm: 14, md: 16, lg: 18 };

export function NameWithBadge({
  name,
  certified,
  verified,
  size = 'md',
  textClassName,
  textStyle,
  numberOfLines = 1,
  children,
}: NameWithBadgeProps) {
  return (
    <View className="flex-row items-center gap-1.5">
      <Text className={textClassName} style={textStyle} numberOfLines={numberOfLines}>
        {name}
      </Text>
      {verified ? <VerifiedBadge size={VERIFIED_PIXELS[size]} /> : null}
      {certified ? <CertifiedBadge size={size} /> : null}
      {children}
    </View>
  );
}
