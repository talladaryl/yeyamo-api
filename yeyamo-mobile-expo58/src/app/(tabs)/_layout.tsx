import { Tabs, useRouter } from 'expo-router';
import { Platform, View } from 'react-native';
import {
  TAB_BAR_HEIGHT,
  TAB_BAR_RADIUS,
  useYeyamoTabBarMetrics,
} from '@/components/navigation/tabBarMetrics';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { useT } from '@/features/language/useT';
import { useAuth } from '@/features/auth/useAuth';
import { useConversations } from '@/features/chat/useChat';
import { useUnreadCount } from '@/features/notifications/useNotifications';

type TabIconKind = 'feed' | 'explore' | 'create' | 'chats' | 'profile';

function TabIcon({
  kind,
  focused,
  inactiveColor,
  surfaceColor,
}: {
  kind: TabIconKind;
  focused: boolean;
  inactiveColor: string;
  surfaceColor: string;
}) {
  if (kind === 'create') {
    return (
      <View
        className="h-12 w-12 items-center justify-center rounded-full border-[3px] border-[#FEE2E2] bg-[#EF4444]"
        style={{
          shadowColor: '#EF4444',
          shadowOffset: { width: 0, height: 3 },
          shadowOpacity: focused ? 0.4 : 0.28,
          shadowRadius: 7,
          elevation: 6,
        }}
      >
        <Icon name="add" size={30} color="#FFFFFF" />
      </View>
    );
  }

  if (kind === 'explore') {
    return (
      <View
        className="h-10 w-10 items-center justify-center rounded-full border"
        style={{
          backgroundColor: 'transparent',
          borderColor: focused ? '#EF4444' : inactiveColor,
        }}
      >
        <Icon name="earth-outline" size={24} color={focused ? '#EF4444' : inactiveColor} />
        <View
          className="absolute -bottom-0.5 -right-0.5 h-4 w-4 items-center justify-center rounded-full border-2 bg-[#EF4444]"
          style={{ borderColor: surfaceColor }}
        >
          <Icon name="search" size={9} color="#FFFFFF" />
        </View>
      </View>
    );
  }

  const names: Record<Exclude<TabIconKind, 'explore' | 'create'>, [string, string]> = {
    feed: ['home-outline', 'home'],
    chats: ['chatbubble-outline', 'chatbubble'],
    profile: ['person-outline', 'person'],
  };
  const [inactiveName, activeName] = names[kind];

  return (
    <View
      className="h-11 w-11 items-center justify-center rounded-full"
      style={{ backgroundColor: focused ? 'rgba(239,68,68,0.12)' : 'transparent' }}
    >
      <Icon name={focused ? activeName : inactiveName} size={25} color={focused ? '#EF4444' : inactiveColor} />
    </View>
  );
}

export default function TabsLayout() {
  const t = useT();
  const { colors } = useThemeStore();
  // Les memes mesures que celles lues par tout ce qui doit se placer par
  // rapport a la barre. Les valeurs rendues sont identiques a celles qui
  // etaient ecrites ici : aucun pixel ne bouge.
  const tabBar = useYeyamoTabBarMetrics();
  const router = useRouter();
  const { user } = useAuth();
  const { data: conversations = [] } = useConversations();
  const { data: unreadNotifications = 0 } = useUnreadCount();
  const unreadMessages = conversations.reduce((total, conversation) => total + conversation.unread_count, 0);
  const unreadInbox = unreadMessages + unreadNotifications;
  const badgeStyle = { backgroundColor: '#EF4444', color: '#FFFFFF', fontSize: 10 };

  return (
    <Tabs
      safeAreaInsets={{ bottom: 0 }}
      screenOptions={{
        headerShown: false,
        sceneStyle: Platform.OS === 'android' ? { backgroundColor: colors.background } : undefined,
        tabBarStyle: {
          position: 'absolute',
          left: 0,
          right: undefined,
          bottom: tabBar.bottom,
          width: tabBar.width,
          height: TAB_BAR_HEIGHT,
          transform: [{ translateX: tabBar.left }],
          paddingHorizontal: 8,
          paddingTop: 0,
          paddingBottom: 0,
          backgroundColor: colors.tabBar,
          borderRadius: TAB_BAR_RADIUS,
          borderTopWidth: 1,
          borderTopColor: colors.border,
          borderBottomWidth: 1,
          borderBottomColor: colors.border,
          borderLeftWidth: 1,
          borderLeftColor: colors.border,
          borderRightWidth: 1,
          borderRightColor: colors.border,
          shadowColor: '#000000',
          shadowOffset: { width: 0, height: 6 },
          shadowOpacity: 0.18,
          shadowRadius: 14,
          elevation: 12,
        },
        tabBarItemStyle: {
          height: TAB_BAR_HEIGHT,
          maxWidth: 64,
          marginHorizontal: 1,
          paddingTop: 0,
          paddingBottom: 0,
        },
        tabBarIconStyle: {
          flex: 1,
          alignItems: 'center',
          justifyContent: 'center',
          marginTop: 0,
          marginBottom: 0,
        },
        tabBarActiveTintColor: '#EF4444',
        tabBarInactiveTintColor: colors.textMuted,
        tabBarShowLabel: false,
      }}
    >
      <Tabs.Screen
        name="index"
        options={{
          title: t('tabs.home'),
          // Le fil est plein ecran et noir dans les deux themes.
          ...(Platform.OS === 'android' ? { sceneStyle: { backgroundColor: '#000000' } } : null),
          tabBarIcon: ({ focused }) => <TabIcon kind="feed" focused={focused} inactiveColor={colors.textMuted} surfaceColor={colors.tabBar} />,
          tabBarAccessibilityLabel: t('tabs.home'),
        }}
      />
      <Tabs.Screen
        name="explore"
        options={{
          title: t('tabs.explore'),
          tabBarIcon: ({ focused }) => <TabIcon kind="explore" focused={focused} inactiveColor={colors.textMuted} surfaceColor={colors.tabBar} />,
          tabBarAccessibilityLabel: t('tabs.explore'),
        }}
      />
      <Tabs.Screen
        name="create"
        listeners={{
          tabPress: (event) => {
            event.preventDefault();
            router.push(user?.user_type === 'partner' ? '/(partner)/choice' : '/(create)/choice');
          },
        }}
        options={{
          title: t('tabs.create'),
          tabBarIcon: ({ focused }) => <TabIcon kind="create" focused={focused} inactiveColor={colors.textMuted} surfaceColor={colors.tabBar} />,
          tabBarAccessibilityLabel: t('tabs.create'),
        }}
      />
      <Tabs.Screen
        name="chats"
        options={{
          title: t('tabs.chats'),
          tabBarIcon: ({ focused }) => <TabIcon kind="chats" focused={focused} inactiveColor={colors.textMuted} surfaceColor={colors.tabBar} />,
          tabBarAccessibilityLabel: t('tabs.chats'),
          tabBarBadge: unreadInbox > 0 ? (unreadInbox > 99 ? '99+' : unreadInbox) : undefined,
          tabBarBadgeStyle: badgeStyle,
        }}
      />
      <Tabs.Screen
        name="profile"
        options={{
          title: t('tabs.profile'),
          tabBarIcon: ({ focused }) => <TabIcon kind="profile" focused={focused} inactiveColor={colors.textMuted} surfaceColor={colors.tabBar} />,
          tabBarAccessibilityLabel: t('tabs.profile'),
          tabBarBadge: unreadNotifications > 0 ? (unreadNotifications > 99 ? '99+' : unreadNotifications) : undefined,
          tabBarBadgeStyle: badgeStyle,
        }}
      />
    </Tabs>
  );
}
