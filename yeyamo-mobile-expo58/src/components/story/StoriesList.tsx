import { useTypedT } from '@/features/language/useT';
import { FlatList, Text, View } from 'react-native';
import { useRouter } from 'expo-router';
import { useThemeStore } from '@/features/theme/theme.store';
import { groupActiveStories, type Story, type StoryAuthorGroup } from '@/features/story/types';
import type { EntityId } from '@/types/api.types';
import { StoryRing } from './StoryRing';

type StoriesListProps = {
  stories: Story[];
  currentUserId?: EntityId;
  overlay?: boolean;
};

function storyRoute(group: StoryAuthorGroup) {
  const firstUnseen = group.stories.find((story) => !story.viewed) ?? group.stories[0];
  return {
    pathname: '/(story)/[id]',
    params: {
      id: String(firstUnseen.id),
      storyIds: group.stories.map((story) => String(story.id)).join(','),
    },
  } as const;
}

export function StoriesList({ stories, currentUserId, overlay = false }: StoriesListProps) {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const groups = groupActiveStories(stories);

  if (!groups.length) return null;

  return (
    <View
      className="border-b"
      style={{ backgroundColor: overlay ? 'rgba(0,0,0,0.48)' : colors.background, borderColor: overlay ? 'rgba(255,255,255,0.14)' : colors.border }}
    >
      <FlatList
        horizontal
        data={groups}
        keyExtractor={(item) => String(item.author.id)}
        showsHorizontalScrollIndicator={false}
        contentContainerClassName="gap-3 px-4 py-3"
        renderItem={({ item }) => {
          const isOwn = item.stories.some((story) => String(story.author_auth_user_id) === String(currentUserId));
          return (
            <View className="items-center gap-1">
              <StoryRing
                uri={item.author.avatar_url}
                displayName={item.author.display_name}
                isViewed={item.viewed}
                showAddButton={isOwn}
                onPress={() => router.push(storyRoute(item))}
                size={64}
              />
              <Text className="mt-1 max-w-[68px] text-xs" style={{ color: overlay ? '#FFFFFF' : colors.text }} numberOfLines={1}>
                {/* display_name, not username: story.api.ts fills username
                    with the author's UUID, so the rail used to show a raw
                    identifier (same defect as S1 in CommentItem). */}
                {isOwn ? translate('navigation.yourStory') : (item.author.display_name?.trim() || translate('auth.user'))}
              </Text>
            </View>
          );
        }}
      />
    </View>
  );
}
