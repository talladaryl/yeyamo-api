import { useTypedT } from '@/features/language/useT';
import { useState, type ReactNode } from 'react';
import { Alert, Text, TouchableOpacity, View } from 'react-native';
import { Controller, useFieldArray, useForm, useWatch } from 'react-hook-form';
import type { Control, FieldPath } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { useRouter } from 'expo-router';
import { YeyamoFormFooter } from '@/components/forms/YeyamoFormFooter';
import { YeyamoFormProgress } from '@/components/forms/YeyamoFormProgress';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { YeyamoFormStep } from '@/components/forms/YeyamoFormStep';
import { FormSelect } from '@/components/ui/FormSelect';
import { Icon } from '@/components/ui/Icon';
import { Input } from '@/components/ui/Input';
import { useCountryFeature } from '@/features/country/country.hooks';
import { useCountryStore } from '@/features/country/country.store';
import { useCreateCultureContribution, useCultureLanguages, useSubmitContribution } from '@/features/culture/culture.hooks';
import { toCultureLanguageOptions } from '@/features/culture/culture.language-options';
import type { CultureContentType, CultureContributionInput } from '@/features/culture/culture.types';
import { useThemeStore } from '@/features/theme/theme.store';
import { getUserMessage } from '@/services/api/errors';

type ContributionType = Extract<CultureContentType, 'STORY' | 'TRADITION' | 'PROVERB' | 'EXPRESSION' | 'RECIPE' | 'SONG'>;
function getTypes(translate: ReturnType<typeof useTypedT>): { value: ContributionType; label: string; description: string }[] {
  return [
  { value: 'STORY', label: translate('create.tale'), description: translate('create.aStoryMemoryOrOralTradition') },
  { value: 'TRADITION', label: translate('explore.trendTypes.tradition'), description: translate('create.aPracticeOrSkillPassedDownThrough') },
  { value: 'PROVERB', label: translate('create.proverb'), description: translate('create.aSayingAndItsCulturalMeaning') },
  { value: 'EXPRESSION', label: translate('create.localExpression'), description: translate('create.aLocalPhraseOrSaying') },
  { value: 'RECIPE', label: translate('explore.recipe.recipeCategory'), description: translate('create.aDishItsIngredientsAndHowTo') },
  { value: 'SONG', label: translate('create.song'), description: translate('create.aSongAndHowItsPassedOn') },
];
}

function getContributionSchema(translate: ReturnType<typeof useTypedT>) {
  return z.object({
  type: z.enum(['STORY', 'TRADITION', 'PROVERB', 'EXPRESSION', 'RECIPE', 'SONG']),
  title: z.string().trim().min(1, translate('create.enterATitle')),
  primaryLanguageCode: z.string().min(1, translate('create.chooseALanguage2')),
  communityName: z.string(), summary: z.string(), body: z.string().trim().min(1, translate('create.addSomeContent')),
  ingredients: z.array(z.object({ name: z.string().trim().min(1, translate('create.enterAnIngredient')), quantity: z.string(), unit: z.string() })),
  steps: z.array(z.object({ instruction: z.string().trim().min(1, translate('create.enterAStep')) })),
  prepTimeMinutes: z.string().refine((value) => !value || (Number.isInteger(Number(value)) && Number(value) > 0), translate('create.enterAPositiveWholeNumber')),
  servings: z.string().refine((value) => !value || (Number.isInteger(Number(value)) && Number(value) > 0), translate('create.enterAPositiveWholeNumber')),
  literalTranslation: z.string(), meaning: z.string(), originLanguageCode: z.string(), audioUrl: z.string().url(translate('create.enterAValidAudioUrl')).or(z.literal('')),
}).superRefine((value, context) => {
  if (value.type === 'RECIPE' && value.ingredients.length === 0) context.addIssue({ code: 'custom', path: ['ingredients'], message: translate('create.addAtLeastOneIngredient') });
  if (value.type === 'RECIPE' && value.steps.length === 0) context.addIssue({ code: 'custom', path: ['steps'], message: translate('create.addAtLeastOneStep') });
  if (value.type === 'PROVERB' && !value.meaning.trim()) context.addIssue({ code: 'custom', path: ['meaning'], message: translate('create.explainTheMeaningOfTheProverb') });
});
}
type ContributionValues = z.infer<ReturnType<typeof getContributionSchema>>;

export default function CultureContributionScreen() {
  const translate = useTypedT();
  const contributionSchema = getContributionSchema(translate);
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const countryCode = useCountryStore((state) => state.selectedCountryCode);
  const languageCode = useCountryStore((state) => state.preferredLanguageCode);
  const cultureEnabled = useCountryFeature('cultureModuleEnabled');
  const contentPublishingEnabled = useCountryFeature('contentPublishingEnabled');
  const languages = useCultureLanguages(countryCode);
  const create = useCreateCultureContribution();
  const submit = useSubmitContribution();
  const [step, setStep] = useState(1);
  const [acknowledged, setAcknowledged] = useState(false);
  const [submissionError, setSubmissionError] = useState<string | null>(null);
  const [complete, setComplete] = useState(false);
  const { control, handleSubmit, setError, setValue, trigger, getValues, formState: { errors, isDirty } } = useForm<ContributionValues>({
    resolver: zodResolver(contributionSchema),
    defaultValues: { type: 'STORY', title: '', primaryLanguageCode: languageCode ?? '', communityName: '', summary: '', body: '', ingredients: [], steps: [], prepTimeMinutes: '', servings: '', literalTranslation: '', meaning: '', originLanguageCode: '', audioUrl: '' },
  });
  const ingredients = useFieldArray({ control, name: 'ingredients' });
  const recipeSteps = useFieldArray({ control, name: 'steps' });
  const type = useWatch({ control, name: 'type' });
  const selectedLanguage = useWatch({ control, name: 'primaryLanguageCode' });

  const exit = () => {
    if (!isDirty) { router.back(); return; }
    Alert.alert(translate('create.leaveThisContribution'), translate('create.yourChangesWontBeSaved'), [
      { text: translate('common.continue'), style: 'cancel' },
      { text: translate('create.leave'), style: 'destructive', onPress: () => router.back() },
    ]);
  };

  const next = async () => {
    if (step === 2 && !(await trigger(['primaryLanguageCode']))) return;
    if (step === 3 && !(await trigger(['title', 'body']))) return;
    if (step === 4) {
      const values = getValues();
      if (type === 'RECIPE' && values.ingredients.length === 0) { setError('ingredients', { message: translate('create.addAtLeastOneIngredient') }); return; }
      if (type === 'RECIPE' && values.steps.length === 0) { setError('steps', { message: translate('create.addAtLeastOneStep') }); return; }
      if (type === 'RECIPE' && !(await trigger(['prepTimeMinutes', 'servings']))) return;
      if (type === 'PROVERB' && !(await trigger(['meaning', 'audioUrl']))) return;
    }
    setStep((current) => Math.min(5, current + 1));
  };

  const publish = handleSubmit(async (values) => {
    if (!acknowledged) { setSubmissionError(translate('create.confirmYouHavePermissionToShareThis')); return; }
    if (!cultureEnabled || !contentPublishingEnabled) { setSubmissionError(translate('create.culturalSubmissionsArentEnabledInThisCountry')); return; }
    if (!countryCode) { setSubmissionError(translate('create.chooseACountryInYourPreferencesBefore')); return; }
    setSubmissionError(null);
    const input: CultureContributionInput = {
      type: values.type,
      slug: values.title.toLocaleLowerCase().replace(/[^a-z0-9]+/gi, '-').replace(/(^-|-$)/g, ''),
      primaryLanguageCode: values.primaryLanguageCode,
      countryCode,
      communityName: values.communityName.trim() || undefined,
      sourceType: 'PERSONAL_CONTRIBUTION',
      sensitivityLevel: 'PUBLIC',
      title: values.title.trim(),
      summary: values.summary.trim() || undefined,
      body: values.body.trim(),
    };
    if (values.type === 'RECIPE') input.recipeDetails = { ingredients: values.ingredients.map((item) => ({ name: item.name.trim(), quantity: item.quantity.trim() || null, unit: item.unit.trim() || null })), steps: values.steps.map((item) => ({ instruction: item.instruction.trim() })), prepTimeMinutes: values.prepTimeMinutes ? Number(values.prepTimeMinutes) : null, servings: values.servings ? Number(values.servings) : null };
    if (values.type === 'PROVERB') input.proverbDetails = { literalTranslation: values.literalTranslation.trim() || null, meaning: values.meaning.trim(), originLanguageCode: values.originLanguageCode.trim() || null, audioUrl: values.audioUrl || null };
    try {
      const content = await create.mutateAsync(input);
      await submit.mutateAsync(content.id);
      setComplete(true);
    } catch (error) {
      setSubmissionError(getUserMessage(error));
    }
  }, () => setSubmissionError(translate('create.completeTheHighlightedFieldsBeforeSubmittingYour')));

  if (complete) return <YeyamoFormScreen><View className="flex-1 items-center justify-center px-6"><View className="w-full rounded-3xl border p-6" style={{ borderColor: colors.border, backgroundColor: colors.surface }}><View className="items-center"><Icon name="checkmark-circle" size={40} color={colors.primary} /></View><Text className="mt-4 text-center text-2xl font-extrabold" style={{ color: colors.text }}>{translate('create.contributionSubmitted')}</Text><Text className="mt-3 text-center text-sm leading-6" style={{ color: colors.textSecondary }}>{translate('create.ourEditorialTeamWillReviewYourContribution')}</Text><View className="mt-6"><YeyamoFormFooter onContinue={() => router.back()} continueLabel={translate('common.close')} /></View></View></View></YeyamoFormScreen>;

  const isPublishing = create.isPending || submit.isPending;
  return <YeyamoFormScreen footer={<YeyamoFormFooter onBack={step === 1 ? exit : () => setStep((current) => current - 1)} onContinue={step === 5 ? () => void publish() : () => void next()} continueLabel={step === 5 ? translate('create.submitForReview') : translate('common.continue')} loading={isPublishing} disabled={isPublishing} />}>
    <YeyamoFormProgress currentStep={step} totalSteps={5} label={translate('create.shareKnowledge')} />
    {step === 1 ? <TypeStep type={type} onSelect={(value) => setValue('type', value, { shouldDirty: true })} /> : null}
    {step === 2 ? <OriginStep control={control} countryCode={countryCode} languages={languages.data ?? []} selectedLanguage={selectedLanguage} onLanguageChange={(value) => setValue('primaryLanguageCode', value, { shouldValidate: true, shouldDirty: true })} error={errors.primaryLanguageCode?.message} /> : null}
    {step === 3 ? <ContentStep control={control} type={type} errors={errors} /> : null}
    {step === 4 ? <DetailsStep control={control} type={type} ingredients={ingredients} recipeSteps={recipeSteps} errors={errors} /> : null}
    {step === 5 ? <ReviewStep values={getValues()} acknowledged={acknowledged} onAcknowledgedChange={setAcknowledged} countryCode={countryCode} error={submissionError} onEdit={setStep} /> : null}
  </YeyamoFormScreen>;
}

function TypeStep({ type, onSelect }: { type: ContributionType; onSelect: (value: ContributionType) => void }) {
  const translate = useTypedT();
  const TYPES = getTypes(translate);
  const colors = useThemeStore((state) => state.colors);
  return <YeyamoFormStep title={translate('create.whatKnowledgeWouldYouLikeToShare')} description={translate('create.chooseTheFormatThatBestFitsYour')}><View className="gap-3">{TYPES.map((item) => {
    const active = type === item.value;
    return <TouchableOpacity key={item.value} onPress={() => onSelect(item.value)} accessibilityRole="radio" accessibilityState={{ selected: active }} className="rounded-2xl border p-4" style={{ borderColor: active ? colors.primary : colors.border, backgroundColor: active ? colors.accentSoft : colors.surface }}><Text className="text-base font-bold" style={{ color: colors.text }}>{item.label}</Text><Text className="mt-1 text-sm leading-5" style={{ color: colors.textSecondary }}>{item.description}</Text></TouchableOpacity>;
  })}</View></YeyamoFormStep>;
}

function OriginStep({ control, countryCode, languages, selectedLanguage, onLanguageChange, error }: { control: Control<ContributionValues>; countryCode: string | null; languages: { code: string; nativeName: string; name: string; countryCodes: string[]; writingSystem: string | null; status: string; description: string | null; speakerEstimate: number | null; verified: boolean }[]; selectedLanguage: string; onLanguageChange: (value: string) => void; error?: string }) {
  const translate = useTypedT();
  return <YeyamoFormStep title={translate('create.whereDoesItComeFrom')} description={translate('create.theseDetailsHelpOthersUnderstandTheCultural')}><View className="gap-5"><Input label={translate('adventure.country')} value={countryCode ?? ''} placeholder={translate('create.countryInYourProfile')} editable={false} /><FormSelect label={translate('create.mainLanguage')} value={selectedLanguage} options={toCultureLanguageOptions(languages)} placeholder={translate('create.chooseALanguage')} onChange={onLanguageChange} error={error} required /><ControlledInput control={control} name="communityName" label={translate('create.peopleOrCommunityOptional')} placeholder={translate('create.eGBassaSawa')} autoCapitalize="words" /></View></YeyamoFormStep>;
}

function ContentStep({ control, type, errors }: { control: Control<ContributionValues>; type: ContributionType; errors: ReturnType<typeof useForm<ContributionValues>>['formState']['errors'] }) {
  const translate = useTypedT();
  return <YeyamoFormStep title={translate('create.shareYourContent')} description={type === 'RECIPE' ? translate('create.introduceTheRecipeBeforeDescribingHowTo') : translate('create.explainThisKnowledgeInYourOwnWords')}><View className="gap-5"><ControlledInput control={control} name="title" label={translate('create.title')} placeholder={type === 'RECIPE' ? translate('create.eGNdolWithShrimp') : translate('create.giveYourContributionATitle')} error={errors.title?.message} autoCapitalize="sentences" /><ControlledInput control={control} name="summary" label={translate('create.summaryOptional')} placeholder={translate('create.introduceYourContributionInAFewLines')} multiline /><ControlledInput control={control} name="body" label={type === 'RECIPE' ? translate('create.recipeBackground') : translate('create.storyOrExplanation')} placeholder={translate('create.describeItsBackgroundHowItsPassedDown')} multiline error={errors.body?.message} /></View></YeyamoFormStep>;
}

function DetailsStep({ control, type, ingredients, recipeSteps, errors }: { control: Control<ContributionValues>; type: ContributionType; ingredients: ReturnType<typeof useFieldArray<ContributionValues, 'ingredients'>>; recipeSteps: ReturnType<typeof useFieldArray<ContributionValues, 'steps'>>; errors: ReturnType<typeof useForm<ContributionValues>>['formState']['errors'] }) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  if (type === 'RECIPE') return <YeyamoFormStep title={translate('create.describeTheRecipe')} description={translate('create.completeTheseFieldsToBuildYourRecipe')}><View className="gap-5"><View className="flex-row gap-3"><View className="flex-1"><ControlledInput control={control} name="prepTimeMinutes" label={translate('create.prepTimeMin')} placeholder="30" keyboardType="number-pad" error={errors.prepTimeMinutes?.message}/></View><View className="flex-1"><ControlledInput control={control} name="servings" label={translate('create.servings')} placeholder="4" keyboardType="number-pad" error={errors.servings?.message}/></View></View><Section title={translate('explore.recipe.ingredients')} action={translate('partner.add')} onAction={() => ingredients.append({ name: '', quantity: '', unit: '' })}>{ingredients.fields.map((field, index) => <View key={field.id} className="rounded-xl border p-3" style={{ borderColor: colors.border }}><ControlledInput control={control} name={`ingredients.${index}.name`} label={translate('create.ingredient')} placeholder={translate('create.eGNdolLeaves')} error={errors.ingredients?.[index]?.name?.message} /><View className="mt-3 flex-row gap-3"><View className="flex-1"><ControlledInput control={control} name={`ingredients.${index}.quantity`} label={translate('events.quantity')} placeholder="500" /></View><View className="flex-1"><ControlledInput control={control} name={`ingredients.${index}.unit`} label={translate('create.unit')} placeholder="g" /></View></View><TouchableOpacity onPress={() => ingredients.remove(index)} className="mt-3 self-start" accessibilityRole="button"><Text className="text-sm font-semibold" style={{ color: colors.primary }}>{translate('places.remove')}</Text></TouchableOpacity></View>)}</Section>{errors.ingredients?.message ? <Text style={{ color: colors.primary }}>{errors.ingredients.message}</Text> : null}<Section title={translate('explore.recipe.preparation')} action={translate('create.addStep')} onAction={() => recipeSteps.append({ instruction: '' })}>{recipeSteps.fields.map((field, index) => <View key={field.id} className="rounded-xl border p-3" style={{ borderColor: colors.border }}><ControlledInput control={control} name={`steps.${index}.instruction`} label={translate('create.stepV0', { v0: String(index + 1) })} placeholder={translate('create.describeThisStep')} multiline error={errors.steps?.[index]?.instruction?.message} /><TouchableOpacity onPress={() => recipeSteps.remove(index)} className="mt-3 self-start" accessibilityRole="button"><Text className="text-sm font-semibold" style={{ color: colors.primary }}>{translate('places.remove')}</Text></TouchableOpacity></View>)}</Section>{errors.steps?.message ? <Text style={{ color: colors.primary }}>{errors.steps.message}</Text> : null}<View className="rounded-2xl p-4" style={{backgroundColor:colors.elevated}}><Text className="text-xs leading-5" style={{color:colors.textSecondary}}>{translate('create.cookingTimeRestingTimeDifficultyPhotosVideos')}</Text></View></View></YeyamoFormStep>;
  if (type === 'PROVERB') return <YeyamoFormStep title={translate('create.explainTheProverb')} description={translate('create.addItsMeaningAndTheDetailsNeeded')}><View className="gap-5"><ControlledInput control={control} name="literalTranslation" label={translate('create.literalTranslationOptional')} placeholder={translate('create.wordForWordTranslation')} /><ControlledInput control={control} name="meaning" label={translate('create.meaningOfTheProverb')} placeholder={translate('create.explainTheMeaningAndContext')} multiline error={errors.meaning?.message} /><ControlledInput control={control} name="originLanguageCode" label={translate('create.sourceLanguageCodeOptional')} placeholder={translate('create.eGBas')} autoCapitalize="none" /><ControlledInput control={control} name="audioUrl" label={translate('create.audioLinkOptional')} placeholder="https://…" autoCapitalize="none" keyboardType="url" error={errors.audioUrl?.message} /></View></YeyamoFormStep>;
  return <YeyamoFormStep title={translate('create.noExtraDetails')} description={translate('create.thisTypeOfContributionRequiresNoAdditional')}><View className="rounded-xl border p-4" style={{ borderColor: colors.border, backgroundColor: colors.accentSoft }}><Text className="text-sm" style={{ color: colors.text }}>{translate('create.youCanReviewYourContributionBeforeSubmitting')}</Text></View></YeyamoFormStep>;
}

function ReviewStep({ values, acknowledged, onAcknowledgedChange, countryCode, error, onEdit }: { values: ContributionValues; acknowledged: boolean; onAcknowledgedChange: (value: boolean) => void; countryCode: string | null; error: string | null; onEdit: (step: number) => void }) {
  const translate = useTypedT();
  const TYPES = getTypes(translate);
  const colors = useThemeStore((state) => state.colors);
  const typeLabel = TYPES.find((item) => item.value === values.type)?.label ?? values.type;
  return <YeyamoFormStep title={translate('create.reviewBeforeSubmitting')} description={translate('create.wellReviewYourContributionBeforePublishingIt')}><View className="gap-4">{error ? <View className="rounded-xl border p-4" style={{ borderColor: colors.primary, backgroundColor: colors.accentSoft }}><Text className="text-sm" style={{ color: colors.text }}>{error}</Text></View> : null}<ReviewSection title={translate('create.typeAndOrigin')} onEdit={() => onEdit(1)}><ReviewRow label={translate('create.category')} value={typeLabel} /><ReviewRow label={translate('adventure.country')} value={countryCode ?? translate('create.notSet')} /><ReviewRow label={translate('explore.lessons.languageHeader')} value={values.primaryLanguageCode || translate('create.notSelected')} /><ReviewRow label={translate('create.community')} value={values.communityName || translate('places.categoryMissing')} /></ReviewSection><ReviewSection title={translate('create.content')} onEdit={() => onEdit(3)}><ReviewRow label={translate('create.title2')} value={values.title || '—'} /><ReviewRow label={translate('create.summary')} value={values.summary || translate('create.noSummary')} /><ReviewRow label={translate('create.text')} value={values.body || '—'} /></ReviewSection>{values.type === 'RECIPE' || values.type === 'PROVERB' ? <ReviewSection title={translate('places.details')} onEdit={() => onEdit(4)}><ReviewRow label={values.type === 'RECIPE' ? translate('explore.recipe.ingredients') : translate('explore.proverb.meaning')} value={values.type === 'RECIPE' ? translate('create.v0IngredientSV1StepS', { v0: String(values.ingredients.length), v1: String(values.steps.length) }) : values.meaning || '—'} />{values.type==='RECIPE'?<><ReviewRow label={translate('explore.recipe.preparation')} value={values.prepTimeMinutes?`${values.prepTimeMinutes} min`:translate('create.notSpecified')}/><ReviewRow label={translate('create.servings')} value={values.servings||translate('explore.detail.notProvidedFeminine')}/></>:null}</ReviewSection> : null}<TouchableOpacity onPress={() => onAcknowledgedChange(!acknowledged)} accessibilityRole="checkbox" accessibilityState={{ checked: acknowledged }} className="flex-row rounded-2xl border p-4" style={{ borderColor: acknowledged ? colors.primary : colors.border, backgroundColor: acknowledged ? colors.accentSoft : colors.surface }}><Icon name={acknowledged ? 'checkbox' : 'square-outline'} size={22} color={acknowledged ? colors.primary : colors.textMuted} /><Text className="ml-3 flex-1 text-sm leading-5" style={{ color: colors.text }}>{translate('create.iConfirmICanShareThisKnowledge')}</Text></TouchableOpacity></View></YeyamoFormStep>;
}

function ControlledInput({ control, name, label, placeholder, error, multiline, ...inputProps }: { control: Control<ContributionValues>; name: FieldPath<ContributionValues>; label: string; placeholder: string; error?: string; multiline?: boolean; [key: string]: unknown }) {
  return <Controller control={control} name={name} render={({ field: { value, onChange, onBlur } }) => <Input label={label} value={typeof value === 'string' ? value : ''} onChangeText={onChange} onBlur={onBlur} placeholder={placeholder} error={error} multiline={multiline} blurOnSubmit={multiline ? false : undefined} returnKeyType={multiline ? 'default' : 'next'} {...inputProps} />} />;
}

function Section({ title, action, onAction, children }: { title: string; action: string; onAction: () => void; children: ReactNode }) {
  const colors = useThemeStore((state) => state.colors);
  return <View className="gap-3"><View className="flex-row items-center justify-between"><Text className="text-base font-bold" style={{ color: colors.text }}>{title}</Text><TouchableOpacity onPress={onAction} accessibilityRole="button"><Text className="text-sm font-semibold" style={{ color: colors.primary }}>{action}</Text></TouchableOpacity></View>{children}</View>;
}

function ReviewSection({ title, onEdit, children }: { title: string; onEdit: () => void; children: ReactNode }) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  return <View className="rounded-2xl border p-4" style={{ borderColor: colors.border, backgroundColor: colors.surface }}><View className="mb-3 flex-row items-center justify-between"><Text className="text-base font-bold" style={{ color: colors.text }}>{title}</Text><TouchableOpacity onPress={onEdit} accessibilityRole="button"><Text className="text-sm font-semibold" style={{ color: colors.primary }}>{translate('common.edit')}</Text></TouchableOpacity></View>{children}</View>;
}

function ReviewRow({ label, value }: { label: string; value: string }) {
  const colors = useThemeStore((state) => state.colors);
  return <View className="mb-2"><Text className="text-xs" style={{ color: colors.textMuted }}>{label}</Text><Text className="text-sm" style={{ color: colors.text }}>{value}</Text></View>;
}
