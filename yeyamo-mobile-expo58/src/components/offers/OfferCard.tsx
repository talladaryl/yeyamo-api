import { useTypedT } from '@/features/language/useT';

import { useMemo } from 'react';
import { Text, TouchableOpacity, useWindowDimensions, View } from 'react-native';
import { Icon } from '@/components/ui/Icon';
import { CardMediaStrip } from '@/components/explore/CardMediaStrip';
import { mediaContentUrl } from '@/services/api/contracts';
import { useThemeStore } from '@/features/theme/theme.store';
import { formatDoualaDateTime, formatPrice } from '@/features/partner-shared/douala-time';
import type { PublicOffer } from '@/features/offers/offers.types';

/**
 * La carte d'une offre reservable, partagee par « A reserver » et « Experiences ».
 *
 * <p><strong>AP 2.7 a.</strong> Elle vivait en bas de `(offers)/index.tsx`, non
 * exportee. L'ecran « Experiences », lui, interrogeait l'index de decouverte avec
 * le type {@code EXPERIENCE} -- un type qu'aucun consommateur n'indexe : il
 * n'etait donc jamais rien d'autre que vide. Il liste maintenant les offres de
 * type {@code ACTIVITY}, qui sont exactement ce que « Activites guidees et
 * ateliers » promet, et les deux ecrans dessinent la MEME carte plutot que deux
 * variantes qui divergeront.</p>
 */
export function OfferCard({ offer, onPress }: { offer: PublicOffer; onPress: () => void }) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const table = offer.kind === 'TABLE';
  const next = offer.slots.find((slot) => slot.open && slot.available > 0);
  const free = offer.unitPrice <= 0;

  /*
   * G3 R13. La couverture EN PREMIER, puis le reste de la galerie, sans
   * doublon : la couverture figure aussi dans `mediaIds` pour certaines offres,
   * et la meme image deux fois de suite ne se voit pas avancer. C'est la meme
   * deduplication que la fiche (`(offers)/[id].tsx:54-62`).
   */
  const galleryIds = useMemo(() => {
    const ids = [offer.coverMediaId, ...offer.mediaIds]
      .filter((id): id is string => Boolean(id));
    return Array.from(new Set(ids));
  }, [offer.coverMediaId, offer.mediaIds]);

  /*
   * La largeur du media, en points : la liste pose 16 points de marge de chaque
   * cote (`(offers)/index.tsx:91`) et la carte n'a pas de marge interne sur son
   * media. `CardMediaStrip` attend des points, pas un rapport.
   */
  const { width: windowWidth } = useWindowDimensions();
  const mediaWidth = windowWidth - 32;

  return (
    <TouchableOpacity
      onPress={onPress}
      accessibilityRole="button"
      accessibilityLabel={`${offer.title}, ${table ? 'table' : translate('offers.activity2')}`}
      className="mb-4 overflow-hidden"
      style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
    >
      {/*
        G3 R13 — la carte montre la GALERIE, plus seulement la couverture.
 
        <p>Elle n'affichait que `coverMediaId` alors que l'offre porte aussi
        `mediaIds` (`offers.types.ts:61-62`) : les autres images n'existaient
        nulle part avant la fiche.</p>
 
        <p><strong>Pourquoi la bande des lieux, et non le carrousel paginé.</strong>
        La carte entière est un `TouchableOpacity` — c'est elle qui ouvre
        l'offre. Un carrousel paginé placé dedans se ferait voler le balayage
        par ce touchable, exactement comme sur la fiche avant la correction de
        R35. La bande avance d'elle-même, sans geste à disputer : c'est
        précisément ce que font déjà les cartes de lieu
        (`TrendingPlaceCard:44`). Sur la FICHE, en revanche, le carrousel pagine
        sous le doigt — il n'y a plus de touchable pour le gêner.</p>
 
        <p>CORRECTION D : le cadre proportionnel 16/9 des offres n'est pas
        touché. La bande reçoit sa hauteur en points, calculée depuis ce même
        rapport.</p>
      */}
      <View style={{ aspectRatio: 16 / 9, backgroundColor: colors.elevated }}>
        {offer.coverMediaId || offer.mediaIds.length ? (
          <CardMediaStrip
            mediaIds={galleryIds}
            fallbackUrl={offer.coverMediaId ? mediaContentUrl(offer.coverMediaId) : null}
            width={mediaWidth}
            height={mediaWidth * 9 / 16}
            borderRadius={0}
          />
        ) : (
          <View className="flex-1 items-center justify-center">
            <Icon library="feather" name="image" size={26} color={colors.textMuted} />
          </View>
        )}
      </View>
      <View className="p-4">
        <Text className="text-xs font-bold uppercase" style={{ color: colors.primary }}>
          {table ? translate('offers.table') : translate('auth.partnerScreen.activity')}
        </Text>
        <Text className="mt-1 text-base font-extrabold" numberOfLines={2} style={{ color: colors.text }}>
          {offer.title}
        </Text>
        {offer.locationName ? (
          <Text className="mt-1 text-xs" numberOfLines={1} style={{ color: colors.textSecondary }}>
            {offer.locationName}
          </Text>
        ) : null}
        <Text className="mt-2 text-sm font-bold" style={{ color: colors.text }}>
          {free
            ? translate('common.free')
            : table
              ? translate('offers.v0PerGuestOnAverage', { v0: String(formatPrice(offer.unitPrice)) })
              : translate('partner.v0PerPerson', { v0: String(formatPrice(offer.unitPrice)) })}
        </Text>
        <Text className="mt-1 text-xs" style={{ color: colors.textMuted }}>
          {next ? translate('offers.nextSlotV0', { v0: String(formatDoualaDateTime(next.startsAt)) }) : translate('offers.noOpenTimeSlots')}
        </Text>
      </View>
    </TouchableOpacity>
  );
}
