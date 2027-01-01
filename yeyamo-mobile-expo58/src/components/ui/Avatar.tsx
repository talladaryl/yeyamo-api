import { useTypedT } from '@/features/language/useT';
import { View, Text } from 'react-native';
import { Image } from 'expo-image';
import { Feather } from '@expo/vector-icons';

/**
 * Les tailles nommees des avatars (C6b A2).
 *
 * <p>Elles evitent qu'un ecran invente son propre diametre : une photo de
 * profil a la meme taille partout ou elle joue le meme role.</p>
 */
export const AVATAR_SIZES = {
  /** Dans une liste serree : participants d'une sortie, pastilles empilees. */
  xs: 24,
  /** Un commentaire, une vue de story. */
  sm: 32,
  /** Une carte du fil, l'en-tete d'une publication. */
  md: 40,
  /** L'en-tete d'un profil. */
  lg: 64,
} as const;

export type AvatarSize = keyof typeof AVATAR_SIZES;

interface AvatarProps {
  uri?: string | null;
  displayName?: string | null;
  size?: number | AvatarSize;
  className?: string;
  /**
   * Compte supprime ou indisponible (X5) : une silhouette grise, sans photo
   * ni initiales. Les initiales de « Compte supprime » afficheraient « CS »
   * sur un fond colore, ce qui ressemblerait a une personne.
   */
  muted?: boolean;
}

export function Avatar({ uri, displayName, size = 'md', className = '', muted = false }: AvatarProps) {
  const translate = useTypedT();
  // C6b A2. Toujours un cercle : le rayon vient du STYLE, jamais d'une classe.
  // `expo-image` n'applique pas `className="rounded-full"`, et c'est ce qui
  // rendait carrees les photos des commentateurs ouvertes depuis le profil.
  const diameter = typeof size === 'number' ? size : AVATAR_SIZES[size];
  const name = displayName || '';
  const initials = name
    .split(' ')
    .slice(0, 2)
    .map((w) => w[0]?.toUpperCase() ?? '')
    .join('') || '?';

  if (muted) {
    return (
      <View
        style={{ width: diameter, height: diameter, borderRadius: diameter / 2, overflow: 'hidden' }}
        className={`items-center justify-center bg-[#9CA3AF] ${className}`}
        accessibilityLabel={translate('chat.accountUnavailable')}
      >
        <Feather name="user" size={diameter * 0.52} color="#F3F4F6" />
      </View>
    );
  }

  if (uri) {
    return (
      <Image
        source={{ uri }}
        style={{ width: diameter, height: diameter, borderRadius: diameter / 2, overflow: 'hidden' }}
        contentFit="cover"
        className={className}
        transition={200}
      />
    );
  }

  return (
    <View
      style={{ width: diameter, height: diameter, borderRadius: diameter / 2, overflow: 'hidden' }}
      className={`bg-[#7C3AED] items-center justify-center ${className}`}
    >
      <Text style={{ fontSize: diameter * 0.36 }} className="text-white font-semibold">
        {initials}
      </Text>
    </View>
  );
}
