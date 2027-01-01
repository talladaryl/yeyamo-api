import * as localized from '@/features/language/format';
import { useTypedT } from '@/features/language/useT';
import { Controller, useForm, useWatch, type Control } from 'react-hook-form';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { Alert, KeyboardAvoidingView, Platform, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { Input } from '@/components/ui/Input';
import { DateTimeField } from '@/components/ui/DateTimeField';
import { useCreatePromotion } from '@/features/promotions/usePromotions';
import { promotionFormToCreateRequest } from '@/features/promotions/promotions.mapper';
import { usePartnerProfile } from '@/features/partner-dashboard/usePartnerDashboard';
import { getUserMessage, normalizeApiError } from '@/services/api/errors';
import { useThemeStore } from '@/features/theme/theme.store';
import type { DiscountType, PromotionApplication } from '@/features/promotions/types';

const validDate = (value: string) => /^\d{4}-\d{2}-\d{2}$/.test(value) && !Number.isNaN(Date.parse(`${value}T00:00:00Z`));
const nonNegative = (message: string) => z.string().refine((value) => value !== '' && Number(value) >= 0 && Number.isFinite(Number(value)), message);
const positiveInteger = (message: string) => z.string().refine((value) => Number.isInteger(Number(value)) && Number(value) > 0, message);
function getSchema(translate: ReturnType<typeof useTypedT>) {
  return z.object({
  name: z.string().trim().min(1, translate('partner.nameRequired')), code: z.string().trim().min(1, translate('partner.codeRequired')),
  description: z.string().trim(), discountType: z.enum(['PERCENTAGE', 'FIXED_AMOUNT', 'FREE_SERVICE_FEE']),
  value: nonNegative(translate('partner.invalidValue')), maximumDiscount: z.string().refine((value) => value === '' || Number(value) >= 0, translate('partner.invalidMaximumDiscount')),
  minimumOrder: nonNegative(translate('partner.invalidMinimumOrder')), startsAt: z.string().refine(validDate, translate('partner.invalidDate')),
  endsAt: z.string().refine(validDate, translate('partner.invalidDate')), globalLimit: positiveInteger(translate('partner.invalidOverallLimit')),
  userLimit: positiveInteger(translate('partner.invalidPerUserLimit')), applications: z.array(z.enum(['TICKETS', 'RESERVATIONS', 'EXPERIENCES'])).min(1, translate('partner.chooseWhereToApplyIt')),
}).superRefine((value, context) => { if (validDate(value.startsAt) && validDate(value.endsAt) && value.endsAt < value.startsAt) context.addIssue({ code: 'custom', path: ['endsAt'], message: translate('partner.endTimeMustFollowStartTime') }); });
}
type FormValues = z.infer<ReturnType<typeof getSchema>>;
function getTypes(translate: ReturnType<typeof useTypedT>): { value: DiscountType; label: string }[] {
  return [{ value: 'PERCENTAGE', label: translate('partner.percentage') }, { value: 'FIXED_AMOUNT', label: translate('partner.fixedAmount') }, { value: 'FREE_SERVICE_FEE', label: translate('partner.noServiceFees') }];
}
function getApps(translate: ReturnType<typeof useTypedT>): { value: PromotionApplication; label: string }[] {
  return [{ value: 'TICKETS', label: translate('events.tickets') }, { value: 'RESERVATIONS', label: translate('profile.reservations') }, { value: 'EXPERIENCES', label: translate('explore.experiences') }];
}

export default function PromotionCreateScreen() {
  const translate = useTypedT();
  const schema = getSchema(translate);
  const TYPES = getTypes(translate);
  const APPS = getApps(translate);
  const router = useRouter(); const colors = useThemeStore((state) => state.colors); const mutation = useCreatePromotion(); const profile = usePartnerProfile();
  const { control, handleSubmit, reset, setValue, formState: { errors } } = useForm<FormValues>({ resolver: zodResolver(schema), defaultValues: { name: '', code: '', description: '', discountType: 'PERCENTAGE', value: '', maximumDiscount: '', minimumOrder: '0', startsAt: '', endsAt: '', globalLimit: '100', userLimit: '1', applications: ['TICKETS'] } });
  const values = useWatch({ control }) as FormValues;
  const submit = handleSubmit(async (form) => {
    if (!profile.data?.id) return;
    try { await mutation.mutateAsync(promotionFormToCreateRequest(form, profile.data.id)); reset(); Alert.alert(translate('partner.promotionCreated'), translate('partner.youCanNowFindThePromotionIn'), [{ text: translate('collections.gotIt'), onPress: () => router.back() }]); }
    catch (error) { const apiError = normalizeApiError(error); const message = apiError.status === 409 ? translate('partner.thisPromoCodeIsAlreadyInUse') : apiError.status === 403 ? translate('partner.youCantCreateAPromotionForThis') : apiError.status === 422 ? translate('partner.checkThePromotionDatesAndLimits') : getUserMessage(apiError); Alert.alert(translate('partner.couldntCreatePromotion'), message); }
  });
  const toggleApplication = (application: PromotionApplication) => setValue('applications', values.applications.includes(application) ? values.applications.filter((item) => item !== application) : [...values.applications, application], { shouldValidate: true });
  return <SafeScreen><View className="flex-row items-center px-4 pb-3 pt-2"><TouchableOpacity onPress={() => router.back()} className="mr-3 h-10 w-10 items-center justify-center rounded-full" style={{ backgroundColor: colors.elevated }}><Icon name="arrow-back" size={22} color={colors.text} /></TouchableOpacity><Text className="text-xl font-extrabold" style={{ color: colors.text }}>{translate('partner.createAPromotion')}</Text></View><KeyboardAvoidingView className="flex-1" behavior={Platform.OS === 'ios' ? 'padding' : undefined}><ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={{ padding: 16, paddingBottom: 40 }}><View className="gap-4"><Field control={control} name="name" label={translate('create.name')} error={errors.name?.message} /><Field control={control} name="code" label={translate('partner.promoCode')} error={errors.code?.message} autoCapitalize="characters" /><Field control={control} name="description" label={translate('events.description')} error={errors.description?.message} multiline /><Text className="text-sm font-semibold" style={{ color: colors.textSecondary }}>{translate('partner.discountType')}</Text><View className="flex-row flex-wrap gap-2">{TYPES.map((type) => <Choice key={type.value} label={type.label} selected={values.discountType === type.value} onPress={() => setValue('discountType', type.value)} />)}</View><Field control={control} name="value" label={translate('partner.value')} error={errors.value?.message} keyboardType="numeric" /><Field control={control} name="maximumDiscount" label={translate('partner.maximumDiscount')} error={errors.maximumDiscount?.message} keyboardType="numeric" /><Field control={control} name="minimumOrder" label={translate('partner.minimumOrder')} error={errors.minimumOrder?.message} keyboardType="numeric" /><DateTimeField label={translate('adventure.startDate')} value={values.startsAt} onChange={(value) => setValue('startsAt', value, { shouldValidate: true })} minimumDate={new Date()} error={errors.startsAt?.message} required /><DateTimeField label={translate('adventure.endDate')} value={values.endsAt} onChange={(value) => setValue('endsAt', value, { shouldValidate: true })} minimumDate={values.startsAt ? new Date(`${values.startsAt}T12:00:00`) : new Date()} error={errors.endsAt?.message} required /><Field control={control} name="globalLimit" label={translate('partner.overallLimit')} error={errors.globalLimit?.message} keyboardType="number-pad" /><Field control={control} name="userLimit" label={translate('partner.perUserLimit')} error={errors.userLimit?.message} keyboardType="number-pad" /><Text className="text-sm font-semibold" style={{ color: colors.textSecondary }}>{translate('partner.appliesTo')}</Text><View className="flex-row flex-wrap gap-2">{APPS.map((app) => <Choice key={app.value} label={app.label} selected={values.applications.includes(app.value)} onPress={() => toggleApplication(app.value)} />)}</View>{errors.applications ? <Text className="text-xs text-[#EF4444]">{errors.applications.message}</Text> : null}</View><Text className="mb-3 mt-7 text-base font-extrabold" style={{ color: colors.text }}>{translate('partner.preview')}</Text><PromotionPreview values={values} /><Text className="mt-3 text-center text-xs" style={{ color: colors.textMuted }}>{translate('partner.previewOnlyTheServerCalculatesAndVerifies')}</Text>{mutation.isError ? <Text className="mt-2 text-center text-xs text-[#EF4444]">{translate('partner.couldntCreateItTryAgain')}</Text> : null}<View className="mt-5"><Button label={translate('partner.createPromotion')} onPress={submit} isLoading={mutation.isPending} /></View></ScrollView></KeyboardAvoidingView></SafeScreen>;
}

function Field({ control, name, error, ...props }: { control: Control<FormValues>; name: keyof FormValues; error?: string } & React.ComponentProps<typeof Input>) { return <Controller control={control} name={name} render={({ field: { value, onChange, onBlur } }) => <Input {...props} value={typeof value === 'string' ? value : ''} onChangeText={onChange} onBlur={onBlur} error={error} />} />; }
function Choice({ label, selected, onPress }: { label: string; selected: boolean; onPress: () => void }) { const colors = useThemeStore((state) => state.colors); return <TouchableOpacity onPress={onPress} className="rounded-full border px-3 py-2" style={{ borderColor: selected ? '#EF4444' : colors.border, backgroundColor: selected ? '#EF444420' : colors.elevated }}><Text className="text-xs font-semibold" style={{ color: selected ? '#EF4444' : colors.text }}>{label}</Text></TouchableOpacity>; }
function PromotionPreview({ values }: { values: FormValues }) {
  const translate = useTypedT(); const colors = useThemeStore((state) => state.colors); const discount = values.discountType === 'FREE_SERVICE_FEE' ? translate('partner.feesWaived') : values.discountType === 'PERCENTAGE' ? `-${values.value || 0} %` : `-${localized.formatNumber(Number(values.value || 0))} FCFA`; return <View className="rounded-2xl border p-5" style={{ backgroundColor: colors.card, borderColor: colors.border }}><View className="flex-row justify-between"><View className="flex-1"><Text className="text-lg font-extrabold" style={{ color: colors.text }}>{values.name || translate('partner.promotionName')}</Text><Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{values.description || translate('partner.describeYourOffer')}</Text></View><Icon name="pricetag" size={27} color={colors.primary} /></View><View className="mt-5 flex-row items-end justify-between"><View className="rounded-lg bg-[#EF444420] px-3 py-1.5"><Text className="font-bold text-[#EF4444]">{values.code.toUpperCase() || 'CODE'}</Text></View><Text className="text-xl font-extrabold text-[#EF4444]">{discount}</Text></View></View>; }
