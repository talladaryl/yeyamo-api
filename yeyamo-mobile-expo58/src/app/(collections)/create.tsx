import { useTypedT } from '@/features/language/useT';
import { useState } from 'react';
import { Text, View } from 'react-native';
import { useRouter } from 'expo-router';
import { VisibilityPicker } from '@/components/collections/VisibilityPicker';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { Button } from '@/components/ui/Button';
import { Input } from '@/components/ui/Input';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { useCreateCollection } from '@/features/collections/useCollections';
import type { Collection } from '@/features/collections/types';
import { useThemeStore } from '@/features/theme/theme.store';

export default function CreateCollectionScreen() {
  const translate = useTypedT();
  const router = useRouter(); const colors = useThemeStore((state) => state.colors); const create = useCreateCollection();
  const [name, setName] = useState(''); const [description, setDescription] = useState(''); const [visibility, setVisibility] = useState<Collection['visibility']>('private'); const [error, setError] = useState<string | null>(null);
  const submit = async () => { if (!name.trim()) { setError(translate('collections.nameYourCollection')); return; } setError(null); try { await create.mutateAsync({ name: name.trim(), description: description.trim() || undefined, visibility }); router.back(); } catch (reason) { setError(reason instanceof Error ? reason.message : translate('collections.couldntCreateTheCollection')); } };
  return <SafeScreen><YeyamoFormScreen footer={<View className="flex-row gap-3 px-4 py-4"><View className="flex-1"><Button label={translate('common.cancel')} variant="secondary" onPress={() => router.back()} disabled={create.isPending} /></View><View className="flex-1"><Button label={translate('tabs.create')} onPress={() => void submit()} isLoading={create.isPending} disabled={!name.trim()} /></View></View>}><View className="px-4 py-6"><Text className="text-xl font-extrabold" style={{ color: colors.text }}>{translate('collections.newCollection')}</Text><View className="mt-6 gap-5">{error ? <Text className="rounded-xl border p-3 text-sm" style={{ color: colors.textSecondary, borderColor: colors.primary }}>{error}</Text> : null}<View className="rounded-xl border p-4" style={{ backgroundColor: colors.surface, borderColor: colors.border }}><Text className="font-semibold" style={{ color: colors.text }}>{translate('collections.customCover')}</Text><Text className="mt-1 text-sm leading-5" style={{ color: colors.textSecondary }}>{translate('collections.onlyCatalogImagesCanBeUsedAs')}</Text></View><Input label={translate('collections.collectionName')} value={name} onChangeText={setName} placeholder={translate('collections.eGRestaurantsToTry')} maxLength={120} helperText={`${name.length}/120`} /><Input label={translate('collections.descriptionOptional')} value={description} onChangeText={setDescription} placeholder={translate('collections.describeYourCollection')} maxLength={2000} multiline helperText={`${description.length}/2000`} /><VisibilityPicker value={visibility} onChange={setVisibility} /></View></View></YeyamoFormScreen></SafeScreen>;
}
