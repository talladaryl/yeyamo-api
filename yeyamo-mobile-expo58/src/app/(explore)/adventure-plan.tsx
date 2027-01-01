import { useEffect, useMemo, useState } from 'react';
import { Alert, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { Stack, useLocalSearchParams, useRouter, type Href } from 'expo-router';
import { SafeAreaView } from 'react-native-safe-area-context';
import { Button } from '@/components/ui/Button';
import { EmptyState, LoadingState } from '@/components/ui/ViewStates';
import { Image } from 'expo-image';
import { Icon } from '@/components/ui/Icon';
import { adventureTargetHref } from '@/features/explore/adventure-target';
import { mediaThumbnailUrl } from '@/services/api/contracts';
import { useAdventurePlan, useCreateAdventurePlan, useSkipAdventureRecommendation } from '@/features/explore/adventure.hooks';
import { useAdventureStore } from '@/features/explore/adventure.store';
import type { AdventureAvailabilityStatus, AdventureCriteria, AdventureDay, AdventurePartyType, AdventureRecommendation } from '@/features/explore/adventure.types';
import { useThemeStore } from '@/features/theme/theme.store';
import { useCountries } from '@/features/country/country.hooks';
import {
  adventureNoResultsLabel,
  adventureTimeLabel,
  adventureWarningLabel,
} from '@/features/explore/adventure.codes';
import { formatCalendarDate, formatCalendarDayMonth, formatCalendarDayMonthShort, formatCalendarWeekdayDayMonth, formatNumber } from '@/features/language/format';
import { useT } from '@/features/language/useT';

type Traducteur = (key: string, values?: Record<string, string | number>) => string;

/**
 * T2b. Ces quatre aides etaient figees en francais, et `formatDate` posait
 * midi (`new Date(annee, mois, jour, 12)`) pour se premunir du decalage de
 * fuseau -- l'aveu qu'une date `AAAA-MM-JJ` n'est pas un instant mais une case
 * du calendrier. `formatCalendarDayMonth*` lit les trois nombres sans aucun
 * decalage : le contournement par midi disparait avec sa cause.
 */
function partyLabel(t: Traducteur, type: AdventurePartyType): string {
  if (type === 'SOLO') return t('adventure.partySolo');
  if (type === 'FAMILY') return t('adventure.partyFamilyLabel');
  if (type === 'FRIENDS') return t('adventure.partyFriendsLabel');
  return t('adventure.partyCoupleLabel');
}

function formatBudget(t: Traducteur, criteria: AdventureCriteria) {
  /*
   * La devise vient du serveur et reste telle quelle ; seuls les SEPARATEURS de
   * milliers suivent la langue, par `formatNumber`.
   */
  const currency = criteria.currencyCode ?? '';
  const montant = (value: number | null | undefined) =>
    value == null ? '—' : `${formatNumber(value)} ${currency}`.trim();
  if (criteria.budgetTier === 'CUSTOM') return t('adventure.budgetMax', { amount: montant(criteria.maximumAmount) });
  if (criteria.budgetTier === 'PREMIUM') return t('adventure.budgetFrom', { amount: montant(criteria.minimumAmount) });
  if (criteria.minimumAmount != null || criteria.maximumAmount != null) {
    return t('adventure.budgetRange', { min: montant(criteria.minimumAmount), max: montant(criteria.maximumAmount) });
  }
  return t('adventure.budgetUnset');
}

function availabilityLabel(t: Traducteur, status: AdventureAvailabilityStatus) {
  if (status === 'CONFIRMED') return t('adventure.availabilityConfirmed');
  if (status === 'UNAVAILABLE') return t('adventure.unavailableStatus');
  if (status === 'CANCELLED') return t('adventure.cancelled');
  return t('adventure.availabilityPending');
}

export default function AdventurePlanScreen() {
  const t = useT();
  const router = useRouter();
  const params = useLocalSearchParams<{ planId?: string | string[] }>();
  const planId = typeof params.planId === 'string' ? params.planId : undefined;
  const colors = useThemeStore((state) => state.colors);
  const previewDraft = useAdventureStore((state) => state.previewDraft);
  const clearPreviewDraft = useAdventureStore((state) => state.clearPreviewDraft);
  const savedPlan = useAdventurePlan(planId);
  const createPlan = useCreateAdventurePlan();
  const skipRecommendation = useSkipAdventureRecommendation(planId);
  const criteria = planId ? savedPlan.data?.criteria : previewDraft?.preview.normalizedCriteria;
  const days = planId ? savedPlan.data?.days : previewDraft?.preview.days;
  const [selectedDate, setSelectedDate] = useState<string>();

  useEffect(() => {
    if (days?.length && (!selectedDate || !days.some((day) => day.date === selectedDate))) setSelectedDate(days[0].date);
  }, [days, selectedDate]);

  const selectedDay = useMemo(() => days?.find((day) => day.date === selectedDate), [days, selectedDate]);
  const isPreview = !planId;
  /**
   * Le titre de l'écran (P3 d).
   *
   * <p>Il disait « Aperçu de mon aventure » avec, en sous-titre, « CM · 5 jours ».
   * Un code pays sur deux lettres n'est pas un lieu. Le nom du pays vient du
   * référentiel déjà chargé ailleurs dans l'application ; faute de nom, on écrit
   * seulement la période — jamais le code.</p>
   */
  const countries = useCountries();
  const countryName = useMemo(
    () => (countries.data ?? []).find((country) => country.code === criteria?.countryCode)?.name ?? null,
    [countries.data, criteria?.countryCode],
  );
  const title = useMemo(() => {
    if (!criteria) return isPreview ? t('adventure.previewTitle') : t('adventure.myAdventure');
    const period = t('adventure.period', {
      start: formatCalendarDayMonthShort(criteria.startDate),
      end: formatCalendarDayMonthShort(criteria.endDate),
    });
    /*
     * F5.3. Le nom vient du serveur, et il est desormais FRANCAIS : la migration
     * V10 de country-config-service a corrige « Cameroon » en « Cameroun ». Le
     * titre disait « Aventure au Cameroon ».
     *
     * La preposition « au » reste ecrite ici parce qu'un seul pays est ouvert
     * (F4.1) et qu'elle lui convient. Rouvrir un pays demandera de la choisir
     * selon le nom -- « en Cote d'Ivoire », « au Senegal » -- et c'est signale
     * dans le rapport plutot que devine maintenant.
     */
    /*
     * T2b. La tournure ANGLAISE n'a pas de preposition : « {{country}} adventure »
     * contre « Aventure au {{country}} ». Le commentaire F5.3 ci-dessus signalait
     * deja que « au » ne conviendrait pas a « en Cote d'Ivoire » ; en anglais le
     * probleme n'existe pas.
     *
     * <p>Le NOM du pays, lui, reste celui du serveur : `CountryDto` ne porte
     * aucun `localizedNames`, contrairement a `AdministrativeAreaDto`. Le titre
     * anglais dira donc « Cameroun adventure » tant qu'une colonne
     * `localized_names` n'existe pas sur `countries` -- dette signalee pour T4.</p>
     */
    return countryName
      ? t('adventure.titleWithCountry', { country: countryName, period })
      : t('adventure.titleWithoutCountry', { period });
  }, [countryName, criteria, isPreview, t]);

  const savePreview = async () => {
    if (!previewDraft || createPlan.isPending) return;
    try {
      const saved = await createPlan.mutateAsync(previewDraft.request);
      clearPreviewDraft();
      router.replace({ pathname: '/(explore)/adventure-plan', params: { planId: saved.id } });
    } catch {
      Alert.alert(t('adventure.saveFailedTitle'), t('adventure.saveFailed'));
    }
  };

  const skip = (recommendation: AdventureRecommendation) => {
    if (!planId || skipRecommendation.isPending) return;
    Alert.alert(t('adventure.skipQuestion'), t('adventure.skipHint'), [
      { text: t('common.cancel'), style: 'cancel' },
      {
        text: t('explore.skip'),
        style: 'destructive',
        onPress: () => {
          void skipRecommendation.mutateAsync(recommendation.recommendationId).then((result) => {
            if (!result.replacement) Alert.alert(t('adventure.noAlternativeTitle'), t('adventure.noAlternative'));
          }).catch(() => Alert.alert(t('adventure.actionFailedTitle'), t('adventure.skipFailed')));
        },
      },
    ]);
  };

  if (planId && savedPlan.isPending) {
    return <SafeAreaView className="flex-1" edges={['top', 'bottom']} style={{ backgroundColor: colors.background }}><Stack.Screen options={{ headerShown: false }} /><LoadingState label={t('adventure.planLoading')} /></SafeAreaView>;
  }

  if (!criteria || !days || !selectedDay) {
    const unavailableMessage = planId && savedPlan.isError
      ? t('adventure.planGone')
      : t('adventure.startNew');
    return <SafeAreaView className="flex-1" edges={['top', 'bottom']} style={{ backgroundColor: colors.background }}><Stack.Screen options={{ headerShown: false }} /><View className="flex-1 px-6"><EmptyState title={t('adventure.notFound')} message={unavailableMessage} icon={<Icon name="compass-outline" size={56} color={colors.textMuted} />} /><Button label={t('adventure.create')} onPress={() => router.replace('/(explore)/adventure')} /></View></SafeAreaView>;
  }

  return (
    <SafeAreaView className="flex-1" edges={['top', 'bottom']} style={{ backgroundColor: colors.background }}>
      <Stack.Screen options={{ headerShown: false }} />
      <View className="flex-row items-center border-b px-3 py-2" style={{ borderColor: colors.border }}>
        <TouchableOpacity onPress={() => router.back()} className="h-11 w-11 items-center justify-center" accessibilityRole="button" accessibilityLabel={t('common.back')}><Icon name="chevron-back" size={26} color={colors.text} /></TouchableOpacity>
        {/* P3 d. Un titre lisible, et JAMAIS le code pays : « CM · 5 jours »
            ne dit rien à personne. Le nom du pays vient du référentiel déjà
            chargé ; s'il manque, on garde la seule période plutôt que de
            réafficher le code. */}
        <View className="ml-1 flex-1"><Text className="text-lg font-extrabold" style={{ color: colors.text }}>{title}</Text><Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }}>{t('adventure.daysCount', { count: days.length })} · {partyLabel(t, criteria.partyType)}</Text></View>
      </View>

      <ScrollView showsVerticalScrollIndicator={false} contentContainerStyle={{ paddingBottom: 160 }}>
        <View className="mx-4 mt-5 rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
          {/* P3 d. Les heures sans leurs secondes : le serveur sérialise une
              `LocalTime` en « 09:00:00 », et l'écran l'affichait tel quel. */}
          <View className="flex-row items-start"><View className="h-10 w-10 items-center justify-center rounded-xl" style={{ backgroundColor: `${colors.primary}18` }}><Icon name="calendar-outline" size={20} color={colors.primary} /></View><View className="ml-3 flex-1"><Text className="font-bold" style={{ color: colors.text }}>{formatCalendarDayMonth(criteria.startDate)} — {formatCalendarDate(criteria.endDate)}</Text><Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{adventureTimeLabel(criteria.startTime) ?? t('adventure.freeTime')} – {adventureTimeLabel(criteria.endTime) ?? t('adventure.freeTimeLower')} · {partyLabel(t, criteria.partyType)}</Text></View></View>
          <View className="mt-4 border-t pt-3" style={{ borderColor: colors.border }}><Text className="text-xs font-semibold" style={{ color: colors.text }}>{isPreview ? previewDraft?.interestLabels.join(' · ') || t('adventure.allInterests') : criteria.interestCodes.join(' · ') || t('adventure.allInterests')}</Text><Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{formatBudget(t, criteria)}</Text></View>
        </View>

        {/* P3 a et c. Plus aucun code brut : chaque avertissement passe par
            l'inventaire, et un code inconnu retombe sur une phrase générique. */}
        {isPreview && previewDraft?.preview.warnings.length ? <View className="mx-4 mt-4 border p-4" style={{ borderRadius: 12, backgroundColor: colors.elevated, borderColor: colors.border }}><Text className="font-bold" style={{ color: colors.text }}>{t('adventure.noteworthy')}</Text>{previewDraft.preview.warnings.map((warning) => <Text key={warning} className="mt-1 text-sm" style={{ color: colors.textSecondary }}>• {adventureWarningLabel(warning)}</Text>)}</View> : null}
        {/*
          P3 a. « NO_COMPATIBLE_CANDIDATES » devient une phrase et DEUX actions.

          <p>Le code s'affichait tel quel, sans rien à faire ensuite : la
          personne restait devant un planning vide. Les deux seules choses qui
          peuvent y changer quelque chose sont les centres d'intérêt et le
          budget — les deux mènent au même écran de critères, à l'étape
          correspondante.</p>
        */}
        {isPreview && previewDraft?.preview.noResultsReason ? (
          <View className="mx-4 mt-4 border p-4" style={{ borderRadius: 12, backgroundColor: colors.elevated, borderColor: colors.border }}>
            <Text className="text-sm" style={{ color: colors.text }}>{adventureNoResultsLabel(previewDraft.preview.noResultsReason)}</Text>
            <View className="mt-3 flex-row">
              <TouchableOpacity
                onPress={() => router.replace({ pathname: '/(explore)/adventure', params: { step: 'interests' } })}
                className="mr-3 min-h-11 justify-center"
                accessibilityRole="button"
                accessibilityLabel={t('adventure.editInterests')}
              >
                <Text className="text-sm font-extrabold" style={{ color: colors.primary }}>{t('adventure.editInterests')}</Text>
              </TouchableOpacity>
              <TouchableOpacity
                onPress={() => router.replace({ pathname: '/(explore)/adventure', params: { step: 'budget' } })}
                className="min-h-11 justify-center"
                accessibilityRole="button"
                accessibilityLabel={t('adventure.widenBudget')}
              >
                <Text className="text-sm font-extrabold" style={{ color: colors.primary }}>{t('adventure.widenBudget')}</Text>
              </TouchableOpacity>
            </View>
          </View>
        ) : null}

        <Text className="mx-4 mb-3 mt-6 text-base font-extrabold" style={{ color: colors.text }}>{t('adventure.dailyPlan')}</Text>
        <ScrollView horizontal showsHorizontalScrollIndicator={false} contentContainerStyle={{ paddingHorizontal: 16 }}>
          {days.map((day, index) => {
            const active = day.date === selectedDate;
            return <TouchableOpacity key={day.date} onPress={() => setSelectedDate(day.date)} className="mr-2 min-w-20 rounded-2xl border px-3 py-3" style={{ backgroundColor: active ? colors.primary : colors.card, borderColor: active ? colors.primary : colors.border }} accessibilityRole="tab" accessibilityState={{ selected: active }}><Text className="text-center text-[11px] font-bold" style={{ color: active ? '#FFFFFF' : colors.textSecondary }}>{t('adventure.dayNumber', { n: index + 1 })}</Text><Text className="mt-1 text-center text-xs font-bold" style={{ color: active ? '#FFFFFF' : colors.text }}>{formatCalendarDayMonthShort(day.date)}</Text></TouchableOpacity>;
          })}
        </ScrollView>

        <DayRecommendations day={selectedDay} isPreview={isPreview} onSkip={skip} isSkipping={skipRecommendation.isPending} />
      </ScrollView>
      <View className="border-t px-4 pb-4 pt-3" style={{ backgroundColor: colors.background, borderColor: colors.border }}>
        {isPreview ? <Button label={t('adventure.savePlan')} onPress={() => void savePreview()} isLoading={createPlan.isPending} disabled={createPlan.isPending} /> : <Button label={t('adventure.planSaved')} disabled />}
        <TouchableOpacity onPress={() => router.push('/(profile)/plannings')} className="items-center py-2" accessibilityRole="link"><Text className="text-sm font-bold" style={{ color: colors.primary }}>{t('adventure.seeMyPlans')}</Text></TouchableOpacity>
      </View>
    </SafeAreaView>
  );
}

function DayRecommendations({ day, isPreview, onSkip, isSkipping }: { day: AdventureDay; isPreview: boolean; onSkip: (recommendation: AdventureRecommendation) => void; isSkipping: boolean }) {
  const t = useT();
  const colors = useThemeStore((state) => state.colors);
  return <View className="mx-4 mt-5 rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
    {/* P3 d. `position` commence à ZÉRO côté serveur : la carte annonçait
        « Jour 0 ». Les onglets, eux, comptaient déjà depuis 1 — les deux se
        contredisaient sur le même écran. */}
    <Text className="text-base font-extrabold capitalize" style={{ color: colors.text }}>{t('adventure.dayNumber', { n: day.position + 1 })} · {formatCalendarWeekdayDayMonth(day.date)}</Text>
    {!day.items.length ? <View className="items-center px-3 py-8"><Icon name="compass-outline" size={42} color={colors.textMuted} /><Text className="mt-4 text-center text-lg font-semibold" style={{ color: colors.text }}>{t('adventure.noProposalToday')}</Text><Text className="mt-2 text-center text-sm" style={{ color: colors.textSecondary }}>{t('adventure.noCompatibleActivity')}</Text></View> : day.items.map((recommendation) => <RecommendationCard key={recommendation.recommendationId} recommendation={recommendation} isPreview={isPreview} onSkip={onSkip} isSkipping={isSkipping} />)}</View>;
}

/**
 * Une proposition : TOUCHABLE, et avec sa COUVERTURE (F5.1 et F5.2).
 *
 * <p><strong>Deux défauts d'un coup.</strong> La carte était un `View` sans
 * action : on voyait une proposition sans pouvoir l'ouvrir. Et elle portait une
 * icône d'étincelles, la même pour tout le monde — un hôtel, un concert et une
 * table de restaurant se ressemblaient trait pour trait.</p>
 *
 * <p>L'adresse de la fiche vient d'une règle pure, parce que l'identifiant n'est
 * pas le même selon le type : voir `adventureTargetHref`. Quand il n'y a pas de
 * fiche — un contenu culturel —, la carte reste non touchable plutôt que de
 * répondre à un appui par rien.</p>
 *
 * <p>Le repli sans couverture est un aplat, pas un dégradé, et son icône suit la
 * nature de la proposition : c'est la seule chose qui distingue encore un lieu
 * d'un événement quand l'image manque.</p>
 */
function RecommendationCard({ recommendation, isPreview, onSkip, isSkipping }: { recommendation: AdventureRecommendation; isPreview: boolean; onSkip: (recommendation: AdventureRecommendation) => void; isSkipping: boolean }) {
  const t = useT();
  const colors = useThemeStore((state) => state.colors);
  const router = useRouter();
  const href = adventureTargetHref(recommendation);
  const cover = <View className="h-16 w-16 overflow-hidden rounded-xl" style={{ backgroundColor: colors.elevated }}>
    {recommendation.imageMediaId
      ? <Image source={{ uri: mediaThumbnailUrl(recommendation.imageMediaId) }} style={{ width: 64, height: 64 }} contentFit="cover" />
      : <View className="h-16 w-16 items-center justify-center"><Icon name={fallbackIcon(recommendation.targetType)} size={22} color={colors.textMuted} /></View>}
  </View>;
  const body = <>
    <View className="flex-row">
      {cover}
      <View className="ml-3 flex-1">
        <Text className="font-bold" style={{ color: colors.text }}>{recommendation.title}</Text>
        {recommendation.locationLabel ? <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{recommendation.locationLabel}</Text> : null}
        <Text className="mt-1 text-xs" style={{ color: recommendation.availabilityStatus === 'UNAVAILABLE' || recommendation.availabilityStatus === 'CANCELLED' ? colors.primary : colors.textSecondary }}>{availabilityLabel(t, recommendation.availabilityStatus)}</Text>
        {/* P3 b. Un lieu sans prix connu n'est plus écarté : il est proposé, et
            la carte le dit. Un blanc laisserait croire qu'il est gratuit. */}
        {recommendation.price != null ? <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{formatNumber(recommendation.price)} {recommendation.currencyCode ?? ''}</Text> : <Text className="mt-1 text-xs" style={{ color: colors.textMuted }}>{t('adventure.priceUnknown')}</Text>}
      </View>
      {href ? <Icon name="chevron-forward" size={20} color={colors.textMuted} /> : null}
    </View>
    {!isPreview ? <TouchableOpacity disabled={isSkipping} onPress={() => onSkip(recommendation)} className="mt-3 self-start" accessibilityRole="button"><Text className="text-sm font-bold" style={{ color: isSkipping ? colors.textMuted : colors.primary }}>{t('adventure.skipProposal')}</Text></TouchableOpacity> : null}
  </>;
  const className = 'mt-4 rounded-xl border p-3';
  const style = { borderColor: colors.border, backgroundColor: colors.surface };
  return href
    ? <TouchableOpacity onPress={() => router.push(href as Href)} activeOpacity={0.8} className={className} style={style} accessibilityRole="button" accessibilityLabel={t('adventure.openRecommendation', { title: recommendation.title })}>{body}</TouchableOpacity>
    : <View className={className} style={style}>{body}</View>;
}

/** L'icône du repli, quand la proposition n'a pas de couverture (F5.2). */
function fallbackIcon(targetType: AdventureRecommendation['targetType']): string {
  switch (targetType) {
    case 'EVENT': return 'calendar-outline';
    case 'ACTIVITY': return 'ticket-outline';
    case 'CULTURE_CONTENT': return 'book-outline';
    default: return 'location-outline';
  }
}
