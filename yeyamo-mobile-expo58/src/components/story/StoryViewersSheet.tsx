import { ActivityIndicator, Text, TouchableOpacity, View } from 'react-native';
import { Image } from 'expo-image';
import { Feather } from '@expo/vector-icons';
import { CertifiedBadge } from '@/components/ui/CertifiedBadge';
import { YeyamoModal } from '@/components/ui/YeyamoModal';
import { useStoryViewers } from '@/features/story/useStory';
import { useThemeStore } from '@/features/theme/theme.store';
import { getUserMessage } from '@/services/api/errors';
import type { EntityId } from '@/types/api.types';
import { formatRelativeDuration } from '@/utils/datetime';

/**
 * Qui a vu ma story (C5 K4).
 *
 * <p>Ouverte depuis le lecteur, et seulement sur sa propre story. La liste est
 * paginee par curseur : « Voir plus » demande la page suivante, car la feuille
 * partagee fait deja defiler son contenu et deux defilements imbriques se
 * disputent le geste.</p>
 */

export interface StoryViewersSheetProps {
  visible: boolean;
  storyId: EntityId | undefined;
  onClose: () => void;
}

export function StoryViewersSheet({ visible, storyId, onClose }: StoryViewersSheetProps) {
  const colors = useThemeStore((state) => state.colors);
  const viewers = useStoryViewers(storyId, visible);
  const rows = viewers.data?.pages.flatMap((page) => page.viewers) ?? [];
  const total = viewers.data?.pages[0]?.totalCount ?? 0;
  const title = total > 0 ? `Vues (${total})` : 'Vues';

  return (
    <YeyamoModal visible={visible} onClose={onClose} title={title}>
      {viewers.isPending ? (
        <View className="items-center py-8"><ActivityIndicator color={colors.primary} /></View>
      ) : null}

      {!viewers.isPending && viewers.isError ? (
        <View className="gap-3 py-6">
          <Text className="text-sm leading-5" style={{ color: colors.textSecondary }}>
            {getUserMessage(viewers.error)}
          </Text>
          <TouchableOpacity
            onPress={() => { void viewers.refetch(); }}
            accessibilityRole="button"
            accessibilityLabel="Réessayer"
            className="self-start rounded-xl border px-4 py-2"
            style={{ borderColor: colors.border }}
          >
            <Text className="text-xs font-semibold" style={{ color: colors.text }}>Réessayer</Text>
          </TouchableOpacity>
        </View>
      ) : null}

      {!viewers.isPending && !viewers.isError && rows.length === 0 ? (
        <View className="items-center gap-2 py-8">
          <Feather name="eye-off" size={22} color={colors.textMuted} />
          <Text className="text-sm" style={{ color: colors.textSecondary }}>Personne n’a encore vu cette story.</Text>
        </View>
      ) : null}

      {rows.map((viewer) => (
        <View key={viewer.authUserId} className="flex-row items-center gap-3 py-3">
          {viewer.avatarUrl ? (
            <Image source={{ uri: viewer.avatarUrl }} style={{ width: 40, height: 40, borderRadius: 20 }} contentFit="cover" />
          ) : (
            <View className="h-10 w-10 items-center justify-center rounded-full" style={{ backgroundColor: colors.elevated }}>
              <Feather name="user" size={18} color={colors.textMuted} />
            </View>
          )}
          <View className="flex-1">
            <View className="flex-row items-center gap-1">
              <Text numberOfLines={1} className="text-sm font-semibold" style={{ color: colors.text }}>
                {viewer.displayName}
              </Text>
              {viewer.certified ? <CertifiedBadge size={11} /> : null}
            </View>
            <Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }}>
              {formatRelativeDuration(viewer.viewedAt)}
            </Text>
          </View>
        </View>
      ))}

      {viewers.hasNextPage ? (
        <TouchableOpacity
          onPress={() => { void viewers.fetchNextPage(); }}
          disabled={viewers.isFetchingNextPage}
          accessibilityRole="button"
          accessibilityLabel="Voir plus de vues"
          className="mt-2 items-center rounded-xl border py-3"
          style={{ borderColor: colors.border, opacity: viewers.isFetchingNextPage ? 0.6 : 1 }}
        >
          {viewers.isFetchingNextPage
            ? <ActivityIndicator color={colors.primary} />
            : <Text className="text-xs font-semibold" style={{ color: colors.text }}>Voir plus</Text>}
        </TouchableOpacity>
      ) : null}
    </YeyamoModal>
  );
}
