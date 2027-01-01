import { getUserMessage } from '@/services/api/errors';
import { ActivityIndicator, Alert, View, Text, ScrollView, TouchableOpacity, Dimensions, Share } from 'react-native';
import { useLocalSearchParams, useRouter, Stack } from 'expo-router';
import { Image } from 'expo-image';
import { Ionicons } from '@expo/vector-icons';
import { mockExperiences } from '@/features/experiences/mockData';
import { useMemo, useState } from 'react';
import { useThemeStore } from '@/features/theme/theme.store';
import { useAuthStore } from '@/features/auth/auth.store';
import { useCatalogExperience } from '@/features/experiences/experiences.hooks';
import { experiencesApi } from '@/features/experiences/experiences.api';
import type { CatalogExperience } from '@/features/experiences/types';
import { useInteractionStatus, useToggleInteraction } from '@/features/interactions/generic-interactions.hooks';
import { reviewsApi, usePublicReviews } from '@/features/reviews/reviews.api';
import { CreateVerifiedReviewSheet } from '@/components/reviews/CreateVerifiedReviewSheet';
import { MediaCarousel, type CarouselMediaItem } from '@/components/media/MediaCarousel';
import { mediaThumbnailUrl } from '@/services/api/contracts';
import { useTypedT as useT, useAppLanguage } from '@/features/language/useT';
import { formatNumber, formatAmount, formatDecimal } from '@/features/language/format';
import type { AppLanguage } from '@/features/language/language.mapping';

const { width } = Dimensions.get('window');

export default function ExperienceDetailScreen() {
  const t = useT();
  const language = useAppLanguage();
  const { id } = useLocalSearchParams<{ id: string }>();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const [isSaved, setIsSaved] = useState(false);
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);
  const catalogExperience = useCatalogExperience(id);
  const shareExperience = () => Share.share({ message: t('experiences.shareMessage', { title: experience?.title ?? catalogExperience.data?.name ?? t('experiences.fallbackTitle'), id: String(id) }) });
  
  const experience = isDemo
    ? mockExperiences.find(e => e.id === Number(id)) || mockExperiences[0]
    : undefined;

  if (!isDemo) {
    if (catalogExperience.isLoading) return <View className="flex-1 items-center justify-center" style={{ backgroundColor: colors.background }}><ActivityIndicator color={colors.primary} /></View>;
    if (!catalogExperience.data) return <Unavailable />;
    return <CatalogExperienceEnrichedDetail experience={catalogExperience.data} />;
  }

  if (!experience) {
    return (
      <View className="flex-1 items-center justify-center px-8" style={{ backgroundColor: colors.background }}>
        <Text className="text-center text-base" style={{ color: colors.text }}>
          {t('experiences.detailNotExposed')}
        </Text>
      </View>
    );
  }

  return (
    <View className="flex-1" style={{ backgroundColor: colors.background }}>
      <Stack.Screen
        options={{
          headerShown: true,
          headerStyle: { backgroundColor: 'transparent' },
          headerTransparent: true,
          headerTintColor: '#FFFFFF',
          headerTitle: '',
          headerLeft: () => (
            <TouchableOpacity 
              onPress={() => router.back()} 
              className="ml-4 bg-black/50 w-10 h-10 rounded-full items-center justify-center"
            >
              <Ionicons name="arrow-back" size={24} color="#FFFFFF" />
            </TouchableOpacity>
          ),
          headerRight: () => (
            <View className="flex-row gap-2 mr-4">
              <TouchableOpacity 
                onPress={() => setIsSaved(!isSaved)}
                className="bg-black/50 w-10 h-10 rounded-full items-center justify-center"
              >
                <Ionicons name={isSaved ? 'heart' : 'heart-outline'} size={22} color="#FFFFFF" />
              </TouchableOpacity>
              <TouchableOpacity onPress={() => void shareExperience()} className="bg-black/50 w-10 h-10 rounded-full items-center justify-center" accessibilityLabel={t('experiences.shareExperience')}>
                <Ionicons name="share-outline" size={22} color="#FFFFFF" />
              </TouchableOpacity>
            </View>
          ),
        }}
      />

      <ScrollView showsVerticalScrollIndicator={false}>
        {/* Hero Image */}
        <Image
          source={{ uri: experience.cover_image_url }}
          style={{ width, height: 240 }}
          contentFit="cover"
        />

        <View className="px-4">
          {/* Title & Category */}
          <Text style={{ color: colors.text }} className=" text-2xl font-bold mt-4 mb-2">{experience.title}</Text>
          <Text style={{ color: colors.textSecondary }} className=" text-sm mb-4">{experience.category} • {experience.location}</Text>

          {/* Rating */}
          <View className="flex-row items-center gap-1 mb-5">
            <Ionicons name="star" size={18} color="#F59E0B" />
            <Text style={{ color: colors.text }} className=" text-base font-semibold">{formatDecimal(experience.rating, language)}</Text>
            <Text style={{ color: colors.textSecondary }} className=" text-sm">{t('places.reviewsCount', { count: experience.reviews_count })}</Text>
          </View>

          {/* Stats Grid */}
          <View className="flex-row flex-wrap mb-5">
            <View className="w-1/2 mb-4">
              <View className="flex-row items-center gap-2">
                <Ionicons name="time-outline" size={20} color={colors.textSecondary} />
                <View>
                  <Text style={{ color: colors.textSecondary }} className=" text-xs">{t('experiences.duration')}</Text>
                  <Text style={{ color: colors.text }} className=" text-sm font-semibold">{formatDecimal(experience.duration_hours, language)} h</Text>
                </View>
              </View>
            </View>

            <View className="w-1/2 mb-4">
              <View className="flex-row items-center gap-2">
                <Ionicons name="speedometer-outline" size={20} color={colors.textSecondary} />
                <View>
                  <Text style={{ color: colors.textSecondary }} className=" text-xs">{t('experiences.level')}</Text>
                  <Text style={{ color: colors.text }} className=" text-sm font-semibold">{t(({ facile: 'experiences.easy', modérée: 'experiences.moderate', difficile: 'experiences.hard' } as const)[experience.difficulty])}</Text>
                </View>
              </View>
            </View>

            <View className="w-1/2 mb-4">
              <View className="flex-row items-center gap-2">
                <Ionicons name="walk-outline" size={20} color={colors.textSecondary} />
                <View>
                  <Text style={{ color: colors.textSecondary }} className=" text-xs">{t('experiences.distance')}</Text>
                  <Text style={{ color: colors.text }} className=" text-sm font-semibold">{formatDecimal(experience.distance_km, language)} km</Text>
                </View>
              </View>
            </View>

            <View className="w-1/2 mb-4">
              <View className="flex-row items-center gap-2">
                <Ionicons name="cash-outline" size={20} color={colors.textSecondary} />
                <View>
                  <Text style={{ color: colors.textSecondary }} className=" text-xs">{t('experiences.depositRequired')}</Text>
                  <Text style={{ color: colors.text }} className=" text-sm font-semibold">
                    {formatAmount(experience.required_deposit, language)}
                  </Text>
                </View>
              </View>
            </View>
          </View>

          {/* Description */}
          <View className="mb-5">
            <Text style={{ color: colors.text }} className=" text-lg font-bold mb-3">{t('experiences.about')}</Text>
            <Text style={{ color: colors.textSecondary }} className=" text-sm leading-6">{experience.description}</Text>
          </View>

          {/* Points forts */}
          {experience.highlights && experience.highlights.length > 0 && (
            <View className="mb-5">
              <Text style={{ color: colors.text }} className=" text-lg font-bold mb-3">{t('experiences.highlights')}</Text>
              {experience.highlights.map((highlight) => (
                <View key={highlight.id} className="flex-row items-start gap-2 mb-3">
                  <Ionicons name={highlight.icon as any} size={20} color="#10B981" />
                  <Text style={{ color: colors.textSecondary }} className=" text-sm flex-1">{highlight.label}</Text>
                </View>
              ))}
            </View>
          )}

          {/* Avis Section */}
          <View className="mb-5">
            <View className="flex-row items-center justify-between mb-3">
              <Text style={{ color: colors.text }} className=" text-lg font-bold">
                {t('places.reviews')} ({experience.reviews_count})
              </Text>
              <TouchableOpacity onPress={() => router.push('/(profile)/reviews')}>
                <Text className="text-[#EF4444] text-sm font-semibold">{t('common.seeAll')}</Text>
              </TouchableOpacity>
            </View>

            {/* Overall Rating */}
            <View className="rounded-2xl border p-4 mb-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
              <View className="flex-row items-center gap-4">
                <View className="items-center">
                  <Text style={{ color: colors.text }} className=" text-4xl font-bold">{formatDecimal(experience.rating, language)}</Text>
                  <View className="flex-row items-center gap-1 mt-1">
                    {[...Array(5)].map((_, i) => (
                      <Ionicons
                        key={i}
                        name={i < Math.floor(experience.rating) ? 'star' : 'star-outline'}
                        size={14}
                        color={i < Math.floor(experience.rating) ? '#F59E0B' : colors.textSecondary}
                      />
                    ))}
                  </View>
                  <Text style={{ color: colors.textSecondary }} className=" text-xs mt-1">{t('places.reviewsCount', { count: experience.reviews_count })}</Text>
                </View>
                <View className="flex-1">
                  <View className="flex-row items-center gap-2 mb-1">
                    <View className="flex-1 h-2 rounded-full overflow-hidden" style={{ backgroundColor: colors.elevated }}>
                      <View className="h-full bg-[#F59E0B]" style={{ width: '80%' }} />
                    </View>
                    <Text style={{ color: colors.textSecondary }} className=" text-xs w-6">5</Text>
                  </View>
                  <View className="flex-row items-center gap-2 mb-1">
                    <View className="flex-1 h-2 rounded-full overflow-hidden" style={{ backgroundColor: colors.elevated }}>
                      <View className="h-full bg-[#F59E0B]" style={{ width: '15%' }} />
                    </View>
                    <Text style={{ color: colors.textSecondary }} className=" text-xs w-6">4</Text>
                  </View>
                  <View className="flex-row items-center gap-2">
                    <View className="flex-1 h-2 rounded-full overflow-hidden" style={{ backgroundColor: colors.elevated }}>
                      <View className="h-full bg-[#F59E0B]" style={{ width: '5%' }} />
                    </View>
                    <Text style={{ color: colors.textSecondary }} className=" text-xs w-6">3</Text>
                  </View>
                </View>
              </View>
            </View>

            {/* Reviews */}
            {experience.reviews?.map((review) => (
              <View key={review.id} className="mb-4">
                <View className="flex-row items-start gap-3">
                  <Image
                    source={{ uri: review.user_avatar }}
                    style={{ width: 40, height: 40 }}
                    className="rounded-full"
                  />
                  <View className="flex-1">
                    <View className="flex-row items-center justify-between mb-1">
                      <Text style={{ color: colors.text }} className=" font-semibold">{review.user_name}</Text>
                      <Text style={{ color: colors.textSecondary }} className=" text-xs">{review.date}</Text>
                    </View>
                    <View className="flex-row items-center gap-1 mb-2">
                      {[...Array(5)].map((_, i) => (
                        <Ionicons
                          key={i}
                          name={i < review.rating ? 'star' : 'star-outline'}
                          size={12}
                          color={i < review.rating ? '#F59E0B' : colors.textSecondary}
                        />
                      ))}
                    </View>
                    <Text style={{ color: colors.textSecondary }} className=" text-sm leading-5">{review.comment}</Text>
                  </View>
                </View>
              </View>
            ))}
          </View>

          {/* Action Buttons */}
          <View className="flex-row gap-3 mb-5">
            <TouchableOpacity onPress={() => router.push(`/(bookings)/experience/${experience.id}`)} className="flex-1 bg-[#EF4444] py-3.5 rounded-xl items-center">
              <Text className="text-base font-semibold text-white">{t('experiences.book')}</Text>
            </TouchableOpacity>
            <TouchableOpacity onPress={() => setIsSaved((current) => !current)} className="border px-5 py-3.5 rounded-xl items-center justify-center" style={{ backgroundColor: colors.card, borderColor: colors.border }} accessibilityLabel={isSaved ? t('experiences.removeFromFavorites') : t('experiences.saveExperience')}>
              <Ionicons name="bookmark-outline" size={20} color={colors.text} />
            </TouchableOpacity>
          </View>

          {/* Price Info */}
          <View className="items-center mb-5">
            <Text style={{ color: colors.textSecondary }} className=" text-sm">{t('experiences.fromPrice')}</Text>
            <Text style={{ color: colors.text }} className=" text-2xl font-bold">
              {formatNumber(experience.price_from, language)} {experience.currency}
            </Text>
            <Text style={{ color: colors.textSecondary }} className=" text-xs">{t('experiences.perPerson')}</Text>
          </View>
        </View>

        <View className="h-20" />
      </ScrollView>
    </View>
  );
}

function Unavailable() {
  const t = useT();
  const colors = useThemeStore((state) => state.colors);
  return <View className="flex-1 items-center justify-center px-8" style={{ backgroundColor: colors.background }}><Text className="text-center text-base" style={{ color: colors.text }}>{t('experiences.notAvailableYet')}</Text></View>;
}

export function CatalogExperienceDetail({ experience }: { experience: CatalogExperience }) {
  const t = useT();
  const colors = useThemeStore((state) => state.colors);
  const router = useRouter();
  const location = [experience.city, experience.district, experience.address].filter((value): value is string => Boolean(value?.trim())).join(' · ');
  return <View className="flex-1" style={{ backgroundColor: colors.background }}><Stack.Screen options={{ headerShown: true, headerStyle: { backgroundColor: colors.background }, headerTintColor: colors.text, headerTitle: t('experiences.header'), headerLeft: () => <TouchableOpacity onPress={() => router.back()} className="ml-4"><Ionicons name="arrow-back" size={24} color={colors.text} /></TouchableOpacity> }} /><ScrollView contentContainerStyle={{ padding: 20, paddingBottom: 40 }}><Text className="text-3xl font-extrabold" style={{ color: colors.text }}>{experience.name}</Text>{experience.categoryCode ? <Text className="mt-2 text-sm font-bold" style={{ color: colors.primary }}>{experience.categoryCode}</Text> : null}{location ? <View className="mt-4 flex-row items-start"><Ionicons name="location-outline" size={20} color={colors.textSecondary} /><Text className="ml-2 flex-1" style={{ color: colors.textSecondary }}>{location}</Text></View> : null}{experience.description ? <View className="mt-7"><Text className="text-lg font-bold" style={{ color: colors.text }}>{t('experiences.about')}</Text><Text className="mt-2 text-sm leading-6" style={{ color: colors.textSecondary }}>{experience.description}</Text></View> : null}</ScrollView></View>;
}

function CatalogExperienceEnrichedDetail({ experience }: { experience: CatalogExperience }) {
  const t = useT();
  const language = useAppLanguage();
  const colors = useThemeStore((state) => state.colors);
  const router = useRouter();
  const favorite = useInteractionStatus('EXPERIENCE', experience.id);
  const toggleFavorite = useToggleInteraction('EXPERIENCE', experience.id);
  const verifiedReviews = usePublicReviews('EXPERIENCE', experience.id);
  const [reviewComposerOpen, setReviewComposerOpen] = useState(false);
  const mediaUrls = experiencesApi.mediaUrls(experience.mediaIds);
  const location = [experience.city, experience.district, experience.address]
    .filter((value): value is string => Boolean(value?.trim()))
    .join(' · ');
  const capacity = capacityLabel(experience.capacityMin, experience.capacityMax, t);

  return (
    <View className="flex-1" style={{ backgroundColor: colors.background }}>
      <Stack.Screen options={{ headerShown: true, headerStyle: { backgroundColor: colors.background }, headerTintColor: colors.text, headerTitle: t('experiences.header'), headerLeft: () => <TouchableOpacity onPress={() => router.back()} className="ml-4"><Ionicons name="arrow-back" size={24} color={colors.text} /></TouchableOpacity>, headerRight: () => <View className="mr-3 flex-row"><TouchableOpacity onPress={() => toggleFavorite.mutate(Boolean(favorite.data))} disabled={toggleFavorite.isPending} className="h-10 w-10 items-center justify-center" accessibilityLabel={favorite.data ? t('experiences.removeFromFavorites') : t('experiences.saveExperience')}><Ionicons name={favorite.data ? 'heart' : 'heart-outline'} size={22} color={colors.text} /></TouchableOpacity><TouchableOpacity onPress={() => void Share.share({ message: `${experience.name} — https://yeyamo.com/experiences/${experience.id}` })} className="h-10 w-10 items-center justify-center" accessibilityLabel={t('experiences.shareExperience')}><Ionicons name="share-outline" size={22} color={colors.text} /></TouchableOpacity></View> }} />
      <ScrollView contentContainerStyle={{ paddingBottom: 40 }}>
        {/*
          F1.2. Le carrousel partage remplace celui qui etait ecrit ici a la main.

          Trois defauts dans la version precedente, dont deux figurent mot pour
          mot dans la liste des causes a chercher :
            - un `ScrollView horizontal` IMBRIQUE dans le `ScrollView` vertical de
              la page, sans verrouillage de direction : sur Android, le parent
              capte le geste et l'enfant ne defile pas ;
            - un compteur qui annoncait « 5 medias » sans jamais dire LAQUELLE est
              affichee, la ou la regle demande « n/N ».
          `MediaCarousel` porte `directionalLockEnabled`, `nestedScrollEnabled`
          sur Android et `pagingEnabled`, et son compteur suit la page reelle.
        */}
        {mediaUrls.length > 0 ? (
          <ExperienceGallery
            mediaIds={experience.mediaIds}
            urls={mediaUrls}
            width={width}
          />
        ) : null}

        <View className="px-5">
          <Text className="mt-5 text-3xl font-extrabold" style={{ color: colors.text }}>{experience.name}</Text>
          {experience.categoryCode ? <Text className="mt-2 text-sm font-bold" style={{ color: colors.primary }}>{experience.categoryCode}</Text> : null}
          {location ? <View className="mt-4 flex-row items-start"><Ionicons name="location-outline" size={20} color={colors.textSecondary} /><Text className="ml-2 flex-1" style={{ color: colors.textSecondary }}>{location}</Text></View> : null}

          {experience.durationMinutes !== null || experience.difficultyLevel || (experience.price !== null && experience.currency) || capacity ? (
            <View className="mt-6 flex-row flex-wrap rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
              {experience.durationMinutes !== null ? <PracticalItem icon="time-outline" label={t('experiences.duration')} value={formatDuration(experience.durationMinutes)} /> : null}
              {experience.difficultyLevel ? <PracticalItem icon="speedometer-outline" label={t('experiences.level')} value={t(difficultyLabelKey(experience.difficultyLevel))} /> : null}
              {experience.price !== null && experience.currency ? <PracticalItem icon="cash-outline" label={t('places.priceRange')} value={formatPrice(experience.price, experience.currency, language)} /> : null}
              {capacity ? <PracticalItem icon="people-outline" label={t('experiences.group')} value={capacity} /> : null}
            </View>
          ) : null}

          {experience.includedItems.length > 0 ? <ItemList title={t('experiences.included')} icon="checkmark-circle-outline" color="#10B981" items={experience.includedItems} /> : null}
          {experience.excludedItems.length > 0 ? <ItemList title={t('experiences.notIncluded')} icon="close-circle-outline" color={colors.primary} items={experience.excludedItems} /> : null}

          {experience.placeId ? <TouchableOpacity onPress={() => router.push(`/(places)/${experience.placeId}`)} className="mt-6 flex-row items-center justify-between rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}><View className="flex-row items-center"><Ionicons name="location-outline" size={21} color={colors.primary} /><Text className="ml-3 text-sm font-semibold" style={{ color: colors.text }}>{t('experiences.seeLinkedPlace')}</Text></View><Ionicons name="chevron-forward" size={20} color={colors.textMuted} /></TouchableOpacity> : null}

          {experience.description ? <View className="mt-7"><Text className="text-lg font-bold" style={{ color: colors.text }}>{t('experiences.about')}</Text><Text className="mt-2 text-sm leading-6" style={{ color: colors.textSecondary }}>{experience.description}</Text></View> : null}
          <View className="mt-7"><View className="flex-row items-center justify-between"><Text className="text-lg font-bold" style={{ color: colors.text }}>{t('experiences.verifiedReviews')}</Text><TouchableOpacity onPress={() => setReviewComposerOpen(true)}><Text className="font-semibold" style={{ color: colors.primary }}>{t('experiences.leaveReview')}</Text></TouchableOpacity></View><Text className="mt-2 text-sm" style={{ color: colors.textSecondary }}>{formatDecimal(verifiedReviews.aggregate.data?.averageRating, language)} · {t('places.reviewsCount', { count: verifiedReviews.aggregate.data?.count ?? 0 })}</Text>{verifiedReviews.reviews.data?.content.map((review) => <View key={review.id} className="mt-3 rounded-xl border p-3" style={{ borderColor: colors.border, backgroundColor: colors.card }}><Text className="font-semibold" style={{ color: colors.text }}>{t('experiences.verifiedUserRating', { rating: review.rating })}</Text>{review.comment ? <Text className="mt-1 text-sm" style={{ color: colors.textSecondary }}>{review.comment}</Text> : null}<TouchableOpacity onPress={() => void reviewsApi.report(review.id).then(() => Alert.alert(t('places.reportSent'), t('places.reportSentBody'))).catch((error) => Alert.alert(t('places.reportFailed'), getUserMessage(error)))} className="mt-2 self-start"><Text className="text-xs font-semibold text-[#EF4444]">{t('places.report')}</Text></TouchableOpacity></View>)}</View>
        </View>
      </ScrollView>
      <CreateVerifiedReviewSheet visible={reviewComposerOpen} targetType="EXPERIENCE" targetId={experience.id} onClose={() => setReviewComposerOpen(false)} />
    </View>
  );
}

function PracticalItem({ icon, label, value }: { icon: 'time-outline' | 'speedometer-outline' | 'cash-outline' | 'people-outline'; label: string; value: string }) {
  const colors = useThemeStore((state) => state.colors);
  return <View className="mb-3 w-1/2 flex-row items-start"><Ionicons name={icon} size={19} color={colors.primary} /><View className="ml-2 flex-1"><Text className="text-xs" style={{ color: colors.textSecondary }}>{label}</Text><Text className="mt-0.5 text-sm font-semibold" style={{ color: colors.text }}>{value}</Text></View></View>;
}

function ItemList({ title, icon, color, items }: { title: string; icon: 'checkmark-circle-outline' | 'close-circle-outline'; color: string; items: string[] }) {
  const colors = useThemeStore((state) => state.colors);
  return <View className="mt-6"><Text className="text-lg font-bold" style={{ color: colors.text }}>{title}</Text>{items.map((item, index) => <View key={`${item}-${index}`} className="mt-3 flex-row items-start"><Ionicons name={icon} size={19} color={color} /><Text className="ml-2 flex-1 text-sm" style={{ color: colors.textSecondary }}>{item}</Text></View>)}</View>;
}

function formatDuration(minutes: number) {
  const hours = Math.floor(minutes / 60);
  const remainder = minutes % 60;
  return hours > 0 ? `${hours}h${remainder > 0 ? String(remainder).padStart(2, '0') : ''}` : `${minutes} min`;
}

/*
 * T2c. La table rendait des LIBELLES francais ; elle rend desormais des CLES, et
 * c'est l'appelant -- un composant -- qui les traduit.
 */
const LEVEL_KEYS: Record<NonNullable<CatalogExperience['difficultyLevel']>, Parameters<ReturnType<typeof useT>>[0]> = {
  BEGINNER: 'experiences.beginner',
  INTERMEDIATE: 'experiences.intermediate',
  ADVANCED: 'experiences.advanced',
  EXPERT: 'experiences.expert',
};

function difficultyLabelKey(level: NonNullable<CatalogExperience['difficultyLevel']>) {
  return LEVEL_KEYS[level];
}

/*
 * T2c. `new Intl.NumberFormat('fr-FR', …)` etait l'un des douze appels directs a
 * `Intl` -- l'option la plus fragile sous Hermes, et le francais y etait fige.
 * Le formateur maison le remplace ; la DEVISE reste celle que la donnee porte.
 */
function formatPrice(price: number, currency: string, language: AppLanguage) {
  return `${formatNumber(Math.round(price * 100) / 100, language)} ${currency}`;
}

type Traducteur = ReturnType<typeof useT>;

function capacityLabel(min: number | null, max: number | null, t: Traducteur) {
  if (min !== null && max !== null) return t('experiences.peopleRange', { min, max });
  if (max !== null) return t('experiences.peopleUpTo', { max });
  if (min !== null) return t('experiences.peopleFrom', { count: min });
  return null;
}

/**
 * La galerie d'une experience (F1.2).
 *
 * <p>Un composant a part : la regle de cadre lit les metadonnees du premier media
 * par un crochet, et l'ecran rend aussi des etats de chargement -- un crochet
 * appele dans une branche serait une faute.</p>
 */
/**
 * La hauteur de la galerie d'une experience : celle d'AVANT F1 (correction D).
 *
 * <p>Prouvee par {@code git show 2ad3ec27:yeyamo-mobile-expo58/src/app/(experiences)/[id].tsx},
 * le commit qui precede F1 : la galerie y etait une rangee de
 * {@code style={{ width, height: 260 }} contentFit="cover"}. Le bandeau de tete,
 * lui, valait 240 et F1 ne l'a jamais touche -- il ne change pas non plus ici.</p>
 *
 * <p>F1.1 avait remplace cette hauteur par la regle proportionnelle. C'etait une
 * mauvaise consigne : la preuve P2 ne portait que sur les OFFRES. Ce qui etait
 * reellement casse dans cette galerie -- pas de verrouillage de direction, pas de
 * defilement page par page, un compteur qui ne disait pas laquelle est affichee --
 * reste corrige par {@code MediaCarousel}.</p>
 */
const EXPERIENCE_GALLERY_HEIGHT = 260;

function ExperienceGallery({ mediaIds, urls, width: frameWidth }: {
  mediaIds: string[];
  urls: string[];
  width: number;
}) {
  const colors = useThemeStore((state) => state.colors);

  const items = useMemo<CarouselMediaItem[]>(
    () => urls.map((url, index) => ({
      id: mediaIds[index] ?? url,
      type: 'image' as const,
      url,
      thumbnailUrl: mediaIds[index] ? mediaThumbnailUrl(mediaIds[index]) : null,
    })),
    [mediaIds, urls],
  );

  return (
    <View style={{ width: frameWidth, height: EXPERIENCE_GALLERY_HEIGHT, backgroundColor: colors.elevated }}>
      <MediaCarousel
        items={items}
        width={frameWidth}
        height={EXPERIENCE_GALLERY_HEIGHT}
        contentFit="cover"
        isActive={false}
      />
    </View>
  );
}
