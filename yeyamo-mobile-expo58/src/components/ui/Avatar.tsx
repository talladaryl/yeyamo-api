import { View, Text } from 'react-native';
import { Image } from 'expo-image';
import { Feather } from '@expo/vector-icons';

interface AvatarProps {
  uri?: string | null;
  displayName?: string | null;
  size?: number;
  className?: string;
  /**
   * Compte supprime ou indisponible (X5) : une silhouette grise, sans photo
   * ni initiales. Les initiales de « Compte supprime » afficheraient « CS »
   * sur un fond colore, ce qui ressemblerait a une personne.
   */
  muted?: boolean;
}

export function Avatar({ uri, displayName, size = 40, className = '', muted = false }: AvatarProps) {
  const name = displayName || '';
  const initials = name
    .split(' ')
    .slice(0, 2)
    .map((w) => w[0]?.toUpperCase() ?? '')
    .join('') || '?';

  if (muted) {
    return (
      <View
        style={{ width: size, height: size, borderRadius: size / 2 }}
        className={`items-center justify-center bg-[#9CA3AF] ${className}`}
        accessibilityLabel="Compte indisponible"
      >
        <Feather name="user" size={size * 0.52} color="#F3F4F6" />
      </View>
    );
  }

  if (uri) {
    return (
      <Image
        source={{ uri }}
        style={{ width: size, height: size, borderRadius: size / 2 }}
        contentFit="cover"
        className={className}
        transition={200}
      />
    );
  }

  return (
    <View
      style={{ width: size, height: size, borderRadius: size / 2 }}
      className={`bg-[#7C3AED] items-center justify-center ${className}`}
    >
      <Text style={{ fontSize: size * 0.36 }} className="text-white font-semibold">
        {initials}
      </Text>
    </View>
  );
}
