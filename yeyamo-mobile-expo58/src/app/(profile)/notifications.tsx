import { useTypedT as useT } from '@/features/language/useT';
// ÉCRAN 7 - Notifications
import { Alert, View, Text, TouchableOpacity, FlatList } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { useRouter } from 'expo-router';
import { Ionicons } from '@expo/vector-icons';
import { useState } from 'react';
import { NotificationItem } from '@/components/profile/NotificationItem';
import { useNotifications, useUnreadNotifications, useMarkAllAsRead, useMarkAsRead } from '@/features/notifications/useNotifications';
import { useThemeStore } from '@/features/theme/theme.store';
import { resolveResourceRoute } from '@/utils/resource-route';
import { EmptyState, ErrorState, LoadingState } from '@/components/ui/ViewStates';

export default function NotificationsScreen() {
  const t = useT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const [activeTab, setActiveTab] = useState<'all' | 'unread'>('all');

  const allQuery = useNotifications();
  const unreadQuery = useUnreadNotifications();
  const markAllAsRead = useMarkAllAsRead();
  const markAsRead = useMarkAsRead();

  const activeQuery = activeTab === 'all' ? allQuery : unreadQuery;
  const displayedNotifications = activeQuery.data;

  const handleMarkAllAsRead = () => {
    markAllAsRead.mutate();
  };

  return (
    <SafeAreaView className="flex-1" style={{ backgroundColor: colors.background }} edges={['top']}>
      {/* Header */}
      <View className="px-4 py-3 border-b" style={{ borderColor: colors.border }}>
        <View className="flex-row items-center justify-between">
          <TouchableOpacity accessibilityLabel={t('common.back')} onPress={() => router.back()} className="p-2 -ml-2">
            <Ionicons name="chevron-back" size={24} color={colors.text} />
          </TouchableOpacity>
          <Text className="text-xl font-bold" style={{ color: colors.text }}>{t('profile.notifications')}</Text>
          <TouchableOpacity onPress={handleMarkAllAsRead} className="p-2">
            <Text className="text-[#EF4444] text-sm font-semibold">{t('notifications.readAll')}</Text>
          </TouchableOpacity>
        </View>
      </View>

      {/* Onglets */}
      <View className="flex-row px-4 pt-4 pb-2 border-b" style={{ borderColor: colors.border }}>
        <TouchableOpacity
          onPress={() => setActiveTab('all')}
          className={`flex-1 pb-3 border-b-2 ${
            activeTab === 'all' ? 'border-[#EF4444]' : 'border-transparent'
          }`}
        >
          <Text
            className="text-center font-semibold"
            style={{ color: activeTab === 'all' ? colors.primary : colors.textSecondary }}
          >
            {t('notifications.all')}
          </Text>
        </TouchableOpacity>

        <TouchableOpacity
          onPress={() => setActiveTab('unread')}
          className={`flex-1 pb-3 border-b-2 ${
            activeTab === 'unread' ? 'border-[#EF4444]' : 'border-transparent'
          }`}
        >
          <Text
            className="text-center font-semibold"
            style={{ color: activeTab === 'unread' ? colors.primary : colors.textSecondary }}
          >
            {t('notifications.unread')}
            {unreadQuery.data && unreadQuery.data.length > 0 && (
              <Text style={{ color: colors.primary }}> ({unreadQuery.data.length})</Text>
            )}
          </Text>
        </TouchableOpacity>
      </View>

      {/* Liste des notifications */}
      {activeQuery.isLoading ? <LoadingState label={t('notifications.loading')} /> : activeQuery.isError ? <ErrorState title={t('notifications.failed')} message={t('notifications.retry')} retry={() => void activeQuery.refetch()} /> : displayedNotifications && displayedNotifications.length > 0 ? (
        <FlatList
          data={displayedNotifications}
          keyExtractor={(item) => item.id.toString()}
          contentContainerStyle={{ padding: 16 }}
          refreshing={activeQuery.isRefetching}
          onRefresh={() => void activeQuery.refetch()}
          renderItem={({ item }) => (
            <NotificationItem
              notification={item}
              onPress={() => {
                markAsRead.mutate(item.id);
                const resolution = resolveResourceRoute({
                  type: item.target_type,
                  id: item.target_id,
                  metadata: item.target_metadata,
                });
                if (resolution.href) {
                  router.push(resolution.href as never);
                  return;
                }
                Alert.alert(t('notifications.unavailable'), t('notifications.gone'));
              }}
            />
          )}
        />
      ) : (
        <EmptyState title={activeTab === 'all' ? t('notifications.empty') : t('notifications.caughtUp')} message={t('notifications.emptyHint')} icon={<Ionicons name="notifications-outline" size={64} color={colors.textSecondary} />} />
      )}
    </SafeAreaView>
  );
}
