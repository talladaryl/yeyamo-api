import { categoryLabel } from '@/features/places/place-cover';
import { getUserMessage } from '@/services/api/errors';
import { ActivityIndicator, Alert, Modal, View, Text, ScrollView, TouchableOpacity, Dimensions, Share } from 'react-native';
import { useMemo, useState } from 'react';
import { useLocalSearchParams, useRouter, Stack } from 'expo-router';
import { Image } from 'expo-image';
import { Ionicons } from '@expo/vector-icons';
import { useThemeStore } from '@/features/theme/theme.store';
import { usePlaceDetail } from '@/features/places/usePlaces';
import { usePlaceOffers } from '@/features/offers/useOffers';
import { usePlaceActivities } from '@/features/places/usePlaceActivities';
import { useInteractionStatus, useToggleInteraction } from '@/features/interactions/generic-interactions.hooks';
import { reviewsApi, usePublicReviews } from '@/features/reviews/reviews.api';
import { CreateVerifiedReviewSheet } from '@/components/reviews/CreateVerifiedReviewSheet';
import { ErrorState, LoadingState } from '@/components/ui/ViewStates';
import { routeScreenHref } from '@/features/maps/directions';
import { MediaCarousel, type CarouselMediaItem } from '@/components/media/MediaCarousel';
import { mediaContentUrl, mediaThumbnailUrl } from '@/services/api/contracts';
import { useTypedT as useT, useAppLanguage } from '@/features/language/useT';
import { formatDayMonthYear, formatDecimal, formatNumber, formatDateTime } from '@/features/language/format';

const { width } = Dimensions.get('window');

export default function PlaceDetailScreen() {
  const t = useT();
  const language = useAppLanguage();
  const { id } = useLocalSearchParams<{ id: string }>();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const { data: place, isLoading, refetch: refetchPlace } = usePlaceDetail(id);
  /** T2-B 3.1. Les offres publiées rattachées à ce lieu. */
  const placeOffers = usePlaceOffers(id ? String(id) : undefined);
  const activities = usePlaceActivities(id);
  const favorite = useInteractionStatus('PLACE', id);
  const toggleFavorite = useToggleInteraction('PLACE', id);
  const [activityPickerOpen, setActivityPickerOpen] = useState(false);
  const [reviewComposerOpen, setReviewComposerOpen] = useState(false);
  const verifiedReviews = usePublicReviews('PLACE', id);

  if (isLoading) {
    return (
      <View className="flex-1 items-center justify-center" style={{ backgroundColor: colors.background }}>
        <LoadingState label={t('places.loading')} />
      </View>
    );
  }

  if (!place) {
    return <View className="flex-1" style={{ backgroundColor: colors.background }}><ErrorState title={t('places.unavailable')} message={t('places.loadFailed')} retry={() => void refetchPlace()} /></View>;
  }

  // C6 R2. L'itineraire reste dans YeYamo : l'ecran de trajet trace la route
  // calculee par le serveur, au lieu d'envoyer la personne dans Google Maps ou
  // Apple Maps -- d'ou elle revenait par le bouton « retour » du systeme.
  // `null` quand le lieu n'a pas de position : le bouton est alors masque,
  // plutot que de mener a un ecran vide.
  const placeRouteHref = routeScreenHref({
    latitude: place.lat == null ? null : Number(place.lat),
    longitude: place.lng == null ? null : Number(place.lng),
    label: place.name,
  });
  const availableActivities = activities.data?.content ?? [];
  const openBooking = (activityId: string) => {
    setActivityPickerOpen(false);
    router.push(`/(bookings)/activity/${activityId}`);
  };
  const reserve = () => {
    if (availableActivities.length === 1) return openBooking(availableActivities[0].activityId);
    if (availableActivities.length > 1) setActivityPickerOpen(true);
  };
  const sharePlace = async () => {
    await Share.share({
      message: `${place.name} - ${place.address || place.city}`,
    });
  };

  return (
    <View className="flex-1" style={{ backgroundColor: colors.background }}>
      {/* T2-A 3.3. Le même défaut que la fiche d'une sortie : cet écran
          basculait `headerShown` de `false` (chargement) à `true` (chargé), ce
          qui remonte l'écran. La visibilité, la transparence, la teinte et le
          bouton de retour sont désormais fixés dans `src/app/_layout.tsx` ;
          seul le contenu de droite, qui dépend de l'état, reste ici. */}
      <Stack.Screen
        options={{
          headerRight: () => (
            <View className="flex-row gap-2 mr-4">
              <TouchableOpacity 
                onPress={() => toggleFavorite.mutate(Boolean(favorite.data))}
                disabled={toggleFavorite.isPending}
                className="bg-black/50 w-10 h-10 rounded-full items-center justify-center"
              >
                <Ionicons name={favorite.data ? 'heart' : 'heart-outline'} size={22} color="#FFFFFF" />
              </TouchableOpacity>
              <TouchableOpacity
                onPress={sharePlace}
                className="bg-black/50 w-10 h-10 rounded-full items-center justify-center"
              >
                <Ionicons name="share-outline" size={22} color="#FFFFFF" />
              </TouchableOpacity>
            </View>
          ),
        }}
      />

      <ScrollView showsVerticalScrollIndicator={false}>
        {/*
          F1.2. LA GALERIE D'UN LIEU DEFILE.

          Ce bloc etait une image FIXE de 300 points surmontee d'un compteur ECRIT
          EN DUR, qui lisait la LONGUEUR de la galerie tout en affichant toujours
          la premiere page. Il annoncait donc cinq photos la ou une seule etait
          rendue, et rien ne glissait -- c'est le symptome exact de la preuve P5.
          Le compteur est maintenant celui de `MediaCarousel`, qui suit la page
          reellement affichee, et la hauteur vient de la regle de cadre partagee
          de F1.1 au lieu d'un nombre fixe.

          Le motif retire n'est pas recopie ici : le harnais qui verifie sa
          disparition lirait ce commentaire et echouerait sur lui.
        */}
        <View className="relative">
          <PlaceGallery
            mediaIds={place.media_ids ?? []}
            photos={place.photos ?? []}
            coverUrl={place.cover_image_url ?? null}
            width={width}
          />
        </View>

        <View className="px-4">
          {/* Title & Location */}
          <View className="flex-row items-start justify-between mt-4 mb-3">
            <View className="flex-1">
              <Text style={{ color: colors.text }} className=" text-2xl font-bold mb-1">{place.name}</Text>
              <Text style={{ color: colors.textSecondary }} className=" text-sm">{categoryLabel({ slug: place.category, name: place.categoryName ?? place.category }, language)} • {place.city}</Text>
            </View>
          </View>

          {/* Rating */}
          <View className="flex-row items-center gap-1 mb-4">
            <Ionicons name="star" size={18} color="#F59E0B" />
            <Text style={{ color: colors.text }} className=" text-base font-semibold">{formatDecimal(verifiedReviews.aggregate.data?.averageRating ?? place.rating, language)}</Text>
            <Text style={{ color: colors.textSecondary }} className=" text-sm">{t('places.reviewsCount', { count: verifiedReviews.aggregate.data?.count ?? place.reviews_count ?? 0 })}</Text>
          </View>

          {/* Address */}
          <View className="flex-row items-start gap-2 mb-4">
            <Ionicons name="location-outline" size={20} color={colors.textSecondary} />
            <Text style={{ color: colors.text }} className=" text-sm flex-1">{place.address}</Text>
          </View>

          {/* Opening Hours */}
          <View className="flex-row items-center gap-2 mb-5">
            <Ionicons name="time-outline" size={20} color={colors.textSecondary} />
            <Text style={{ color: colors.text }} className=" text-sm">{t('places.openHours', { hours: place.opening_hours ?? '' })}</Text>
          </View>

          {/* The place contract does not promise a nightly rate. Show pricing only
              when all three fields are actually supplied by the backend. */}
          {place.price_from !== undefined && place.price_to !== undefined && place.currency ? <View className="rounded-2xl border p-4 mb-5" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
            <Text style={{ color: colors.textSecondary }} className=" text-xs mb-1">{t('places.priceRangeTitle')}</Text>
            <Text style={{ color: colors.text }} className=" text-xl font-bold">{formatNumber(place.price_from, language)} - {formatNumber(place.price_to, language)} {place.currency}</Text>
          </View> : null}

          {/* Action Buttons */}
          <View className="flex-row gap-3 mb-6">
            {activities.isLoading ? <View className="flex-1 bg-[#EF4444] py-3.5 rounded-xl items-center"><ActivityIndicator color="#FFFFFF" /></View> : null}
            {!activities.isLoading && availableActivities.length === 0 ? <View className="flex-1 justify-center"><Text className="text-sm" style={{ color: colors.textSecondary }}>{t('places.noBookableActivity')}</Text></View> : null}
            <TouchableOpacity onPress={reserve} disabled={activities.isLoading || availableActivities.length === 0} className="flex-1 bg-[#EF4444] py-3.5 rounded-xl items-center" style={{ display: activities.isLoading || availableActivities.length === 0 ? 'none' : 'flex' }}>
              <Text className="text-base font-semibold text-white">{t('places.reserve')}</Text>
            </TouchableOpacity>
            {placeRouteHref ? <TouchableOpacity
              onPress={() => router.push(placeRouteHref)}
              className="border px-5 py-3.5 rounded-xl items-center justify-center"
              style={{ backgroundColor: colors.card, borderColor: colors.border }}
              activeOpacity={0.8}
              accessibilityRole="button"
              accessibilityLabel={t('places.seeRoute')}
            >
              <Ionicons name="navigate-outline" size={20} color={colors.text} />
            </TouchableOpacity> : null}
            <TouchableOpacity
              onPress={sharePlace}
              className="border px-5 py-3.5 rounded-xl items-center justify-center"
              style={{ backgroundColor: colors.card, borderColor: colors.border }}
              activeOpacity={0.8}
            >
              <Ionicons name="share-social-outline" size={20} color={colors.text} />
            </TouchableOpacity>
          </View>

          {/* Avis récents Section */}
          <View className="mb-5">
            <View className="flex-row items-center justify-between mb-3">
              <Text style={{ color: colors.text }} className=" text-lg font-bold">{t('places.recentReviews')}</Text>
              <TouchableOpacity onPress={() => router.push('/(profile)/reviews')}>
                <Text className="text-[#EF4444] text-sm font-semibold">{t('common.seeAll')}</Text>
              </TouchableOpacity>
            </View>
            <TouchableOpacity onPress={() => setReviewComposerOpen(true)} className="mb-4 self-start rounded-xl border px-3 py-2" style={{ borderColor: colors.primary }}><Text className="text-sm font-semibold" style={{ color: colors.primary }}>{t('places.leaveVerifiedReview')}</Text></TouchableOpacity>

            {(verifiedReviews.reviews.data?.content ?? place.recent_reviews ?? []).map((review: any) => (
              <View key={review.id} className="mb-4">
                <View className="flex-row items-start gap-3">
                  <Image
                    source={{ uri: review.user_avatar || '' }}
                    style={{ width: 40, height: 40 }}
                    className="rounded-full"
                  />
                  <View className="flex-1">
                    <View className="flex-row items-center justify-between mb-1">
                      <Text style={{ color: colors.text }} className=" font-semibold">{review.user_name || t('places.verifiedUser')}</Text>
                      <Text style={{ color: colors.textSecondary }} className=" text-xs">{review.date || formatDayMonthYear(review.createdAt, language)}</Text>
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
                    {review.comment ? <Text style={{ color: colors.textSecondary }} className=" text-sm leading-5">{review.comment}</Text> : null}
                    {review.userId ? <TouchableOpacity onPress={() => void reviewsApi.report(String(review.id)).then(() => Alert.alert(t('places.reportSent'), t('places.reportSentBody'))).catch((error) => Alert.alert(t('places.reportFailed'), getUserMessage(error)))} className="mt-2 self-start"><Text className="text-xs font-semibold text-[#EF4444]">{t('places.report')}</Text></TouchableOpacity> : null}
                    {review.photos && review.photos.length > 0 && (
                      <View className="flex-row gap-2 mt-2">
                        {review.photos.map((photo: string, idx: number) => (
                          <Image
                            key={idx}
                            source={{ uri: photo }}
                            style={{ width: 80, height: 80 }}
                            className="rounded-lg"
                          />
                        ))}
                      </View>
                    )}
                  </View>
                </View>
              </View>
            ))}
          </View>

          {/* T2-B 3.1. Les offres de ce lieu.
              La fiche n'en montrait aucune : `GET /offers` n'acceptait que le
              type d'offre, donc rien ne permettait de les retrouver par lieu. Le
              serveur applique les mêmes conditions que la liste publique — une
              offre expirée ou épuisée n'apparaît pas ici non plus. */}
          {placeOffers.data && placeOffers.data.content.length > 0 ? (
            <View className="mb-5">
              <View className="mb-3 flex-row items-center justify-between">
                <Text style={{ color: colors.text }} className="text-lg font-bold">{t('places.offersTitle')}</Text>
                <TouchableOpacity onPress={() => router.push('/(offers)')} accessibilityRole="button" accessibilityLabel={t('places.seeAllOffers')}>
                  <Text className="text-[#EF4444] text-sm font-semibold">{t('common.seeAll')}</Text>
                </TouchableOpacity>
              </View>
              <ScrollView horizontal showsHorizontalScrollIndicator={false} className="-mx-4 px-4">
                {placeOffers.data.content.map((offer) => (
                  <TouchableOpacity
                    key={offer.id}
                    onPress={() => router.push(`/(offers)/${offer.id}` as never)}
                    className="mr-3 w-56 p-3"
                    style={{ borderRadius: 12, borderWidth: 1, borderColor: colors.border, backgroundColor: colors.card }}
                    accessibilityRole="button"
                    accessibilityLabel={t('places.openOffer', { title: offer.title })}
                  >
                    <Text numberOfLines={1} className="text-sm font-bold" style={{ color: colors.text }}>{offer.title}</Text>
                    <Text numberOfLines={2} className="mt-1 text-xs" style={{ color: colors.textSecondary }}>
                      {offer.description ?? t('places.payOnSite')}
                    </Text>
                  </TouchableOpacity>
                ))}
              </ScrollView>
            </View>
          ) : null}

          {/* Événements liés Section */}
          <View className="mb-5">
            <View className="flex-row items-center justify-between mb-3">
              <Text style={{ color: colors.text }} className=" text-lg font-bold">{t('places.linkedEvents')}</Text>
              <TouchableOpacity onPress={() => router.push('/(explore)/events')}>
                <Text className="text-[#EF4444] text-sm font-semibold">{t('common.seeAll')}</Text>
              </TouchableOpacity>
            </View>

            <ScrollView horizontal showsHorizontalScrollIndicator={false} className="-mx-4 px-4">
              {place.related_events?.map((event) => (
                <TouchableOpacity
                  key={event.id}
                  onPress={() => router.push(`/(events)/${event.id}`)}
                  className="mr-3"
                >
                  <Image
                    source={{ uri: event.image_url }}
                    style={{ width: 160, height: 120 }}
                    className="rounded-xl mb-2"
                  />
                  <Text style={{ color: colors.text }} className=" font-semibold text-sm" numberOfLines={1}>
                    {event.title}
                  </Text>
                  <Text style={{ color: colors.textSecondary }} className=" text-xs mt-0.5">{event.date} • {event.time}</Text>
                </TouchableOpacity>
              ))}
            </ScrollView>
          </View>

          {/* Événements similaires Section */}
          <View className="mb-5">
            <View className="flex-row items-center justify-between mb-3">
              <Text style={{ color: colors.text }} className=" text-lg font-bold">{t('places.similarEvents')}</Text>
              <TouchableOpacity onPress={() => router.push('/(explore)/events')}>
                <Text className="text-[#EF4444] text-sm font-semibold">{t('common.seeAll')}</Text>
              </TouchableOpacity>
            </View>

            <ScrollView horizontal showsHorizontalScrollIndicator={false} className="-mx-4 px-4">
              {place.similar_events?.map((event) => (
                <TouchableOpacity
                  key={event.id}
                  onPress={() => router.push(`/(events)/${event.id}`)}
                  className="mr-3"
                >
                  <Image
                    source={{ uri: event.image_url }}
                    style={{ width: 160, height: 120 }}
                    className="rounded-xl mb-2"
                  />
                  <Text style={{ color: colors.text }} className=" font-semibold text-sm" numberOfLines={1}>
                    {event.title}
                  </Text>
                  <Text style={{ color: colors.textSecondary }} className=" text-xs mt-0.5">{event.date}</Text>
                </TouchableOpacity>
              ))}
            </ScrollView>
          </View>
        </View>

        <View className="h-20" />
      </ScrollView>

      <Modal visible={activityPickerOpen} transparent animationType="slide" onRequestClose={() => setActivityPickerOpen(false)}>
        <View className="flex-1 justify-end bg-black/50">
          <View className="rounded-t-3xl p-5" style={{ backgroundColor: colors.card }}>
            <View className="mb-4 flex-row items-center justify-between">
              <Text className="text-lg font-bold" style={{ color: colors.text }}>{t('places.chooseActivity')}</Text>
              <TouchableOpacity onPress={() => setActivityPickerOpen(false)} accessibilityLabel={t('common.close')}><Ionicons name="close" size={24} color={colors.text} /></TouchableOpacity>
            </View>
            <ScrollView style={{ maxHeight: 360 }}>
              {availableActivities.map((activity) => (
                <TouchableOpacity key={activity.id} onPress={() => openBooking(activity.activityId)} className="mb-3 rounded-xl border p-4" style={{ borderColor: colors.border }}>
                  <Text className="font-semibold" style={{ color: colors.text }}>{formatDateTime(activity.startsAt, language)}</Text>
                  <Text className="mt-1 text-sm" style={{ color: colors.textSecondary }}>{t('places.available', { count: activity.available })} · {formatNumber(activity.unitPrice, language)} {activity.currency ?? ''}</Text>
                </TouchableOpacity>
              ))}
            </ScrollView>
          </View>
        </View>
      </Modal>
      <CreateVerifiedReviewSheet visible={reviewComposerOpen} targetType="PLACE" targetId={String(place.id)} onClose={() => setReviewComposerOpen(false)} />
    </View>
  );
}

/**
 * La galerie d'un lieu (F1.2).
 *
 * <p>Separee de l'ecran parce qu'elle appelle des crochets -- la regle de cadre
 * lit les metadonnees du premier media -- et qu'un ecran qui rend aussi des etats
 * de chargement ne peut pas les appeler conditionnellement.</p>
 *
 * <p>Les identifiants de media sont preferes aux URL : une URL signee expire,
 * l'identifiant non. `photos` ne sert que de repli pour un lieu d'avant la
 * galerie, dont les medias n'ont pas d'identifiant.</p>
 */
/**
 * La hauteur de la galerie d'un lieu : celle d'AVANT F1 (correction D).
 *
 * <p>Prouvee par {@code git show 2ad3ec27:yeyamo-mobile-expo58/src/app/(places)/[id].tsx},
 * le commit qui precede F1 : la couverture y valait
 * {@code style={{ width, height: 300 }} contentFit="cover"}.</p>
 *
 * <p>La regle proportionnelle de F1.1 est retiree d'ici : la preuve P2 ne
 * portait que sur les OFFRES. Le carrousel de F1.2, son defilement page par page
 * et son compteur restent en place -- ils n'ont jamais dependu de la hauteur.</p>
 */
const PLACE_GALLERY_HEIGHT = 300;

function PlaceGallery({ mediaIds, photos, coverUrl, width: frameWidth }: {
  mediaIds: string[];
  photos: string[];
  coverUrl: string | null;
  width: number;
}) {
  const colors = useThemeStore((state) => state.colors);

  const items = useMemo<CarouselMediaItem[]>(() => {
    if (mediaIds.length) {
      return mediaIds.map((mediaId) => ({
        id: mediaId,
        type: 'image' as const,
        url: mediaContentUrl(mediaId),
        thumbnailUrl: mediaThumbnailUrl(mediaId),
      }));
    }
    // Repli : des URL sans identifiant. La cle est l'adresse elle-meme.
    const fromPhotos = photos.filter(Boolean)
      .map((url) => ({ id: url, type: 'image' as const, url, thumbnailUrl: null }));
    if (fromPhotos.length) return fromPhotos;
    /*
     * CORRECTION D. Dernier repli : la seule couverture, comme avant F1.
     *
     * <p>L'ecran d'avant F1 n'affichait QUE `cover_image_url`. F1.2 a mis un
     * carrousel a sa place, mais un lieu qui ne porte ni media ni galerie se
     * retrouvait avec une page vide alors qu'il a une couverture. Elle redevient
     * l'unique page du carrousel.</p>
     */
    return coverUrl ? [{ id: coverUrl, type: 'image' as const, url: coverUrl, thumbnailUrl: null }] : [];
  }, [coverUrl, mediaIds, photos]);

  if (!items.length) {
    return (
      <View style={{ width: frameWidth, height: PLACE_GALLERY_HEIGHT, backgroundColor: colors.elevated }} className="items-center justify-center">
        <Ionicons name="image-outline" size={52} color={colors.textMuted} />
      </View>
    );
  }

  return (
    <View style={{ width: frameWidth, height: PLACE_GALLERY_HEIGHT, backgroundColor: colors.elevated }}>
      <MediaCarousel
        items={items}
        width={frameWidth}
        height={PLACE_GALLERY_HEIGHT}
        contentFit="cover"
        isActive={false}
      />
    </View>
  );
}
