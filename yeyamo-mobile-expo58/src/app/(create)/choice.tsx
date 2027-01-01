import { useTypedT } from '@/features/language/useT';
import { View, Text, ScrollView, TouchableOpacity } from 'react-native';
import { useRouter } from 'expo-router';
import { Icon } from '@/components/ui/Icon';
import { Button } from '@/components/ui/Button';
import { CreationOptionCard } from '@/components/create/CreationOptionCard';
import { LoadingState } from '@/components/ui/ViewStates';
import { useAuthStore } from '@/features/auth/auth.store';
import { usePartnerAccess } from '@/features/partner-dashboard/usePartnerAccess';
import { useCountryFeature } from '@/features/country/country.hooks';
import { useCountryStore } from '@/features/country/country.store';
import { useThemeStore } from '@/features/theme/theme.store';
import { traceCountryRuntime } from '@/features/country/country.runtime-trace';
import type { CreationOption } from '@/features/create/types';

function getCommonOptions(translate: ReturnType<typeof useTypedT>): CreationOption[] {
  return [
  { id: 'publication', title: translate('navigation.createAPost'), description: translate('create.shareAPhotoVideoOrText'), icon: 'phone-portrait', iconLibrary: 'ionicons', color: '#EF4444' },
  { id: 'story', title: translate('create.createAStory'), description: translate('create.shareAMomentThatDisappearsAfter24'), icon: 'book', iconLibrary: 'ionicons', color: '#F59E0B' },
  { id: 'event', title: translate('create.createAnOuting'), description: translate('create.inviteTheCommunityToAnActivityWithout'), icon: 'calendar', iconLibrary: 'ionicons', color: '#10B981' },
  // T2-C 2.1. Deux entrées distinctes, deux parcours : une sortie est une
  // activité sociale avec un groupe de discussion, un événement a une
  // billetterie. Celle-ci ne figure que pour un partenaire APPROUVÉ, comme
  // « Ajouter un établissement » ; le filtre ci-dessous l'écarte sinon.
  { id: 'partnerEvent', title: translate('partner.createAnEvent'), description: translate('create.sellOrDistributeTicketsByCategory'), icon: 'ticket', iconLibrary: 'ionicons', color: '#10B981' },
  { id: 'place', title: translate('create.suggestPlace'), description: translate('create.suggestAPlaceToDiscoverOnYeyamo'), icon: 'location', iconLibrary: 'ionicons', color: '#3B82F6' },
  // T2-B 1.1. Ne figure que pour un partenaire APPROUVÉ. `commonOptions` les
  // contient toutes les deux ; le filtre ci-dessous n'en garde qu'une.
  { id: 'establishment', title: translate('create.addAVenue'), description: translate('create.publishYourPlaceAndMakeItVisible'), icon: 'business', iconLibrary: 'ionicons', color: '#3B82F6' },
  { id: 'culture', title: translate('create.shareKnowledge'), description: translate('create.shareATaleTraditionOrExpression'), icon: 'leaf', iconLibrary: 'ionicons', color: '#B45309' },
];
}
function getArtworkOption(translate: ReturnType<typeof useTypedT>): CreationOption {
  return { id: 'artwork', title: translate('create.addArtwork'), description: translate('create.showcaseSomethingYouMadeInYourWorkshop'), icon: 'color-palette', iconLibrary: 'ionicons', color: '#7C3AED' };
}

export default function CreateChoiceScreen() {
  const translate = useTypedT();
  const commonOptions = getCommonOptions(translate);
  const artworkOption = getArtworkOption(translate);
  const router = useRouter();
  const userType = useAuthStore((state) => state.user?.user_type);
  /**
   * T2-B 1.1. Le droit de PUBLIER un établissement, lu sur l'état serveur.
   *
   * <p>`canUsePartnerFeatures` exige le dossier `APPROVED` **et** le rôle
   * `PARTNER` dans le jeton : les deux, parce qu'après une approbation le statut
   * passe immédiatement alors que le rôle n'entre dans le jeton qu'au
   * rafraîchissement suivant. `enabled` est faux pour un explorateur, qui ne
   * déclenche donc aucune requête.</p>
   */
  const partnerAccess = usePartnerAccess(userType === 'partner');
  const canPublishEstablishment = partnerAccess.canUsePartnerFeatures;
  const cultureEnabled = useCountryFeature('cultureModuleEnabled');
  const commerceEnabled = useCountryFeature('artisanCommerceEnabled');
  const contentPublishingEnabled = useCountryFeature('contentPublishingEnabled');
  const placePublishingEnabled = useCountryFeature('placePublishingEnabled');
  const eventFeatureEnabled = useCountryFeature('eventFeatureEnabled');
  // Les options derivent entierement de la configuration pays. Un echec de
  // chargement les met donc toutes a `false`, ce qui est indistinguable d'un
  // pays ou la publication n'est pas activee : il faut lire l'etat de
  // resolution pour ne pas accuser le pays d'une panne (cf. RAPPORT_15 D2).
  const resolutionStatus = useCountryStore((state) => state.resolutionStatus);
  const configurationError = useCountryStore((state) => state.configurationError);
  const bootstrapAttempt = useCountryStore((state) => state.bootstrapAttempt);
  const retryCountryBootstrap = useCountryStore((state) => state.retryCountryBootstrap);
  const colors = useThemeStore((state) => state.colors);
  /**
   * Le nom du pays réglé sur le compte (T2-A 4.2 d).
   *
   * <p>Le code ISO seul — « BJ » — ne dit rien à personne. Le nom vient de la
   * configuration chargée ; à défaut, le code reste préférable à rien.</p>
   */
  const countryConfiguration = useCountryStore((state) => state.countryConfiguration);
  const selectedCountryCode = useCountryStore((state) => state.selectedCountryCode);
  const countryName = countryConfiguration?.name ?? selectedCountryCode;
  // Seule une session backend amorce reellement le pays : pour une session
  // demo, `resolutionStatus` reste PROFILE_LOADING indefiniment (l'effet de
  // `_layout.tsx` est reserve au mode backend). Afficher l'indicateur de
  // chargement sur cet etat y tournerait sans fin : ces sessions gardent donc
  // le comportement d'origine, pilote par les seuls drapeaux.
  const isBackendSession = useAuthStore((state) => state.sessionMode === 'backend');
  const isResolving = isBackendSession && (resolutionStatus === 'PROFILE_LOADING' || resolutionStatus === 'COUNTRY_LOADING');
  const isUnavailable = isBackendSession && configurationError === 'unavailable';
  const options = [
    ...commonOptions.filter((option) => {
      if (option.id === 'publication' || option.id === 'story') return contentPublishingEnabled;
      if (option.id === 'event') return contentPublishingEnabled && eventFeatureEnabled;
      // T2-C 2.1 : un événement exige la billetterie, donc un partenaire approuvé.
      if (option.id === 'partnerEvent') return canPublishEstablishment && eventFeatureEnabled;
      /*
       * T2-B 1.1. Deux parcours de lieu, deux produits, et UNE seule entrée
       * visible à la fois — décision de Daryl.
       *
       * <p>« Ajouter un établissement » publie immédiatement, et n'est offerte
       * qu'à un partenaire dont le dossier est APPROUVÉ. « Suggérer un lieu »
       * soumet à modération, et reste offerte à tous les autres : explorateur,
       * et partenaire non vérifié — la règle serveur de
       * `POST /place-suggestions` ne demande aucun rôle, seulement un compte
       * connecté, donc un partenaire en attente peut suggérer comme n'importe
       * qui. C'est ce que j'ai retenu, et c'est vérifié dans le code du serveur.</p>
       *
       * <p>Le choix repose sur l'ÉTAT SERVEUR du compte — le statut du dossier
       * lu par `usePartnerAccess`, pas sur le seul `user_type` du magasin
       * local : un compte peut se dire partenaire alors que son dossier ne
       * l'autorise à rien.</p>
       */
      if (option.id === 'establishment') return canPublishEstablishment && (contentPublishingEnabled || placePublishingEnabled);
      if (option.id === 'place') return !canPublishEstablishment && (contentPublishingEnabled || placePublishingEnabled);
      return cultureEnabled && contentPublishingEnabled;
    }),
    ...(userType === 'partner' && commerceEnabled ? [artworkOption] : []),
  ];
  const close = () => { if (router.canGoBack()) router.back(); else router.replace('/(tabs)'); };
  const open = (id: CreationOption['id']) => {
    const routes: Partial<Record<CreationOption['id'], string>> = { publication: '/(create)/publication', story: '/(create)/story', event: '/(create)/event', partnerEvent: '/(partner-dashboard)/events/create', place: '/(create)/suggest-place-step1', establishment: '/(partner)/add-place-step1', culture: '/(create)/culture-contribution', artwork: '/(create)/artwork/basic-information' };
    const route = routes[id]; if (route) router.push(route as never);
  };
  const retry = () => {
    traceCountryRuntime('COUNTRY_BOOTSTRAP_RETRY', {
      trigger: 'manual',
      bootstrapAttempt: bootstrapAttempt + 1,
    });
    retryCountryBootstrap();
  };

  /*
   * T2-A 3.2. Aucune option d'en-tête n'est posée ici.
   *
   * <p>Cet écran rendait `<Stack.Screen options={{ headerShown: true, … }} />`
   * alors que `(create)/_layout.tsx` le déclarait avec `headerShown: false` :
   * React Navigation voyait la visibilité de l'en-tête changer sur une modale et
   * REMONTAIT l'écran — « losing all local state ». `choice` étant le premier
   * écran de cette pile, son remontage recréait la pile entière et vidait les
   * écrans de création empilés au-dessus. Les mêmes options sont désormais
   * fixées, à l'identique, dans le layout.</p>
   */
  return <View className="flex-1" style={{ backgroundColor: colors.background }}>
    {isResolving
      ? <LoadingState label={translate('create.loadingCreationOptions')} />
      : <ScrollView className="flex-1 px-4" showsVerticalScrollIndicator={false}>
          <View className="pb-6 pt-4">
            <Text className="mb-2 text-2xl font-bold" style={{ color: colors.text }}>{translate('create.hello')}</Text>
            <Text className="text-2xl font-bold" style={{ color: colors.text }}>{translate('create.whatWouldYouLikeToShareToday')}</Text>
          </View>
          <View className="pb-6">
            {isUnavailable
              ? <View className="items-center rounded-2xl px-5 py-8" style={{ backgroundColor: colors.card }}>
                  <Icon library="ionicons" name="cloud-offline-outline" size={32} color={colors.textMuted} />
                  <Text className="mt-3 text-center text-lg font-bold" style={{ color: colors.text }}>{translate('create.optionsUnavailable')}</Text>
                  <Text className="mt-2 text-center text-sm" style={{ color: colors.textSecondary }}>{translate('create.couldntLoadCreationOptionsCheckYourConnection')}</Text>
                  <View className="mt-5 w-full">
                    <Button label={translate('common.retry')} onPress={retry} disabled={isResolving} />
                  </View>
                </View>
              : <>
                  {options.map((option) => <CreationOptionCard key={option.id} option={option} onPress={() => open(option.id)} />)}
                  {/* T2-A 4.2 d. Jamais un onglet vide, et jamais un message sans issue.
                      En production, le profil d'un ancien compte portait `BJ` alors
                      que son compte portait `CM` : la configuration du Bénin
                      n'ouvre pas la publication, donc toutes les options
                      disparaissaient derrière « La publication n'est pas activée pour
                      votre pays », sans dire QUEL pays ni comment en changer. Le
                      pays est nommé, et le réglage est à un geste. */}
                  {options.length === 0 ? <View className="items-center rounded-2xl px-5 py-8" style={{ backgroundColor: colors.card }}>
                      <Icon library="ionicons" name="earth-outline" size={32} color={colors.textMuted} />
                      <Text className="mt-3 text-center text-lg font-bold" style={{ color: colors.text }}>{translate('create.postingUnavailableHere')}</Text>
                      <Text className="mt-2 text-center text-sm" style={{ color: colors.textSecondary }}>
                        {countryName
                          ? translate('create.yourAccountIsSetToV0Publishing', { v0: String(countryName) })
                          : translate('create.chooseACountryForYourAccountBefore')}
                      </Text>
                      <View className="mt-5 w-full">
                        <Button label={translate('create.changeMyCountry')} onPress={() => router.push('/(explore)/preferences')} />
                      </View>
                    </View> : null}
                </>}
          </View>
        </ScrollView>}
    <TouchableOpacity onPress={close} className="absolute bottom-8 left-1/2 -ml-6 h-12 w-12 items-center justify-center rounded-full" style={{ backgroundColor: colors.elevated }} activeOpacity={0.7}><Icon library="ionicons" name="close" size={24} color={colors.textSecondary} /></TouchableOpacity>
  </View>;
}
