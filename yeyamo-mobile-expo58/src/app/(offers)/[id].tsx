import { useMemo, useState } from 'react';
import { ActivityIndicator, ScrollView, Text, TouchableOpacity, useWindowDimensions, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { ErrorState } from '@/components/ui/ViewStates';
import { mediaContentUrl, mediaThumbnailUrl } from '@/services/api/contracts';
import { MediaCarousel, type CarouselMediaItem } from '@/components/media/MediaCarousel';
import { useFirstMediaFrame } from '@/features/media/useFirstMediaFrame';
import { useThemeStore } from '@/features/theme/theme.store';
import { usePublicOffer } from '@/features/offers/useOffers';
import { amountDue } from '@/features/offers/deposit';
import { buyerAmountDue, paymentsClosedNotice } from '@/features/payments/payments';
import ENV from '@/config/env';
import { conditionsSentence } from '@/features/offers/cancellation';
import { formatDoualaDay, formatDoualaTime, formatPrice } from '@/features/partner-shared/douala-time';
import type { OfferSlot } from '@/features/offers/offers.types';

export default function PublicOfferScreen() {
  const params = useLocalSearchParams<{ id?: string }>();
  const offerId = Array.isArray(params.id) ? params.id[0] ?? '' : params.id ?? '';
  const router = useRouter();
  const { width, height } = useWindowDimensions();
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

  /*
   * F1.1 et preuve P2. Ce cadre etait pose SANS AUCUNE DIMENSION : `mediaFrame`
   * retombait donc toujours sur le repli, et `contentFit` etait fige a
   * `contain`. D'ou les grandes bandes vides au-dessus et au-dessous de
   * « Visite Foumban » (paysage) et sur les cotes de « Visite Park » (portrait).
   *
   * Le cadre suit maintenant la proportion reelle du PREMIER media, par la meme
   * regle que la page d'un evenement et le detail d'une publication.
   *
   * Pourquoi la dimension ne vient PAS de booking-service : le client la demande
   * directement a media-service, qui la connait (orientation EXIF et ffprobe), et
   * la garde une heure. La faire transiter par booking-service imposerait un
   * appel a media-service a CHAQUE lecture d'offre -- exactement le defaut de
   * latence que F0.2 vient de corriger sur la creation d'un lieu, et pour une
   * donnee que le client sait deja obtenir seul.
   */
  const coverFrame = useFirstMediaFrame({
    mediaId: carouselItems[0]?.id ?? null,
    url: carouselItems[0]?.url ?? null,
    frameWidth: width,
    visibleHeight: height,
  });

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
          title="Offre indisponible"
          message="Cette offre n’a pas pu être chargée. Réessayez dans un instant."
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
          Le cadre vient de `mediaFrame`, la meme regle que le fil : borne entre
          9:16 et 1,91:1, plafonne a 75 % de la hauteur visible.

          `contain` : l'offre ne transporte PAS les dimensions de ses medias --
          `PublicOffer` n'a ni largeur ni hauteur --, donc le cadre prend le repli
          documente de la regle. Afficher le media EN ENTIER dans ce cadre est
          alors la seule facon de ne jamais le recadrer, quel que soit son vrai
          rapport. Pour que le cadre epouse ce rapport, il faudrait que le serveur
          rende les dimensions, comme il le fait pour le fil.
        */}
        <View style={{ backgroundColor: colors.elevated }}>
          {carouselItems.length ? (
            <TouchableOpacity
              activeOpacity={1}
              accessibilityRole="imagebutton"
              accessibilityLabel={carouselItems.length > 1
                ? `Images de l’offre, ${carouselItems.length} au total`
                : 'Image de l’offre'}
              /* La visionneuse plein ecran viendra plus tard : l'appui est deja
                 capte ici, et ne fait rien d'autre pour l'instant. */
              onPress={() => undefined}
            >
              <MediaCarousel
                items={carouselItems}
                width={coverFrame.width}
                height={coverFrame.height}
                /* F1.1 : `contain` seulement quand le media ne remplit pas le
                   cadre borne -- sinon il le remplit, sans bandes. */
                contentFit={coverFrame.contain ? 'contain' : 'cover'}
                isActive={false}
              />
            </TouchableOpacity>
          ) : (
            <View style={{ height: coverFrame.height }} className="items-center justify-center">
              <Icon library="feather" name="image" size={30} color={colors.textMuted} />
            </View>
          )}
          <TouchableOpacity
            onPress={() => router.back()}
            accessibilityRole="button"
            accessibilityLabel="Retour"
            className="absolute left-4 top-4 h-11 w-11 items-center justify-center rounded-full"
            style={{ backgroundColor: 'rgba(0,0,0,0.55)' }}
          >
            <Icon name="arrow-back" size={22} color={colors.onPrimary} />
          </TouchableOpacity>
        </View>

        <View className="px-4 pt-4">
          <Text className="text-xs font-bold uppercase" style={{ color: colors.primary }}>
            {table ? 'Table' : 'Activité'}
          </Text>
          <Text className="mt-1 text-2xl font-extrabold" style={{ color: colors.text }}>{offer.title}</Text>
          <Text className="mt-2 text-sm font-bold" style={{ color: colors.text }}>
            {free
              ? 'Gratuit'
              : table
                ? `${formatPrice(offer.unitPrice)} par couvert en moyenne`
                : `${formatPrice(offer.unitPrice)} par personne`}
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
                    Lieu en cours de vérification par YeYamo.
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
            <Text className="text-sm font-bold" style={{ color: colors.text }}>Conditions d’annulation</Text>
            <Text className="mt-1.5 text-xs leading-5" style={{ color: colors.textSecondary }}>
              {conditionsSentence({
                kind: offer.kind,
                cancellationWindow: offer.cancellationWindow,
                lateToleranceMinutes: offer.lateToleranceMinutes,
                paid: !free,
              })}
            </Text>
          </View>

          <Text className="mt-6 text-sm font-bold" style={{ color: colors.text }}>Choisir une date</Text>
          {days.length === 0 ? (
            <Text className="mt-2 text-sm" style={{ color: colors.textSecondary }}>
              Aucun créneau n’est ouvert pour le moment.
            </Text>
          ) : (
            <>
              <ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerStyle={{ paddingVertical: 10, gap: 8 }}>
                {days.map(([label]) => {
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
                        {label}
                      </Text>
                    </TouchableOpacity>
                  );
                })}
              </ScrollView>

              <Text className="mt-2 text-sm font-bold" style={{ color: colors.text }}>Choisir une heure</Text>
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
                        {formatDoualaTime(item.startsAt)}
                      </Text>
                      <Text className="text-[11px]" style={{ color: colors.textMuted }}>
                        {item.available} {table ? 'couverts' : 'places'}
                      </Text>
                    </TouchableOpacity>
                  );
                })}
              </View>

              <Text className="mt-6 text-sm font-bold" style={{ color: colors.text }}>
                {table ? 'Nombre de couverts' : 'Nombre de personnes'}
              </Text>
              <View className="mt-2 flex-row items-center gap-5">
                <TouchableOpacity
                  onPress={() => setPartySize(Math.max(1, party - 1))}
                  disabled={party <= 1}
                  accessibilityRole="button"
                  accessibilityLabel="Retirer une personne"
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
                  accessibilityLabel="Ajouter une personne"
                  className="h-11 w-11 items-center justify-center rounded-full"
                  style={{ backgroundColor: colors.elevated, opacity: party >= maxParty ? 0.4 : 1 }}
                >
                  <Icon library="feather" name="plus" size={18} color={colors.text} />
                </TouchableOpacity>
                <Text className="flex-1 text-xs" style={{ color: colors.textMuted }}>
                  {maxParty} au maximum sur ce créneau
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
                    {free ? 'À payer' : table ? 'Acompte à payer' : 'À payer'}
                  </Text>
                  <Text className="ml-auto text-base font-extrabold" style={{ color: colors.text }}>
                    {free ? 'Gratuit' : formatPrice(due)}
                  </Text>
                </View>
                {table && !free ? (
                  <Text className="mt-1 text-xs" style={{ color: colors.textMuted }}>
                    Déduit de votre note. Le solde se règle sur place.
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
                  label={free ? 'Réserver' : 'Continuer'}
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
    const day = formatDoualaDay(slot.startsAt);
    const existing = groups.get(day);
    if (existing) existing.push(slot);
    else groups.set(day, [slot]);
  }
  return [...groups.entries()];
}
