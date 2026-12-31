import { ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { Image } from 'expo-image';
import { useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen'; import { Icon } from '@/components/ui/Icon'; import { useThemeStore } from '@/features/theme/theme.store';
import { useT } from '@/features/language/useT';
/*
 * T2b. `MODULES` etait une CONSTANTE de module : figee a la langue de la
 * compilation, elle n'aurait jamais change. Trois de ses entrees gardaient en
 * plus un titre et un compte ecrits en dur, que le compteur ne voyait pas --
 * « Proverbes », « 100 paroles » n'ont ni accent ni mot outil.
 */
type Traducteur = (key: string, values?: Record<string, string | number>) => string;

function modules(t: Traducteur) {
  return [
    {title:t('explore.transmission.proverbsTitle'),count:t('explore.transmission.proverbsBadge'),description:t('explore.transmission.proverbsSubtitle'),icon:'chatbubbles-outline',image:'https://images.unsplash.com/photo-1516026672322-bc52d61a55d5?w=900',route:'/(explore)/proverbs'},
    {title:t('explore.transmission.recipesTitle'),count:t('explore.transmission.recipesBadge'),description:t('explore.transmission.recipesSubtitle'),icon:'restaurant-outline',image:'https://images.unsplash.com/photo-1504674900247-0877df9cc836?w=900',route:'/(explore)/recipes'},
    {title:t('explore.transmission.languagesTitle'),count:t('explore.transmission.languagesBadge'),description:t('explore.transmission.languagesSubtitle'),icon:'language-outline',image:'https://images.unsplash.com/photo-1529156069898-49953e39b3ac?w=900',route:'/(explore)/languages'},
    {title:t('explore.transmission.storiesTitle'),count:t('explore.transmission.storiesBadge'),description:t('explore.transmission.storiesSubtitle'),icon:'book-outline',image:'https://images.unsplash.com/photo-1455390582262-044cdead277a?w=900',route:'/(explore)/stories'},
    {title:t('explore.transmission.artsTitle'),count:t('explore.transmission.artsBadge'),description:t('explore.transmission.artsSubtitle'),icon:'color-palette-outline',image:'https://images.unsplash.com/photo-1541961017774-22349e4a1262?w=900',route:'/(explore)/art-categories'},
    {title:t('explore.transmission.challengesTitle'),count:t('explore.transmission.challengesBadge'),description:t('explore.transmission.challengesSubtitle'),icon:'trophy-outline',image:'https://images.unsplash.com/photo-1529156069898-49953e39b3ac?w=900',route:'/(explore)/challenges'},
  ];
}
export default function TransmissionScreen(){const t=useT();const MODULES=modules(t);const router=useRouter();const colors=useThemeStore((s)=>s.colors);return <SafeScreen><ScrollView contentContainerStyle={{paddingBottom:40}}><View className="flex-row items-center px-4 py-3"><TouchableOpacity onPress={()=>router.back()} className="h-11 w-11 items-center justify-center"><Icon name="chevron-back" size={24} color={colors.text}/></TouchableOpacity><View className="ml-2 flex-1"><Text className="text-2xl font-extrabold" style={{color:colors.text}}>{t('explore.transmission.headerTitle')}</Text><Text className="mt-1 text-sm" style={{color:colors.textSecondary}}>{t('explore.transmission.headerSubtitle')}</Text></View></View><View className="px-4 pt-3">{MODULES.map((item)=><TouchableOpacity key={item.title} onPress={()=>router.push(item.route as never)} className="mb-4 overflow-hidden rounded-3xl border" style={{backgroundColor:colors.card,borderColor:colors.border}}><Image source={{uri:item.image}} style={{width:'100%',height:130}} contentFit="cover"/><View className="p-4"><View className="flex-row items-center"><View className="h-11 w-11 items-center justify-center rounded-xl" style={{backgroundColor:colors.accentSoft}}><Icon name={item.icon} size={22} color={colors.primary}/></View><View className="ml-3 flex-1"><Text className="text-lg font-extrabold" style={{color:colors.text}}>{item.title}</Text><Text className="text-xs font-bold text-[#EF4444]">{item.count}</Text></View><Icon name="chevron-forward" size={20} color={colors.textMuted}/></View><Text className="mt-3 text-sm leading-5" style={{color:colors.textSecondary}}>{item.description}</Text></View></TouchableOpacity>)}</View></ScrollView></SafeScreen>}
