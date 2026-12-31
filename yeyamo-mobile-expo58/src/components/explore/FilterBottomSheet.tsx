import { useRef, useMemo, forwardRef, useImperativeHandle } from 'react';
import { View, Text, TouchableOpacity, ScrollView } from 'react-native';
import BottomSheet, { BottomSheetBackdrop } from '@gorhom/bottom-sheet';
import { Icon } from '@/components/ui/Icon';
import { CTAButton } from '@/components/ui/CTAButton';
import type { SearchFilters } from '@/features/explore/types';
import type { BottomSheetBackdropProps } from '@gorhom/bottom-sheet';
import { useThemeStore } from '@/features/theme/theme.store';
import { useT, useAppLanguage } from '@/features/language/useT';
import { formatAmount } from '@/features/language/format';

export type FilterBottomSheetHandle = {
  open: () => void;
  close: () => void;
};

type FilterBottomSheetProps = {
  filters: SearchFilters;
  onFiltersChange: (filters: SearchFilters) => void;
  onApply: () => void;
};

export const FilterBottomSheet = forwardRef<FilterBottomSheetHandle, FilterBottomSheetProps>(
  ({ filters, onFiltersChange, onApply }, ref) => {
    const t = useT();
    const language = useAppLanguage();
    const bottomSheetRef = useRef<BottomSheet>(null);
    const colors = useThemeStore((state) => state.colors);
    const snapPoints = useMemo(() => ['90%'], []);

    useImperativeHandle(ref, () => ({
      open: () => bottomSheetRef.current?.expand(),
      close: () => bottomSheetRef.current?.close(),
    }));

    const renderBackdrop = (props: BottomSheetBackdropProps) => (
      <BottomSheetBackdrop
        {...props}
        disappearsOnIndex={-1}
        appearsOnIndex={0}
        opacity={0.5}
      />
    );

    return (
      <BottomSheet
        ref={bottomSheetRef}
        index={-1}
        snapPoints={snapPoints}
        enablePanDownToClose
        backdropComponent={renderBackdrop}
        backgroundStyle={{ backgroundColor: colors.card }}
        handleIndicatorStyle={{ backgroundColor: colors.textMuted }}
      >
        <ScrollView className="flex-1 px-4">
          {/* Header */}
          <View className="pb-4 border-b" style={{ borderColor: colors.border }}>
            <Text className="text-xl font-bold" style={{ color: colors.text }}>{t('explore.filterSheet.title')}</Text>
          </View>

          {/* Catégorie */}
          <View className="py-4 border-b" style={{ borderColor: colors.border }}>
            <Text style={{ color: colors.text }} className=" font-semibold mb-3">{t('explore.filterSheet.category')}</Text>
            <TouchableOpacity
              className="flex-row items-center justify-between py-3"
              activeOpacity={0.7}
            >
              <Text style={{ color: colors.textSecondary }} className="">{t('explore.filterSheet.allCategories')}</Text>
              <Icon library="ionicons" name="chevron-forward" size={20} color={colors.textSecondary} />
            </TouchableOpacity>
          </View>

          {/* Région */}
          <View className="py-4 border-b" style={{ borderColor: colors.border }}>
            <Text style={{ color: colors.text }} className=" font-semibold mb-3">{t('explore.filterSheet.region')}</Text>
            <TouchableOpacity
              className="flex-row items-center justify-between py-3"
              activeOpacity={0.7}
            >
              <Text style={{ color: colors.textSecondary }} className="">{t('explore.filterSheet.allRegions')}</Text>
              <Icon library="ionicons" name="chevron-forward" size={20} color={colors.textSecondary} />
            </TouchableOpacity>
          </View>

          {/* Note minimale */}
          <View className="py-4 border-b" style={{ borderColor: colors.border }}>
            <Text style={{ color: colors.text }} className=" font-semibold mb-3">{t('explore.filterSheet.minimumRating')}</Text>
            <TouchableOpacity
              className="flex-row items-center justify-between py-3"
              activeOpacity={0.7}
            >
              <Text style={{ color: colors.textSecondary }} className="">{t('explore.filterSheet.allRatings')}</Text>
              <Icon library="ionicons" name="chevron-forward" size={20} color={colors.textSecondary} />
            </TouchableOpacity>
          </View>

          {/* Distance */}
          <View className="py-4 border-b" style={{ borderColor: colors.border }}>
            <View className="flex-row items-center justify-between mb-3">
              <Text style={{ color: colors.text }} className=" font-semibold">{t('explore.filterSheet.distance')}</Text>
              <Text style={{ color: colors.textSecondary }} className=" text-sm">{t('explore.filterSheet.maxDistance', { km: filters.max_distance_km })}</Text>
            </View>
            {/* Slider placeholder - implement with @react-native-community/slider */}
            <View className="h-1 rounded-full" style={{ backgroundColor: colors.elevated }} />
          </View>

          {/* Trier les résultats */}
          <View className="py-4 border-b" style={{ borderColor: colors.border }}>
            <Text style={{ color: colors.text }} className=" font-semibold mb-3">{t('explore.filterSheet.sortResults')}</Text>
            <TouchableOpacity
              className="flex-row items-center justify-between py-3"
              activeOpacity={0.7}
            >
              <Text style={{ color: colors.textSecondary }} className="">{t('explore.filterSheet.relevance')}</Text>
              <Icon library="ionicons" name="chevron-forward" size={20} color={colors.textSecondary} />
            </TouchableOpacity>
          </View>

          {/* Date */}
          <View className="py-4 border-b" style={{ borderColor: colors.border }}>
            <Text style={{ color: colors.text }} className=" font-semibold mb-3">{t('explore.filterSheet.date')}</Text>
            <TouchableOpacity
              className="flex-row items-center justify-between rounded-xl px-4 py-3"
              style={{ backgroundColor: colors.elevated }}
              activeOpacity={0.7}
            >
              <Text style={{ color: colors.textSecondary }} className="">{t('explore.filterSheet.chooseDate')}</Text>
              <Icon library="ionicons" name="calendar-outline" size={20} color={colors.textSecondary} />
            </TouchableOpacity>
          </View>

          {/* Prix */}
          <View className="py-4">
            <Text style={{ color: colors.text }} className=" font-semibold mb-3">{t('explore.filterSheet.price')}</Text>
            <View className="flex-row items-center gap-3">
              <View className="flex-1">
                <Text style={{ color: colors.textSecondary }} className=" text-xs mb-2">{t('explore.filterSheet.min')}</Text>
                <View className="rounded-xl px-4 py-3" style={{ backgroundColor: colors.elevated }}>
                  <Text style={{ color: colors.text }}>{formatAmount(filters.min_price, language)}</Text>
                </View>
              </View>
              <Text style={{ color: colors.textSecondary }} className=" mt-6">—</Text>
              <View className="flex-1">
                <Text style={{ color: colors.textSecondary }} className=" text-xs mb-2">{t('explore.filterSheet.max')}</Text>
                <View className="rounded-xl px-4 py-3" style={{ backgroundColor: colors.elevated }}>
                  <Text style={{ color: colors.text }}>{formatAmount(filters.max_price, language)}</Text>
                </View>
              </View>
            </View>
          </View>

          {/* Apply Button */}
          <View className="py-6">
            <CTAButton
              title={t('explore.filterSheet.seeResults')}
              variant="primary"
              onPress={() => {
                onApply();
                bottomSheetRef.current?.close();
              }}
            />
          </View>

          <View className="h-10" />
        </ScrollView>
      </BottomSheet>
    );
  }
);

FilterBottomSheet.displayName = 'FilterBottomSheet';
