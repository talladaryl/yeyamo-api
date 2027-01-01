import { useTypedT } from '@/features/language/useT';
import { Pressable, Text, TouchableOpacity, View } from 'react-native';
import { Avatar } from '@/components/ui/Avatar';
import { VerifiedBadge } from '@/components/ui/VerifiedBadge';
import { CertifiedBadge } from '@/components/ui/CertifiedBadge';
import { Icon } from '@/components/ui/Icon';
import { formatCount } from '@/utils/format';
import { formatPostDate } from '@/utils/datetime';
import type { Comment } from '@/features/comments/types';
import { useThemeStore } from '@/features/theme/theme.store';

type CommentItemProps = {
  comment: Comment;
  /**
   * C6b C1. Appui sur la photo OU le nom de l'auteur.
   *
   * <p>Absent, rien n'est cliquable : c'est le cas d'un compte supprime ou
   * introuvable, que l'appelant resout avec `commentAuthorDestination`.</p>
   */
  onPressAuthor?: () => void;
  onReply?: () => void;
  onLike?: () => void;
  onShowReplies?: () => void;
};

export function CommentItem({ comment, onPressAuthor, onReply, onLike, onShowReplies }: CommentItemProps) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  // `username` is filled with the profile UUID by the author mappers, so it must
  // never be shown. `display_name` is the only human-readable identity returned
  // by /users/social/identities; fall back to a neutral label rather than to any
  // technical identifier.
  const authorName = comment.user.display_name?.trim() || translate('auth.user');
  return (
    <View className="flex-row gap-3 px-4 py-3">
      <Pressable
        onPress={onPressAuthor}
        disabled={!onPressAuthor}
        accessibilityRole={onPressAuthor ? 'button' : undefined}
        accessibilityLabel={onPressAuthor ? translate('posts.openV0SProfile', { v0: String(authorName) }) : undefined}
        hitSlop={6}
      >
        <Avatar
          uri={comment.user.avatar_url}
          displayName={comment.user.display_name}
          size={36}
          // Le commentaire reste lisible -- il appartient a la conversation des
          // autres -- mais plus rien n'y designe une personne joignable.
          muted={(comment.user.account_state ?? 'ACTIVE') !== 'ACTIVE'}
        />
      </Pressable>
      <View className="flex-1">
        <Pressable
          onPress={onPressAuthor}
          disabled={!onPressAuthor}
          accessibilityRole={onPressAuthor ? 'button' : undefined}
          accessibilityLabel={onPressAuthor ? translate('posts.openV0SProfile', { v0: String(authorName) }) : undefined}
          className="mb-1 flex-row items-center gap-1 self-start"
          hitSlop={6}
        >
          <Text className="text-sm font-semibold" style={{ color: colors.text }}>{authorName}</Text>
          {comment.user.is_verified ? <VerifiedBadge size={14} /> : null}
          {/* CP 3.1. La donnee etait deja la -- `mapAuthor` resout
              `certified` pour chaque auteur de commentaire --, seul le
              badge manquait a l'affichage. */}
          {comment.user.certified ? <CertifiedBadge size="sm" /> : null}
        </Pressable>
        <Text className="mb-2 text-sm leading-5" style={{ color: colors.text }}>{comment.content}</Text>
        <View className="flex-row items-center gap-4">
          {onReply ? <TouchableOpacity onPress={onReply} activeOpacity={0.7}><Text className="text-xs font-medium" style={{ color: colors.textSecondary }}>{translate('comments.reply')}</Text></TouchableOpacity> : null}
          <Text className="text-xs" style={{ color: colors.textSecondary }}>{formatPostDate(comment.created_at)}</Text>
          {onLike ? <TouchableOpacity onPress={onLike} activeOpacity={0.7} className="flex-row items-center gap-1"><Icon library="ionicons" name={comment.is_liked ? 'heart' : 'heart-outline'} size={15} color={comment.is_liked ? colors.primary : colors.textMuted} />{comment.likes_count > 0 ? <Text className="text-xs" style={{ color: colors.textSecondary }}>{formatCount(comment.likes_count)}</Text> : null}</TouchableOpacity> : null}
          {comment.replies_count > 0 && onShowReplies ? <TouchableOpacity onPress={onShowReplies} activeOpacity={0.7}><Text className="text-xs font-medium" style={{ color: colors.textSecondary }}>{translate('comments.show')} {comment.replies_count} {translate('comments.reply2')}{comment.replies_count > 1 ? 's' : ''}</Text></TouchableOpacity> : null}
        </View>
      </View>
    </View>
  );
}
