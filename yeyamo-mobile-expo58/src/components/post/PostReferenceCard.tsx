import { useAppLanguage } from '@/features/language/useT';
import { Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { Feather } from '@expo/vector-icons';
import { useThemeStore } from '@/features/theme/theme.store';
import { postReferenceCard, type PostReferenceInput } from '@/features/post/post-reference';

/**
 * La carte plate « Associé à », sous le média (C6c L3).
 *
 * <p>Elle dit le type, le titre quand le serveur l'a figé, et ce qu'un appui
 * ouvre : « Voir la recette », « Voir le lieu »… L'appui mène à l'écran de
 * détail qui existe déjà. Un élément qu'on ne sait pas ouvrir donne une carte
 * SANS action, qui dit « Contenu indisponible » : la publication annonce un
 * lien, donc le taire serait mentir, et l'ouvrir sur du vide aussi.</p>
 *
 * <p>Couleurs plates, bordure, rayon 12, aucun dégradé, icône Feather.</p>
 */

export interface PostReferenceCardProps extends PostReferenceInput {
  /** Marges extérieures posées par l'écran appelant. */
  className?: string;
  /**
   * `surface` : la carte d'un écran clair ou sombre selon le thème — la page de
   * détail. `overlay` : posée SUR le média, comme le reste du panneau du fil,
   * qui est toujours sur fond noir quel que soit le thème.
   */
  variant?: 'surface' | 'overlay';
}

export function PostReferenceCard({ className, variant = 'surface', ...reference }: PostReferenceCardProps) {
  const colors = useThemeStore((state) => state.colors);
  const router = useRouter();
  const language = useAppLanguage();
  const card = postReferenceCard(reference, language);
  if (!card) return null;

  const overlay = variant === 'overlay';
  const tones = overlay
    ? { shell: 'rgba(255, 255, 255, 0.12)', border: 'rgba(255, 255, 255, 0.18)', icon: 'rgba(255, 255, 255, 0.14)', text: '#FFFFFF', muted: 'rgba(255, 255, 255, 0.65)', action: '#FFFFFF' }
    : { shell: colors.card, border: colors.border, icon: colors.elevated, text: colors.text, muted: colors.textSecondary, action: colors.primary };

  const body = (
    <View className="flex-row items-center gap-3">
      <View className="h-10 w-10 items-center justify-center rounded-xl" style={{ backgroundColor: tones.icon }}>
        <Feather name={card.icon as never} size={18} color={card.unavailable ? tones.muted : tones.text} />
      </View>
      <View className="flex-1">
        <Text className="text-xs font-semibold uppercase" style={{ color: tones.muted }}>
          {card.typeLabel}
        </Text>
        <Text className="text-sm font-semibold" numberOfLines={1} style={{ color: card.unavailable ? tones.muted : tones.text }}>
          {card.unavailable ? card.unavailableLabel : card.title ?? card.typeLabel}
        </Text>
      </View>
      {card.unavailable ? null : (
        <View className="flex-row items-center gap-1">
          <Text className="text-xs font-semibold" style={{ color: tones.action }}>{card.action}</Text>
          <Feather name="chevron-right" size={16} color={tones.action} />
        </View>
      )}
    </View>
  );

  const shell = `rounded-xl border px-3 py-3 ${className ?? ''}`.trim();
  const style = { backgroundColor: tones.shell, borderColor: tones.border };

  if (card.unavailable) {
    return (
      <View className={shell} style={style} accessibilityLabel={`${card.typeLabel} : ${card.unavailableLabel}`}>
        {body}
      </View>
    );
  }

  return (
    <TouchableOpacity
      onPress={() => router.push(card.href as never)}
      activeOpacity={0.8}
      className={shell}
      style={style}
      accessibilityRole="button"
      accessibilityLabel={`${card.action}${card.title ? ` : ${card.title}` : ''}`}
    >
      {body}
    </TouchableOpacity>
  );
}
