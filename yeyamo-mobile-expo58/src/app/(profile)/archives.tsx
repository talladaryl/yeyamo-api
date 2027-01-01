import { useTypedT } from '@/features/language/useT';
import { useCallback, useState } from 'react';
import { Alert, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { useRouter } from 'expo-router';
import { Ionicons } from '@expo/vector-icons';
import { Icon } from '@/components/ui/Icon';
import { MediaImage } from '@/components/media/MediaImage';
import { mediaContentUrl } from '@/services/api/contracts';
import { useUserArchivedPublications } from '@/features/profile/useProfile';
import { useOwnPostActions } from '@/features/post/usePost';
import { useThemeStore } from '@/features/theme/theme.store';
import { getUserMessage } from '@/services/api/errors';
import { formatPostDate } from '@/utils/datetime';
import type { UserPublication } from '@/features/profile/types';

/**
 * Les archives de son propre profil (C6c X3).
 *
 * <p>Une publication archivée a quitté le profil public et le fil : elle n'est
 * visible que par son auteur, ici. « Désarchiver » la remet exactement où elle
 * était — content-service réémet `content.post.published`, que le Feed sait
 * déjà lire.</p>
 *
 * <p>Une liste, et non la grille du profil : chaque ligne porte son propre
 * bouton, et une grille de vignettes n'en laisse pas la place. Couleurs plates,
 * rayon 12, aucun dégradé.</p>
 */
export default function ArchivesScreen() {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const { data: archived, isLoading } = useUserArchivedPublications();
  const { archive } = useOwnPostActions();
  const [busyId, setBusyId] = useState<string | null>(null);

  const unarchive = useCallback((publication: UserPublication) => {
    const postId = String(publication.id);
    setBusyId(postId);
    archive.mutate({ postId, archived: false }, {
      onSettled: () => setBusyId(null),
      onError: (error: unknown) => Alert.alert(translate('profile.couldntUnarchive'), getUserMessage(error)),
    });
  }, [translate, archive]);

  return (
    <SafeAreaView className="flex-1" style={{ backgroundColor: colors.background }} edges={['top']}>
      <View className="border-b px-4 py-3" style={{ borderColor: colors.borderSoft }}>
        <View className="flex-row items-center justify-between">
          <TouchableOpacity onPress={() => router.back()} className="-ml-2 p-2" accessibilityLabel={translate('common.back')}>
            <Ionicons name="chevron-back" size={24} color={colors.text} />
          </TouchableOpacity>
          <Text className="text-xl font-bold" style={{ color: colors.text }}>{translate('profile.archivedItems')}</Text>
          <View className="w-10" />
        </View>
      </View>

      <ScrollView className="flex-1" showsVerticalScrollIndicator={false} contentContainerStyle={{ padding: 16 }}>
        {isLoading ? (
          <View className="items-center justify-center py-12">
            <Text style={{ color: colors.textSecondary }}>{translate('auth.partnerScreen.loadingShort')}</Text>
          </View>
        ) : archived?.length ? (
          archived.map((publication) => (
            <View
              key={String(publication.id)}
              className="mb-3 flex-row items-center gap-3 rounded-xl p-3"
              style={{ backgroundColor: colors.card, borderColor: colors.border, borderWidth: 1 }}
            >
              <TouchableOpacity
                onPress={() => router.push(`/(post)/${publication.id}` as never)}
                accessibilityRole="button"
                accessibilityLabel={translate('profile.openArchivedPost')}
              >
                {publication.media_url ? (
                  <MediaImage
                    mediaId={String(publication.media_id ?? publication.id)}
                    uri={publication.media_url}
                    fallbackUri={publication.media_id ? mediaContentUrl(publication.media_id) : null}
                    kind="thumbnail"
                    style={{ width: 64, height: 64, borderRadius: 12 }}
                    icon={publication.type === 'video' ? 'play' : 'image'}
                    accessibilityLabel={translate('profile.postPreview')}
                  />
                ) : (
                  <View className="h-16 w-16 items-center justify-center rounded-xl" style={{ backgroundColor: colors.elevated }}>
                    <Icon library="feather" name="file-text" size={22} color={colors.textMuted} />
                  </View>
                )}
              </TouchableOpacity>

              <View className="flex-1">
                <Text className="text-sm font-semibold" numberOfLines={2} style={{ color: colors.text }}>
                  {publication.caption?.trim() || translate('profile.postWithoutText')}
                </Text>
                <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>
                  {formatPostDate(publication.created_at)}
                </Text>
              </View>

              <TouchableOpacity
                onPress={() => unarchive(publication)}
                disabled={busyId === String(publication.id)}
                className="min-h-12 justify-center rounded-xl px-3 py-2"
                style={{ backgroundColor: colors.elevated, opacity: busyId === String(publication.id) ? 0.5 : 1 }}
                accessibilityRole="button"
                accessibilityLabel={translate('profile.unarchivePostV0', { v0: String(String(publication.id)) })}
              >
                <Text className="text-sm font-semibold" style={{ color: colors.text }}>{translate('profile.unarchive')}</Text>
              </TouchableOpacity>
            </View>
          ))
        ) : (
          <View className="items-center justify-center px-8 py-12">
            <Icon library="feather" name="archive" size={56} color={colors.textMuted} />
            <Text className="mt-4 text-center text-lg font-semibold" style={{ color: colors.text }}>{translate('profile.noArchivedPosts')}</Text>
            <Text className="mt-2 text-center" style={{ color: colors.textSecondary }}>
              {translate('profile.archivedPostsLeaveYourProfileAndFeed')}
            </Text>
          </View>
        )}
      </ScrollView>
    </SafeAreaView>
  );
}
