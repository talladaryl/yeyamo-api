import { doualaDatePart } from '@/features/partner-shared/douala-time';
import { useMemo, useState } from 'react';
import { ActivityIndicator, ScrollView, Text, TouchableOpacity, useWindowDimensions, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { ErrorState } from '@/components/ui/ViewStates';
import { mediaContentUrl, mediaThumbnailUrl } from '@/services/api/contracts';
import { MediaCarousel, type CarouselMediaItem } from '@/components/media/MediaCarousel';
import { useThemeStore } from '@/features/theme/theme.store';
import { usePublicOffer } from '@/features/offers/useOffers';
import { amountDue } from '@/features/offers/deposit';
import { buyerAmountDue, paymentsClosedNotice } from '@/features/payments/payments';
import ENV from '@/config/env';
import { conditionsSentence } from '@/features/offers/cancellation';
import { formatDate, formatTime, formatPrice } from '@/features/language/format';
import type { OfferSlot } from '@/features/offers/offers.types';
import { useTypedT as useT, useAppLanguage } from '@/features/language/useT';

/**
 * La hauteur de la couverture d'une offre (correction D).
 *
 * <p>La MEME valeur et le MEME remplissage que la couverture d'un evenement :
 * 280 points, en `cover`. C'est la demande de Daryl, et c'est net -- une image
 * remplit son cadre, sans bande vide, quelle que soit sa proportion reelle.</p>
 *
 * <p>Les deux formes precedentes laissaient l'image a sa dimension reelle :
 * F1.1 faisait epouser au cadre la proportion du premier media, et avant F1 le
 * cadre valait le repli 4:5 de la largeur avec un remplissage `contain`. Dans les
 * deux cas une photo paysage laissait du vide au-dessus et au-dessous, et une
 * photo portrait sur les cotes.</p>
 *
 * <p>Une hauteur fixe est aussi ce que le carrousel exige : toutes ses pages ont
 * la meme hauteur, sinon le defilement page par page saute.</p>
 */
const OFFER_COVER_HEIGHT = 280;

export default function PublicOfferScreen() {
  const t = useT();
  const language = useAppLanguage();
  const params = useLocalSearchParams<{ id?: string }>();
  const offerId = Array.isArray(params.id) ? params.id[0] ?? '' : params.id ?? '';
  const router = useRouter();
  const { width } = useWindowDimensions();
  const colors = useThemeStore((state) => state.colors);
  const query = usePublicOffer(offerId);
  const offer = query.data;

  /*
   * H2 3.7. Les images de l'offre, et le cadre qui les porte.
   *
   * La couverture vient en PREMIER puis les autres, sans doublon : `coverMediaId`
   * figure aussi dans `mediaIds` pour certaines offres, et la meme image deux
   * fois dans un carrousel se verrait.
   */
  const carouselItems = useMemo<CarouselMediaItem[]>(() => {
    const ids = [offer?.coverMediaId, ...(offer?.mediaIds ?? [])]
      .filter((id): id is string => Boolean(id));
    return [...new Set(ids)].map((mediaId) => ({
      id: mediaId,
      type: 'image' as const,
      url: mediaContentUrl(mediaId),
      thumbnailUrl: mediaThumbnailUrl(mediaId),
    }));
  }, [offer?.coverMediaId, offer?.mediaIds]);


  const [day, setDay] = useState<string | null>(null);
  const [slotId, setSlotId] = useState<string | null>(null);
  const [partySize, setPartySize] = useState(1);

  // Les créneaux ouverts et non complets, groupés par jour à l'heure de Douala.
  const days = useMemo(() => groupByDay(offer?.slots ?? []), [offer?.slots]);
  const selectedDay = day ?? days[0]?.[0] ?? null;
  const daySlots = days.find(([label]) => label === selectedDay)?.[1] ?? [];
  const slot = daySlots.find((item) => item.id === slotId) ?? daySlots[0] ?? null;

  if (query.isPending) {
    return <SafeScreen><ActivityIndicator className="mt-20" color={colors.primary} /></SafeScreen>;
  }
  if (query.isError || !offer) {
    return (
      <SafeScreen>
        <ErrorState
          title={t('offers.unavailable')}
          message={t('offers.oneLoadFailed')}
          retry={() => void query.refetch()}
        />
      </SafeScreen>
    );
  }

  const table = offer.kind === 'TABLE';
  const free = offer.unitPrice <= 0;
  const maxParty = Math.min(offer.maxPartySize, slot?.available ?? offer.maxPartySize);
  const party = Math.min(Math.max(1, partySize), Math.max(1, maxParty));
  // R2 lot B : meme miroir que sur l'ecran de reservation. La fiche ne doit pas
  // annoncer un acompte que la reservation ne demandera pas.
  const grossDue = amountDue(offer.kind, offer.unitPrice, party, offer.depositRate);
  const due = buyerAmountDue(grossDue, ENV.PAYMENTS_ENABLED);
  const paymentsNotice = grossDue > 0 ? paymentsClosedNotice('offer', ENV.PAYMENTS_ENABLED) : null;

  return (
    <SafeScreen>
      <ScrollView contentContainerStyle={{ paddingBottom: 40 }}>
        {/*
          H2 3.7. Toutes les images de l'offre, en un carrousel.

          Avant : une couverture 16:9 recadree, puis une rangee de vignettes de
          110x78 -- egalement recadrees -- qu'on ne pouvait qu'effleurer du
          regard. Les images suivantes n'etaient donc jamais vues en grand, et la
          couverture perdait son sujet des qu'elle n'etait pas en 16:9.

          Le composant partage porte deja le defilement horizontal, la pastille
          « 2/5 » (`carouselCounterLabel`) et son masquage pour une image unique.

          CORRECTION D. Le cadre est traite EXACTEMENT comme celui d'un
          evenement : une hauteur fixe en points, la meme pour toutes les pages,
          et un remplissage `cover`. Les deux formes precedentes sont ecartees --
          la proportion du premier media (F1.1) et le repli 4:5 en `contain`
          (avant F1) -- parce que toutes deux laissaient l'image a sa dimension
          reelle dans le cadre, donc des bandes vides sur les cotes ou au-dessus.
        */}
        <View style={{ backgroundColor: colors.elevated }}>
          {carouselItems.length ? (
            /*
              G3 R35 — LE défaut, et il tenait en un `TouchableOpacity`.
 
              Le carrousel était enveloppé dans un `TouchableOpacity` qui ne
              faisait RIEN (`onPress={() => undefined}`, posé « en attendant » la
              visionneuse plein écran). Or un touchable devient le répondeur du
              geste : il capturait le balayage horizontal avant que la `FlatList`
              interne — qui a pourtant `pagingEnabled` et tout ce qu'il faut —
              puisse le réclamer. La pastille « 2/5 » s'affichait donc, figée sur
              la première page, et rien ne défilait. C'est exactement ce que la
              recette décrit.
 
              Le libellé d'accessibilité est conservé, posé sur le carrousel
              lui-même : il informait, il ne servait pas à capter l'appui.
            */
            <MediaCarousel
              items={carouselItems}
              width={width}
              height={OFFER_COVER_HEIGHT}
              contentFit="cover"
              isActive={false}
              accessibilityLabel={carouselItems.length > 1
                ? t('offers.carouselLabel', { total: carouselItems.length })
                : t('offers.imageLabel')}
            />
          ) : (
            <View style={{ height: OFFER_COVER_HEIGHT }} className="items-center justify-center">
              <Icon library="feather" name="image" size={30} color={colors.textMuted} />
            </View>
          )}
          <TouchableOpacity
            onPress={() => router.back()}
            accessibilityRole="button"
            accessibilityLabel={t('common.back')}
            className="absolute left-4 top-4 h-11 w-11 items-center justify-center rounded-full"
            style={{ backgroundColor: 'rgba(0,0,0,0.55)' }}
          >
            <Icon name="arrow-back" size={22} color={colors.onPrimary} />
          </TouchableOpacity>
        </View>

        <View className="px-4 pt-4">
          <Text className="text-xs font-bold uppercase" style={{ color: colors.primary }}>
            {table ? t('offers.table') : t('offers.activity')}
          </Text>
          <Text className="mt-1 text-2xl font-extrabold" style={{ color: colors.text }}>{offer.title}</Text>
          <Text className="mt-2 text-sm font-bold" style={{ color: colors.text }}>
            {free
              ? t('common.free')
              : table
                ? t('offers.perCoverAverage', { price: formatPrice(offer.unitPrice, language) })
                : t('offers.perPerson', { price: formatPrice(offer.unitPrice, language) })}
          </Text>

          {offer.locationName ? (
            <View className="mt-4 flex-row items-start">
              <Icon library="feather" name="map-pin" size={16} color={colors.textSecondary} />
              <View className="ml-2 flex-1">
                <Text className="text-sm font-semibold" style={{ color: colors.text }}>{offer.locationName}</Text>
                {offer.locationAddress ? (
                  <Text className="text-xs" style={{ color: colors.textSecondary }}>{offer.locationAddress}</Text>
                ) : null}
                {/* Le lieu vient d'une proposition du partenaire : le dire évite une
                    adresse prise pour un lieu vérifié par YeYamo. */}
                {offer.placePendingVerification ? (
                  <Text className="mt-1 text-xs" style={{ color: colors.textMuted }}>
                    {t('offers.placeBeingVerified')}
                  </Text>
                ) : null}
              </View>
            </View>
          ) : null}

          {offer.description ? (
            <Text className="mt-4 text-sm leading-6" style={{ color: colors.textSecondary }}>
              {offer.description}
            </Text>
          ) : null}

          <View
            className="mt-5 p-4"
            style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
          >
            <Text className="text-sm font-bold" style={{ color: colors.text }}>{t('offers.cancellationTerms')}</Text>
            <Text className="mt-1.5 text-xs leading-5" style={{ color: colors.textSecondary }}>
              {conditionsSentence({
                kind: offer.kind,
                cancellationWindow: offer.cancellationWindow,
                lateToleranceMinutes: offer.lateToleranceMinutes,
                paid: !free,
              })}
            </Text>
          </View>

          <Text className="mt-6 text-sm font-bold" style={{ color: colors.text }}>{t('offers.chooseDate')}</Text>
          {days.length === 0 ? (
            <Text className="mt-2 text-sm" style={{ color: colors.textSecondary }}>
              {t('offers.noSlotOpen')}
            </Text>
          ) : (
            <>
              <ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerStyle={{ paddingVertical: 10, gap: 8 }}>
                {days.map(([label, slots]) => {
                  const active = label === selectedDay;
                  return (
                    <TouchableOpacity
                      key={label}
                      onPress={() => { setDay(label); setSlotId(null); }}
                      accessibilityRole="button"
                      accessibilityState={{ selected: active }}
                      className="px-4"
                      style={{
                        minHeight: 44,
                        justifyContent: 'center',
                        borderRadius: 12,
                        backgroundColor: active ? colors.primary : colors.elevated,
                      }}
                    >
                      <Text className="text-xs font-bold" style={{ color: active ? '#FFFFFF' : colors.textSecondary }}>
                        {formatDate(slots[0].startsAt, language)}
                      </Text>
                    </TouchableOpacity>
                  );
                })}
              </ScrollView>

              <Text className="mt-2 text-sm font-bold" style={{ color: colors.text }}>{t('offers.chooseTime')}</Text>
              <View className="mt-2 flex-row flex-wrap gap-2">
                {daySlots.map((item) => {
                  const active = item.id === slot?.id;
                  return (
                    <TouchableOpacity
                      key={item.id}
                      onPress={() => { setSlotId(item.id); setPartySize((size) => Math.min(size, item.available)); }}
                      accessibilityRole="button"
                      accessibilityState={{ selected: active }}
                      className="px-4"
                      style={{
                        minHeight: 44,
                        justifyContent: 'center',
                        borderRadius: 12,
                        borderWidth: 1,
                        borderColor: active ? colors.primary : colors.border,
                        backgroundColor: active ? colors.accentSoft : colors.card,
                      }}
                    >
                      <Text className="text-sm font-bold" style={{ color: active ? colors.primary : colors.text }}>
                        {formatTime(item.startsAt, language)}
                      </Text>
                      <Text className="text-[11px]" style={{ color: colors.textMuted }}>
                        {t(table ? 'offers.availableCovers' : 'places.available', { count: item.available })}
                      </Text>
                    </TouchableOpacity>
                  );
                })}
              </View>

              <Text className="mt-6 text-sm font-bold" style={{ color: colors.text }}>
                {table ? t('offers.coversCount') : t('offers.peopleCount')}
              </Text>
              <View className="mt-2 flex-row items-center gap-5">
                <TouchableOpacity
                  onPress={() => setPartySize(Math.max(1, party - 1))}
                  disabled={party <= 1}
                  accessibilityRole="button"
                  accessibilityLabel={t('offers.removePerson')}
                  className="h-11 w-11 items-center justify-center rounded-full"
                  style={{ backgroundColor: colors.elevated, opacity: party <= 1 ? 0.4 : 1 }}
                >
                  <Icon library="feather" name="minus" size={18} color={colors.text} />
                </TouchableOpacity>
                <Text className="text-lg font-extrabold" style={{ color: colors.text }}>{party}</Text>
                <TouchableOpacity
                  onPress={() => setPartySize(Math.min(maxParty, party + 1))}
                  disabled={party >= maxParty}
                  accessibilityRole="button"
                  accessibilityLabel={t('offers.addPerson')}
                  className="h-11 w-11 items-center justify-center rounded-full"
                  style={{ backgroundColor: colors.elevated, opacity: party >= maxParty ? 0.4 : 1 }}
                >
                  <Icon library="feather" name="plus" size={18} color={colors.text} />
                </TouchableOpacity>
                <Text className="flex-1 text-xs" style={{ color: colors.textMuted }}>
                  {t('offers.maxOnSlot', { max: maxParty })}
                </Text>
              </View>

              {/* L'aperçu du montant : pour une table, seul l'acompte est prélevé, et
                  le solde se règle sur place. Le montant exact vient du serveur. */}
              <View
                className="mt-5 p-4"
                style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
              >
                <View className="flex-row items-center">
                  <Text className="text-sm" style={{ color: colors.textSecondary }}>
                    {free ? t('offers.toPay') : table ? t('offers.depositToPay') : t('offers.toPay')}
                  </Text>
                  <Text className="ml-auto text-base font-extrabold" style={{ color: colors.text }}>
                    {free ? t('common.free') : formatPrice(due, language)}
                  </Text>
                </View>
                {table && !free ? (
                  <Text className="mt-1 text-xs" style={{ color: colors.textMuted }}>
                    {t('offers.depositDeducted')}
                  </Text>
                ) : null}
                {/* R2 lot B : l'offre a un prix, mais aucun acompte ne sera demande. */}
                {paymentsNotice ? (
                  <Text className="mt-1 text-xs" style={{ color: colors.textMuted }}>
                    {paymentsNotice}
                  </Text>
                ) : null}
              </View>

              <View className="mt-5">
                <Button
                  label={free ? t('offers.book') : t('common.continue')}
                  disabled={!slot}
                  onPress={() => {
                    if (!slot) return;
                    router.push(`/(offers)/${offerId}/book?slotId=${slot.id}&partySize=${party}`);
                  }}
                />
              </View>
            </>
          )}
        </View>
      </ScrollView>
    </SafeScreen>
  );
}

/** Les créneaux réservables, groupés par jour et dans l'ordre. */
function groupByDay(slots: readonly OfferSlot[]): [string, OfferSlot[]][] {
  const groups = new Map<string, OfferSlot[]>();
  const bookable = slots
    .filter((slot) => slot.open && slot.available > 0)
    .sort((left, right) => left.startsAt.localeCompare(right.startsAt));
  for (const slot of bookable) {
    const day = doualaDatePart(slot.startsAt);
    const existing = groups.get(day);
    if (existing) existing.push(slot);
    else groups.set(day, [slot]);
  }
  return [...groups.entries()];
}
