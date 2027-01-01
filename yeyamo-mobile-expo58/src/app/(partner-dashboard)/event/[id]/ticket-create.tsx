import * as localized from '@/features/language/format';
import { useTypedT } from '@/features/language/useT';
import { Controller, useForm, useWatch } from 'react-hook-form';
import { isAxiosError } from 'axios';
import { zodResolver } from '@hookform/resolvers/zod';
import { z } from 'zod';
import { Alert, KeyboardAvoidingView, Platform, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { Input } from '@/components/ui/Input';
import { useCreateTicketType } from '@/features/ticketing/useTicketing';
import { ticketFormToCreateRequest } from '@/features/ticketing/ticketing.mapper';
import { useThemeStore } from '@/features/theme/theme.store';
import { DateTimeField } from '@/components/ui/DateTimeField';

const isValidDate = (value: string) => {
  const match = /^(\d{4})-(\d{2})-(\d{2})$/.exec(value);
  if (!match) return false;
  const [, year, month, day] = match;
  const date = new Date(Date.UTC(Number(year), Number(month) - 1, Number(day)));
  return date.getUTCFullYear() === Number(year)
    && date.getUTCMonth() === Number(month) - 1
    && date.getUTCDate() === Number(day);
};
function getSchema(translate: ReturnType<typeof useTypedT>) {
  return z.object({
  name: z.string().trim().min(1, translate('partner.nameIsRequired')),
  description: z.string().trim(),
  price: z.string().trim().refine((value) => value !== '' && Number.isFinite(Number(value)) && Number(value) >= 0, translate('partner.priceMustBeZeroOrMore')),
  quantity: z.string().trim().refine((value) => Number.isInteger(Number(value)) && Number(value) > 0, translate('partner.quantityMustBeGreaterThanZero')),
  salesStartDate: z.string().trim().refine(isValidDate, translate('partner.invalidDateYyyyMmDd')),
  salesEndDate: z.string().trim().refine(isValidDate, translate('partner.invalidDateYyyyMmDd')),
  maxPerBuyer: z.string().trim().refine((value) => Number.isInteger(Number(value)) && Number(value) >= 1, translate('partner.theMaximumMustBeAtLeast1')),
  accessZone: z.string().trim(),
  entryInstructions: z.string().trim(),
}).superRefine((values, context) => {
  if (isValidDate(values.salesStartDate) && isValidDate(values.salesEndDate) && values.salesEndDate < values.salesStartDate) {
    context.addIssue({ code: 'custom', path: ['salesEndDate'], message: translate('partner.salesMustEndAfterTheyStart') });
  }
});
}
type FormValues = z.infer<ReturnType<typeof getSchema>>;

const defaults: FormValues = {
  name: '', description: '', price: '', quantity: '', salesStartDate: '', salesEndDate: '',
  maxPerBuyer: '1', accessZone: '', entryInstructions: '',
};

export default function TicketCreateScreen() {
  const translate = useTypedT();
  const schema = getSchema(translate);
  const { id = '' } = useLocalSearchParams<{ id: string }>();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const mutation = useCreateTicketType(id);
  const { control, handleSubmit, setError, setValue, formState: { errors } } = useForm<FormValues>({ resolver: zodResolver(schema), defaultValues: defaults });
  const preview = useWatch({ control, defaultValue: defaults }) as FormValues;
  const goBack = () => router.canGoBack() ? router.back() : router.replace(`/(partner-dashboard)/event/${id}/tickets` as never);

  const submit = handleSubmit(async (values) => {
    try {
      await mutation.mutateAsync(ticketFormToCreateRequest(values));
      Alert.alert(translate('partner.ticketCreated'), translate('partner.ticketTypeAddedToThisEvent'));
      router.back();
    } catch (error) {
      if (isAxiosError(error)) {
        const body = error.response?.data as { detail?: string; message?: string; validationErrors?: Record<string, string> } | undefined;
        if (error.response?.status === 422 || error.response?.status === 400) {
          const aliases: Record<string, keyof FormValues> = { salesStartAt: 'salesStartDate', salesEndAt: 'salesEndDate', maxTicketsPerBuyer: 'maxPerBuyer', gateInstructions: 'entryInstructions' };
          Object.entries(body?.validationErrors ?? {}).forEach(([field, message]) => {
            const target = aliases[field] ?? field as keyof FormValues;
            setError(target, { type: 'server', message });
          });
        }
        if (error.response?.status === 409) {
          Alert.alert(translate('partner.ticketingConflict'), body?.detail ?? body?.message ?? translate('partner.aSimilarTicketTypeAlreadyExistsOr'));
        }
      }
    }
  });

  return (
    <SafeScreen>
      <View className="flex-row items-center px-4 pb-3 pt-2">
        <TouchableOpacity onPress={goBack} className="mr-3 h-10 w-10 items-center justify-center rounded-full" style={{ backgroundColor: colors.elevated }}><Icon name="arrow-back" size={22} color={colors.text} /></TouchableOpacity>
        <View><Text className="text-xl font-extrabold" style={{ color: colors.text }}>{translate('partner.createTicket')}</Text><Text className="text-xs" style={{ color: colors.textSecondary }}>{translate('partner.eventTicketing')}</Text></View>
      </View>
      <KeyboardAvoidingView className="flex-1" behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
        <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={{ paddingHorizontal: 16, paddingBottom: 36 }} showsVerticalScrollIndicator={false}>
          <View className="gap-4 pt-2">
            <Field control={control} name="name" label={translate('partner.ticketName')} placeholder={translate('partner.eGTerracePass')} error={errors.name?.message} />
            <Field control={control} name="description" label={translate('events.description')} placeholder={translate('partner.describeWhatThisTicketIncludes')} error={errors.description?.message} multiline />
            <Field control={control} name="price" label={translate('partner.priceCurrency', { currency: 'FCFA' })} placeholder="0" error={errors.price?.message} keyboardType="numeric" />
            <Field control={control} name="quantity" label={translate('events.quantity')} placeholder="100" error={errors.quantity?.message} keyboardType="number-pad" />
            <DateTimeField label={translate('partner.salesStart')} value={preview.salesStartDate} onChange={(value) => setValue('salesStartDate', value, { shouldValidate: true })} mode="date" required minimumDate={new Date()} error={errors.salesStartDate?.message} />
            <DateTimeField label={translate('partner.salesEnd')} value={preview.salesEndDate} onChange={(value) => setValue('salesEndDate', value, { shouldValidate: true })} mode="date" required minimumDate={preview.salesStartDate ? new Date(`${preview.salesStartDate}T00:00:00`) : new Date()} error={errors.salesEndDate?.message} />
            <Field control={control} name="maxPerBuyer" label={translate('partner.limitPerBuyer')} placeholder="1" error={errors.maxPerBuyer?.message} keyboardType="number-pad" />
            <Field control={control} name="accessZone" label={translate('partner.accessArea')} placeholder={translate('partner.eGTerraceVipArea')} error={errors.accessZone?.message} />
            <Field control={control} name="entryInstructions" label={translate('partner.entryInstructions')} placeholder={translate('partner.whatToShowAtTheEntrance')} error={errors.entryInstructions?.message} multiline />
          </View>

          <Text className="mb-3 mt-7 text-base font-extrabold" style={{ color: colors.text }}>{translate('partner.preview')}</Text>
          <TicketPreview name={preview.name} description={preview.description} price={preview.price} zone={preview.accessZone} />
          {mutation.isError ? <Text className="mt-3 text-center text-sm text-[#EF4444]">{translate('partner.couldntCreateTheTicketTryAgain')}</Text> : null}
          <View className="mt-5"><Button label={translate('partner.createThisTicket')} onPress={submit} isLoading={mutation.isPending} /></View>
        </ScrollView>
      </KeyboardAvoidingView>
    </SafeScreen>
  );
}

function Field({ control, name, label, error, ...props }: { control: ReturnType<typeof useForm<FormValues>>['control']; name: keyof FormValues; label: string; error?: string } & React.ComponentProps<typeof Input>) {
  return <Controller control={control} name={name} render={({ field: { value, onChange, onBlur } }) => <Input label={label} value={value} onChangeText={onChange} onBlur={onBlur} error={error} autoCapitalize="sentences" {...props} />} />;
}

function TicketPreview({ name, description, price, zone }: { name: string; description: string; price: string; zone: string }) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  return <View className="overflow-hidden rounded-2xl bg-[#EF4444]"><View className="p-5"><View className="flex-row items-center justify-between"><Text className="text-xs font-bold uppercase tracking-widest text-white/80">YeYamo Ticket</Text><Icon name="qr-code-outline" size={28} color="#FFFFFF" /></View><Text className="mt-5 text-xl font-extrabold text-white">{name.trim() || translate('partner.ticketName')}</Text><Text className="mt-1 text-sm text-white/80" numberOfLines={2}>{description.trim() || translate('partner.describeYourTicket')}</Text><View className="mt-5 flex-row justify-between border-t border-white/25 pt-4"><View><Text className="text-[10px] text-white/70">{translate('partner.price')}</Text><Text className="mt-1 font-bold text-white">{localized.formatNumber(Number(price || 0))} FCFA</Text></View><View className="items-end"><Text className="text-[10px] text-white/70">{translate('partner.access')}</Text><Text className="mt-1 font-bold text-white">{zone.trim() || translate('partner.openArea')}</Text></View></View></View><View className="h-2" style={{ backgroundColor: colors.card }} /></View>;
}
