import { useTypedT } from '@/features/language/useT';
import { useState } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Alert, Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { YeyamoFormFooter } from '@/components/forms/YeyamoFormFooter';
import { Icon } from '@/components/ui/Icon';
import { Input } from '@/components/ui/Input';
import { Stepper } from '@/components/ui/Stepper';
import { FormSelect } from '@/components/ui/FormSelect';
import { useThemeStore } from '@/features/theme/theme.store';
import { useAuthStore } from '@/features/auth/auth.store';
import { usePartnerStore } from '@/features/partner/partner.store';
import { toActivePlaceCategoryOptions } from '@/features/places/place.categories';
import { placesApi } from '@/features/places/places.api';
import { formValidation } from '@/utils/formValidation';
import { useDiscardGuard } from '@/features/navigation/use-discard-guard';

const DEMO_CATEGORIES = ['demoHotel', 'demoDining', 'demoCulture', 'demoLeisure', 'demoShop', 'demoNature'] as const;

export default function AddPlaceStep1Screen() {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const sessionMode = useAuthStore((state) => state.sessionMode);
  const isDemo = sessionMode?.startsWith('demo-') ?? false;
  const { placeForm, setPlaceForm, setPlaceStep } = usePartnerStore();
  const categories = useQuery({
    queryKey: ['partner', 'place-form', isDemo ? 'demo' : 'backend', 'categories'],
    enabled: sessionMode === 'backend',
    queryFn: placesApi.categories,
    staleTime: 5 * 60_000,
  });
  const [name, setName] = useState(placeForm.name || '');
  const [email, setEmail] = useState(placeForm.email || '');
  const [categoryValue, setCategoryValue] = useState(placeForm.categoryId ? String(placeForm.categoryId) : placeForm.category || '');
  const [subcategory, setSubcategory] = useState(placeForm.subcategory || '');
  const [contactEmail, setContactEmail] = useState(placeForm.contact_email || '');
  const [errors, setErrors] = useState<Record<string, string | undefined>>({});

  /*
   * H2 3.x. Le bouton RETOUR d'Android ne jette plus la saisie en silence.
   *
   * Le formulaire du lieu vit dans `usePartnerStore`, donc il survit a un
   * changement d'etape -- mais pas a une sortie du parcours : le bouton du
   * telephone quittait l'ecran sans un mot, et la personne retrouvait un
   * formulaire a moitie rempli sans savoir ce qui avait ete garde.
   */
  useDiscardGuard({
    hasUnsavedWork: Boolean(name.trim() || contactEmail.trim() || categoryValue.trim()),
    onDiscard: () => router.back(),
  });
  const categoryOptions = isDemo
    ? DEMO_CATEGORIES.map(value => ({ value, name: value, label: translate(`partner.${value}`) }))
    : toActivePlaceCategoryOptions(categories.data ?? []);

  const continueForm = () => {
    const selectedCategory = categoryOptions.find((option) => option.value === categoryValue);
    const next = {
      name: formValidation.required(name, translate('partner.venueName2')),
      email: formValidation.email(email, true),
      category: formValidation.required(categoryValue, translate('explore.filterSheet.category')),
      contactEmail: formValidation.email(contactEmail),
    };
    setErrors(next);
    const first = Object.values(next).find(Boolean);
    if (first) return Alert.alert(translate('partner.checkYourDetails'), first);
    if (!isDemo && !selectedCategory) return Alert.alert(translate('partner.categoryUnavailable'), translate('partner.chooseAnActiveCategoryFromTheList'));
    setPlaceForm({
      name: name.trim(),
      email: email.trim(),
      category: selectedCategory?.name ?? categoryValue,
      categorySlug: isDemo ? undefined : categories.data?.find(item => String(item.id) === categoryValue)?.slug ?? undefined,
      categoryId: isDemo ? undefined : Number(categoryValue),
      subcategory: subcategory.trim(),
      contact_email: contactEmail.trim(),
    });
    setPlaceStep(2);
    router.push('/(partner)/add-place-step2');
  };

  /*
   * T2-B 2.2. Le pied de formulaire PARTAGÉ, au-dessus du clavier.
   *
   * <p><strong>Le défaut corrigé.</strong> Le bouton « Continuer » vivait dans
   * une barre `absolute bottom-0` : une vue absolue ne bouge PAS quand le
   * clavier s'ouvre, elle passe simplement derrière lui. Le
   * `KeyboardAvoidingView` qui l'entourait n'y changeait rien — il décale son
   * contenu en flux, pas ce qui est positionné en absolu.</p>
   *
   * <p>`YeyamoFormScreen` existait déjà et résolvait exactement cela : il écoute
   * la hauteur du clavier sur iOS, rétrécit la zone de défilement sur Android,
   * et pose le pied en flux juste au-dessus. Le rétrécissement fait aussi
   * remonter automatiquement le champ actif — c'est le comportement natif de
   * `ScrollView` quand sa hauteur diminue. Les quatre étapes du lieu
   * partenaire étaient les seules du parcours à ne pas l'utiliser.</p>
   */
  return <YeyamoFormScreen
    banner={<View className="flex-row items-center border-b px-4 py-3" style={{ borderColor: colors.border }}><TouchableOpacity onPress={() => router.back()} className="h-11 w-11 items-center justify-center rounded-full" style={{ backgroundColor: colors.elevated }}><Icon name="arrow-back" size={22} color={colors.text} /></TouchableOpacity><View className="ml-3"><Text className="text-lg font-extrabold" style={{ color: colors.text }}>{translate('collections.addAPlace')}</Text><Text className="text-xs" style={{ color: colors.textSecondary }}>{translate('partner.mainDetails')}</Text></View></View>}
    contentContainerStyle={{ padding: 20 }}
    footer={<YeyamoFormFooter onBack={() => router.back()} onContinue={continueForm} disabled={!isDemo && categories.isLoading} />}
  >
    <View><Stepper currentStep={1} totalSteps={5} /><View className="mb-6 items-center"><View className="h-20 w-20 items-center justify-center rounded-full" style={{ backgroundColor: colors.accentSoft }}><Icon name="business" size={38} color={colors.primary} /></View></View><Text className="mb-5 text-xl font-extrabold" style={{ color: colors.text }}>{translate('partner.basicInformation')}</Text>
      <View className="gap-4"><Input label={translate('partner.venueName')} value={name} onChangeText={setName} error={errors.name} placeholder={translate('partner.eGLaFalaiseHotel')} autoCapitalize="words" /><Input label={translate('partner.primaryEmail')} value={email} onChangeText={setEmail} error={errors.email} placeholder={translate('partner.infoVenueCom')} keyboardType="email-address" /><FormSelect label={translate('explore.filterSheet.category')} value={categoryValue} options={categoryOptions} onChange={setCategoryValue} error={errors.category} placeholder={categories.isLoading && !isDemo ? translate('auth.partnerScreen.loadingShort') : translate('ui.select')} required /><Input label={translate('partner.subcategory')} value={subcategory} onChangeText={setSubcategory} placeholder={translate('partner.eG4StarHotel')} />{/* T2-B 2.1. « Type de lieu » a été RETIRÉ : il doublait la catégorie, il
          était OBLIGATOIRE, et l'étape 4 ne l'envoyait nulle part — on faisait
          donc choisir deux fois, dont une pour rien. Le serveur déduit le type
          de la catégorie (`PlaceTypes`, place-service). */}{/* CP 5.2. La « Localisation générale » a disparu : elle doublait l'étape
            suivante, et n'était de toute façon JAMAIS envoyée au serveur —
            `createPlace` n'envoie que l'adresse exacte, la région, la ville et
            les coordonnées. */}<Input label={translate('partner.contactEmail')} value={contactEmail} onChangeText={setContactEmail} error={errors.contactEmail} placeholder={translate('partner.contactVenueCom')} keyboardType="email-address" /></View>
    </View>
  </YeyamoFormScreen>;
}
