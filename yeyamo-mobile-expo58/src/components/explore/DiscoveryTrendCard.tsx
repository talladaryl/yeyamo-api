import { Text, TouchableOpacity, View } from 'react-native';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import type { DiscoveryItem } from '@/features/discovery/discovery.types';
import { useT } from '@/features/language/useT';
import { CardMediaStrip } from '@/components/explore/CardMediaStrip';
import { useGeoNames } from '@/features/explore/useGeoNames';

const TYPE_META: Record<DiscoveryItem['type'], { labelKey: string; icon: string; color: string }> = {
  DESTINATION: { labelKey: 'destination', icon: 'map-outline', color: '#0EA5E9' },
  PLACE: { labelKey: 'nearby', icon: 'location-outline', color: '#EF4444' },
  EXPERIENCE: { labelKey: 'experience', icon: 'compass-outline', color: '#10B981' },
  EVENT: { labelKey: 'event', icon: 'calendar-outline', color: '#8B5CF6' },
  CONTENT: { labelKey: 'content', icon: 'sparkles-outline', color: '#F59E0B' },
  ARTWORK: { labelKey: 'artwork', icon: 'color-palette-outline', color: '#B45309' },
  ARTISAN: { labelKey: 'artisan', icon: 'people-outline', color: '#DB2777' },
  CULTURE: { labelKey: 'culture', icon: 'leaf-outline', color: '#16A34A' },
  LANGUAGE: { labelKey: 'language', icon: 'language-outline', color: '#2563EB' },
  TRADITION: { labelKey: 'tradition', icon: 'sparkles-outline', color: '#9333EA' },
};

/** La largeur de la carte, en points : `w-60` de Tailwind. */
const CARD_WIDTH = 240;

/** La hauteur de la couverture : la même proportion que les autres cartes. */
const COVER_HEIGHT = 132;

export function DiscoveryTrendCard({ item, onPress, onInterested, onNotInterested, feedbackDisabled = false, isVisible = false, isScrolling = false }: { item: DiscoveryItem; onPress: () => void; onInterested?: () => void; onNotInterested?: () => void; feedbackDisabled?: boolean; isVisible?: boolean; isScrolling?: boolean }) {
  const t = useT();
  const colors = useThemeStore((state) => state.colors);
  const meta = TYPE_META[item.type];
  /*
   * F1.5, preuve P4. La ligne de localisation collait bout a bout la ville, le
   * CODE de region et le CODE de pays : « Yaounde 1 · 02 · CM ». « 02 » et « CM »
   * ne veulent rien dire pour qui cherche ou sortir. `useGeoNames` rend les NOMS,
   * lus dans les listes que l'application charge deja, et OMET le segment quand
   * le nom est inconnu -- jamais de code en repli.
   */
  const { locationLabel } = useGeoNames();
  const location = locationLabel({ city: item.city, regionCode: item.regionCode, countryCode: item.countryCode });

  return (
    <View className="mr-3 w-60 overflow-hidden rounded-2xl border" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
      <TouchableOpacity onPress={onPress} activeOpacity={0.84} accessibilityRole="button" accessibilityLabel={`${t('explore.discoverResult')} ${item.title}`}>
      {/*
        F1.5. La partie haute est la COUVERTURE du lieu ou de l'evenement. Elle
        etait absente : la carte de « Concorde » restait neutre, avec une simple
        icone de repere, alors que le lieu a bien une couverture. Le repli plat
        par categorie n'apparait plus que s'il n'y a vraiment aucun media.
      */}
      {item.coverMediaId ? (
        <CardMediaStrip
          mediaIds={[item.coverMediaId]}
          width={CARD_WIDTH}
          height={COVER_HEIGHT}
          isVisible={isVisible}
          isScrolling={isScrolling}
        />
      ) : (
        <View style={{ width: CARD_WIDTH, height: COVER_HEIGHT, backgroundColor: `${meta.color}18` }} className="items-center justify-center">
          <Icon name={meta.icon} size={30} color={meta.color} />
        </View>
      )}
      <View className="p-4">
      <View className="flex-row items-center justify-between">
        <View className="h-11 w-11 items-center justify-center rounded-xl" style={{ backgroundColor: `${meta.color}18` }}>
          <Icon name={meta.icon} size={23} color={meta.color} />
        </View>
        <View className="rounded-full px-2.5 py-1" style={{ backgroundColor: `${meta.color}18` }}>
          <Text className="text-[11px] font-bold" style={{ color: meta.color }}>{t(`explore.trendTypes.${meta.labelKey}`)}</Text>
        </View>
      </View>
      <Text className="mt-4 text-base font-extrabold" style={{ color: colors.text }} numberOfLines={2}>{item.title}</Text>
      {item.description ? <Text className="mt-1 text-sm leading-5" style={{ color: colors.textSecondary }} numberOfLines={2}>{item.description}</Text> : null}
        <Text className="mt-4 text-xs font-semibold" style={{ color: colors.textMuted }} numberOfLines={1}>{location || t('explore.community')}</Text>
      </View>
      </TouchableOpacity>
      {onInterested && onNotInterested ? <View className="mx-4 mb-4 flex-row border-t pt-3" style={{ borderColor: colors.border }}><TouchableOpacity onPress={onInterested} disabled={feedbackDisabled || item.viewerFeedbackType === 'INTERESTED'} className="mr-3 min-h-10 flex-1 justify-center rounded-lg" style={{ backgroundColor: item.viewerFeedbackType === 'INTERESTED' ? `${colors.primary}18` : 'transparent' }} accessibilityRole="button" accessibilityState={{ selected: item.viewerFeedbackType === 'INTERESTED' }} accessibilityLabel={t('explore.feedback.interestedIn', { title: item.title })}><Text className="text-center text-xs font-bold" style={{ color: feedbackDisabled ? colors.textMuted : colors.primary }}>{item.viewerFeedbackType === 'INTERESTED' ? t('explore.feedback.interested') : t('explore.feedback.markInterested')}</Text></TouchableOpacity><TouchableOpacity onPress={onNotInterested} disabled={feedbackDisabled} className="min-h-10 flex-1 justify-center" accessibilityRole="button" accessibilityLabel={t('explore.feedback.notInterestedIn', { title: item.title })}><Text className="text-center text-xs font-bold" style={{ color: feedbackDisabled ? colors.textMuted : colors.textSecondary }}>{t('explore.feedback.notInterested')}</Text></TouchableOpacity></View> : null}
    </View>
  );
}
