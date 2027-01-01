import { FlatList, Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { useT } from '@/features/language/useT';

type CultureCategory = {
  id: string;
  title: string;
  description: string;
  icon: string;
  route: '/(explore)/proverbs' | '/(explore)/recipes' | '/(explore)/artisans' | '/(explore)/languages' | '/(explore)/artworks';
};

/*
 * T2b. La liste etait une CONSTANTE de module, figee a la langue de la
 * compilation, et quatre de ses titres restaient ecrits en dur -- « Proverbes »,
 * « Cuisine », « Langues & Culture », « Oeuvres » n'ont ni accent reconnu ni mot
 * outil, donc le compteur ne les voyait pas.
 */
type Traducteur = (key: string, values?: Record<string, string | number>) => string;

function categories(t: Traducteur): CultureCategory[] {
  return [
  { id: 'proverbs', title: t('explore.culture.proverbsTitle'), description: t('explore.culture.proverbsSubtitle'), icon: 'chatbubble-ellipses-outline', route: '/(explore)/proverbs' },
  { id: 'cuisine', title: t('explore.culture.cuisineTitle'), description: t('explore.culture.recipesSubtitle'), icon: 'restaurant-outline', route: '/(explore)/recipes' },
  { id: 'creators', title: t('explore.culture.artisansTitle'), description: t('explore.culture.artisansSubtitle'), icon: 'color-palette-outline', route: '/(explore)/artisans' },
  { id: 'languages', title: t('explore.culture.heritageTitle'), description: t('explore.culture.heritageSubtitle'), icon: 'language-outline', route: '/(explore)/languages' },
  /*
   * T2-B 3, non-régression. La liste des œuvres n'avait plus AUCUNE entrée :
   * son seul accès était la branche `if (id === 'artworks')` de `openCategory`,
   * qui ne pouvait jamais s'exécuter — la grille d'Explorer ne contient que des
   * catégories de LIEUX. Le pôle culturel est sa place naturelle, et il est
   * atteint depuis Explorer par « Voir tout » du rail culturel.
   */
  { id: 'artworks', title: t('explore.culture.artworksTitle'), description: t('explore.culture.artworksSubtitle'), icon: 'color-palette-outline', route: '/(explore)/artworks' },
  ];
}

export default function CultureExplore() {
  const t = useT();
  const CATEGORIES = categories(t);
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  return (
    <SafeScreen>
      <View className="flex-row items-center px-4 py-3">
        <TouchableOpacity onPress={() => router.back()} className="h-11 w-11 items-center justify-center" accessibilityLabel={t('common.back')}>
          <Icon name="chevron-back" size={24} color={colors.text} />
        </TouchableOpacity>
        <View className="ml-2 flex-1">
          <Text className="text-2xl font-extrabold" style={{ color: colors.text }}>{t('explore.culture.headerTitle')}</Text>
          <Text className="mt-1 text-sm" style={{ color: colors.textSecondary }}>{t('explore.culture.headerSubtitle')}</Text>
        </View>
      </View>
      <FlatList
        data={CATEGORIES}
        numColumns={2}
        keyExtractor={(item) => item.id}
        columnWrapperStyle={{ gap: 12 }}
        contentContainerStyle={{ padding: 16, paddingBottom: 40 }}
        renderItem={({ item }) => (
          <TouchableOpacity
            onPress={() => router.push(item.route)}
            className="mb-3 flex-1 overflow-hidden rounded-3xl border"
            style={{ backgroundColor: colors.card, borderColor: colors.border }}
            accessibilityRole="button"
            accessibilityLabel={t('explore.culture.discoverItem', { title: item.title })}
            activeOpacity={0.84}
          >
            <View className="aspect-[4/3] items-center justify-center" style={{ backgroundColor: colors.elevated }}>
              <View className="h-16 w-16 items-center justify-center rounded-full" style={{ backgroundColor: colors.accentSoft }}>
                <Icon name={item.icon} size={31} color={colors.primary} />
              </View>
            </View>
            <View className="min-h-24 p-3">
              <Text className="text-base font-extrabold" style={{ color: colors.text }} numberOfLines={2}>{item.title}</Text>
              <Text className="mt-1 text-xs leading-4" style={{ color: colors.textSecondary }} numberOfLines={2}>{item.description}</Text>
            </View>
          </TouchableOpacity>
        )}
      />
    </SafeScreen>
  );
}
