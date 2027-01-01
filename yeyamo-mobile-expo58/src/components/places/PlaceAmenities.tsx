import { View, Text } from 'react-native';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { useTypedT as useT } from '@/features/language/useT';

type Amenity = {
  icon: string;
  label: string;
  library?: 'ionicons' | 'material' | 'material-community';
};

/*
 * T2c. La liste etait une CONSTANTE de module, donc figee a la langue de la
 * compilation. Elle garde son identifiant -- c'est lui qui nomme la cle -- et
 * son libelle se resout a l'affichage.
 */
type Traducteur = ReturnType<typeof useT>;

function amenities(t: Traducteur): Amenity[] {
  return [
    { icon: 'wifi', label: t('places.amenityNames.wifi'), library: 'ionicons' },
    { icon: 'car', label: t('places.amenityNames.parking'), library: 'ionicons' },
    { icon: 'water', label: t('places.amenityNames.pool'), library: 'ionicons' },
    { icon: 'restaurant', label: t('places.amenityNames.restaurant'), library: 'ionicons' },
    { icon: 'fitness', label: t('places.amenityNames.fitness'), library: 'ionicons' },
    { icon: 'cafe', label: t('places.amenityNames.bar'), library: 'ionicons' },
  ];
}

export function PlaceAmenities() {
  const t = useT();
  const amenitiesData = amenities(t);
  const colors = useThemeStore((state) => state.colors);
  return (
    <View className="px-4 py-4">
      <Text className="mb-4 text-lg font-bold" style={{ color: colors.text }}>{t('places.amenities')}</Text>
      
      <View className="flex-row flex-wrap gap-4">
        {amenitiesData.map((amenity, index) => (
          <View key={index} className="items-center" style={{ width: 70 }}>
            <View className="mb-2 h-14 w-14 items-center justify-center rounded-full" style={{ backgroundColor: colors.elevated }}>
              <Icon
                library={amenity.library || 'ionicons'}
                name={amenity.icon}
                size={24}
                color={colors.primary}
              />
            </View>
            <Text className="text-center text-xs" style={{ color: colors.text }}>{amenity.label}</Text>
          </View>
        ))}
      </View>
    </View>
  );
}
