import { ActivityIndicator, FlatList, Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Icon } from '@/components/ui/Icon';
import { CultureCategoryCard } from '@/features/culture/components/CultureCategoryCard';
/*
 * T2-B 4.2. `demoArtCategories` fournissait l'image et l'icone de chaque
 * discipline, SANS garde de mode demo : une illustration de maquette
 * s'affichait donc dans un parcours reel, a cote d'un nom venu du serveur.
 * L'ecran ne montre plus que ce que `GET /artisans/specialties` renvoie.
 */
import { useArtisanSpecialties } from '@/features/artisans/artisans.hooks';
import { useThemeStore } from '@/features/theme/theme.store';
import { useT } from '@/features/language/useT';

export default function ArtistSpecialtiesScreen(){const t=useT();const router=useRouter();const colors=useThemeStore((s)=>s.colors);const specialties=useArtisanSpecialties();return <SafeScreen><View className="flex-row items-center px-4 py-3"><TouchableOpacity onPress={()=>router.back()} className="h-11 w-11 items-center justify-center"><Icon name="chevron-back" size={24} color={colors.text}/></TouchableOpacity><View className="ml-2 flex-1"><Text className="text-2xl font-extrabold" style={{color:colors.text}}>{t('explore.culture.artisansTitle')}</Text><Text className="mt-1 text-sm" style={{color:colors.textSecondary}}>{t('explore.lists.chooseDiscipline')}</Text></View></View>{specialties.isLoading?<ActivityIndicator className="mt-16" color={colors.primary}/>:specialties.isError?<View className="items-center px-8 py-20"><Text style={{color:colors.textSecondary}}>{t('explore.lists.disciplinesUnavailable')}</Text><TouchableOpacity onPress={()=>specialties.refetch()} className="mt-4"><Text className="font-bold" style={{color:colors.primary}}>{t('common.retry')}</Text></TouchableOpacity></View>:<FlatList data={specialties.data??[]} numColumns={2} columnWrapperStyle={{gap:12}} keyExtractor={(item)=>item.id} contentContainerStyle={{padding:16,paddingBottom:40}} renderItem={({item})=><CultureCategoryCard title={item.name} subtitle={item.description??t('explore.lists.discoverCreators')} icon="color-palette-outline" onPress={()=>router.push({pathname:'/(explore)/artisans/specialty/[id]',params:{id:item.id,name:item.name}})}/>} ListEmptyComponent={<Text className="p-8 text-center" style={{color:colors.textSecondary}}>{t('explore.lists.noDiscipline')}</Text>}/>}</SafeScreen>;}
