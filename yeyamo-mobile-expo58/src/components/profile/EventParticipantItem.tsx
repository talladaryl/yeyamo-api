import * as localized from '@/features/language/format';
import { useTypedT } from '@/features/language/useT';
// Item d'événement auquel l'utilisateur participe
import { View, Text, TouchableOpacity } from 'react-native';
import { Avatar } from '@/components/ui/Avatar';
import type { EventParticipation } from '@/features/profile/types';
import { useThemeStore } from '@/features/theme/theme.store';

interface EventParticipantItemProps {
  participation: EventParticipation;
  onPress: () => void;
}

export function EventParticipantItem({ participation, onPress }: EventParticipantItemProps) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const { event, status } = participation;
  const participantsPreview = participation.participants_preview ?? [];
  const totalParticipants = participation.total_participants ?? participation.participants_count;
  const eventDate = new Date(event.start_date);
  const day = localized.formatDayBadge(eventDate);
  const month = localized.formatMonthBadge(eventDate).toUpperCase();

  return (
    <TouchableOpacity
      onPress={onPress}
      className="rounded-xl p-4 mb-3" style={{ backgroundColor: colors.card }}
      activeOpacity={0.7}
    >
      <View className="flex-row">
        {/* Badge date */}
        <View className="rounded-xl w-14 h-14 items-center justify-center mr-4" style={{ backgroundColor: colors.primary }}>
          <Text className="text-xl font-bold" style={{ color: colors.onPrimary }}>{day}</Text>
          <Text className="text-xs font-semibold" style={{ color: colors.onPrimary }}>{month}</Text>
        </View>

        {/* Informations */}
        <View className="flex-1">
          <Text className="mb-1 text-base font-semibold" style={{ color: colors.text }} numberOfLines={1}>
            {event.title}
          </Text>
          <Text className="text-sm mb-2" style={{ color: colors.textSecondary }} numberOfLines={1}>
            {event.place.name} • {localized.formatDate(eventDate)}
          </Text>

          {/* Participants */}
          <View className="flex-row items-center">
            <View className="flex-row -space-x-2 mr-2">
              {/* C6b A2. Le cercle vient du style, et plus aucune image de
                  remplacement n'est appelee sur Internet : sans photo, <Avatar>
                  affiche les initiales sur un fond plat. */}
              {/* H2 3.1. L'anneau separe deux avatars qui se chevauchent : il
                  porte donc la couleur de la CARTE, et non un gris fige --
                  l'ancien gris fige etait invisible sur une carte claire. */}
              {participantsPreview.slice(0, 4).map((participant) => (
                <View key={participant.id} className="rounded-full border-2" style={{ borderColor: colors.card }}>
                  <Avatar uri={participant.avatar_url} size="xs" />
                </View>
              ))}
            </View>
            <Text className="text-xs" style={{ color: colors.textSecondary }}>
              {totalParticipants}{translate('profile.attendees')}
            </Text>
          </View>
        </View>

        {/* Statut */}
        {status === 'confirmed' && (
          <View className="px-3 py-1 rounded-full self-start" style={{ backgroundColor: colors.successSoft }}>
            <Text className="text-xs font-semibold" style={{ color: colors.success }}>{translate('profile.confirmed2')}</Text>
          </View>
        )}
      </View>
    </TouchableOpacity>
  );
}
