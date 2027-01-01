import { useTypedT } from '@/features/language/useT';
import { useEffect, useMemo, useState } from 'react';
import { Image, Platform, Text, TouchableOpacity, View } from 'react-native';
import { Ionicons } from '@expo/vector-icons';
import { useRouter } from 'expo-router';
import { useSafeAreaInsets } from 'react-native-safe-area-context';
import { AVAILABLE_INTERESTS, type ProfileSettings } from '@/features/settings/types';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { useYeyamoMediaPicker } from '@/components/media/useYeyamoMediaPicker';
import { YeyamoImageFilterEditor } from '@/components/media/YeyamoImageFilterEditor';
import { FormSelect } from '@/components/ui/FormSelect';
import { AdministrativeAreaFields, type AdministrativeAreaSelection } from '@/features/country/components/AdministrativeAreaFields';
import { Input } from '@/components/ui/Input';
import { MultiSelect } from '@/components/ui/MultiSelect';
import { Button } from '@/components/ui/Button';
import { ErrorState, LoadingState } from '@/components/ui/ViewStates';
import { useThemeStore } from '@/features/theme/theme.store';
import { useProfileSettings, useUpdateProfileLocation, useUpdateProfileSettings } from '@/features/settings/useSettings';
import { useUploadMedia } from '@/features/post/usePost';
import { useInterestsStore } from '@/features/interests/interests.store';
import { toMediaFormData, type PickedMediaAsset } from '@/features/media/media.utils';
import { useCountries, useCountryConfiguration } from '@/features/country/country.hooks';

function errorMessage(error: unknown, fallback: string) {
  return error instanceof Error && error.message ? error.message : fallback;
}

export default function EditProfileScreen() {
  const translate = useTypedT();
  const insets = useSafeAreaInsets();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const profileQuery = useProfileSettings();
  const countriesQuery = useCountries();
  const updateProfile = useUpdateProfileSettings();
  const updateLocation = useUpdateProfileLocation();
  const uploadMedia = useUploadMedia();
  const { pickFromLibrary } = useYeyamoMediaPicker();
  const saveInterests = useInterestsStore((state) => state.saveInterests);
  const setSelectedInterests = useInterestsStore((state) => state.setSelectedInterests);
  const [settings, setSettings] = useState<ProfileSettings | null>(null);
  const [avatarAsset, setAvatarAsset] = useState<PickedMediaAsset | null>(null);
  const [editingAvatar, setEditingAvatar] = useState<PickedMediaAsset | null>(null);
  const [uploadedAvatar, setUploadedAvatar] = useState<{ sourceUri: string; url: string } | null>(null);
  const [failure, setFailure] = useState<string | null>(null);

  useEffect(() => { if (profileQuery.data && !settings) setSettings(profileQuery.data); }, [profileQuery.data, settings]);
  const configurationQuery = useCountryConfiguration(settings?.country_code ?? null);
  const countryOptions = useMemo(() => (countriesQuery.data ?? []).map((country) => ({ label: `${country.flag} ${country.name}`, value: country.code })), [countriesQuery.data]);
  /*
   * F4 b. L'enchainement administratif est porte par le composant partage ; cet
   * ecran ne retient que la ville, le seul champ que le profil enregistre.
   */
  const [area, setArea] = useState<AdministrativeAreaSelection>({});
  const busy = updateProfile.isPending || updateLocation.isPending || uploadMedia.isPending;

  const handlePickAvatar = async () => {
    setFailure(null);
    try {
      const result = await pickFromLibrary({ mediaTypes: ['images'], allowsEditing: true, aspect: [1, 1], quality: 0.85 });
      if (!result.cancelled && result.assets[0]) {
        setEditingAvatar(result.assets[0]);
        setUploadedAvatar(null);
      }
    } catch (error) {
      setFailure(errorMessage(error, translate('profile.couldntSelectPhoto')));
    }
  };

  const handleSave = async () => {
    if (!settings || busy) return;
    setFailure(null);
    let avatarUrl = settings.avatar_url;
    if (avatarAsset) {
      try {
        if (uploadedAvatar?.sourceUri === avatarAsset.uri) {
          avatarUrl = uploadedAvatar.url;
        } else {
          const uploaded = await uploadMedia.mutateAsync({ formData: await toMediaFormData(avatarAsset, 'avatar') });
          avatarUrl = uploaded.data.url;
          setUploadedAvatar({ sourceUri: avatarAsset.uri, url: avatarUrl });
        }
      } catch (error) {
        setFailure(errorMessage(error, translate('profile.thePhotoWasntUploadedYourProfileHasnt')));
        return;
      }
    }
    const next = { ...settings, avatar_url: avatarUrl };
    try {
      await updateProfile.mutateAsync(next);
      setAvatarAsset(null);
      setUploadedAvatar(null);
    } catch (error) {
      setFailure(errorMessage(error, translate('profile.yourProfileDetailsWerentSaved')));
      return;
    }
    if (settings.country_code && (settings.country_code !== profileQuery.data?.country_code || settings.city_id !== profileQuery.data?.city_id)) {
      try {
        await updateLocation.mutateAsync({ countryCode: settings.country_code, cityId: settings.city_id, timezone: configurationQuery.data?.defaultTimezone ?? settings.timezone });
      } catch (error) {
        setFailure(errorMessage(error, translate('profile.profileSavedButYourLocationCouldntBe')));
        return;
      }
    }
    try {
      setSelectedInterests(settings.interests);
      await saveInterests();
    } catch (error) {
      setFailure(errorMessage(error, translate('profile.profileSavedButYourExplorePreferencesCouldnt')));
      return;
    }
    router.back();
  };
  

  if (profileQuery.isLoading || !settings) return <LoadingState label={translate('profile.loadingProfile')} />;
  if (profileQuery.isError) return <ErrorState title={translate('profile.profileUnavailable')} message={translate('profile.weCantLoadYourDetailsRightNow')} retry={() => void profileQuery.refetch()} />;

  const avatarUri = avatarAsset?.uri ?? settings.avatar_url;
  return <View className="flex-1" style={{ backgroundColor: colors.background }}>
    <View className="flex-row items-center border-b px-4 py-3" style={[{ borderColor: colors.border }, Platform.OS === 'android' && { paddingTop: insets.top + 12 }]}><TouchableOpacity onPress={() => router.back()} className="-ml-2 p-2" accessibilityRole="button" accessibilityLabel={translate('common.back')}><Ionicons name="chevron-back" size={24} color={colors.text} /></TouchableOpacity><Text className="ml-2 text-xl font-bold" style={{ color: colors.text }}>{translate('profile.editProfile')}</Text></View>
    <YeyamoFormScreen footer={<View className="p-4"><Button label={translate('common.save')} onPress={() => void handleSave()} isLoading={busy} /></View>}>
      <View className="items-center border-b py-6" style={{ borderColor: colors.border }}><View className="relative">{avatarUri ? <Image source={{ uri: avatarUri }} className="h-24 w-24 rounded-full" /> : <View className="h-24 w-24 items-center justify-center rounded-full" style={{ backgroundColor: colors.elevated }}><Ionicons name="person" size={40} color={colors.textMuted} /></View>}<TouchableOpacity className="absolute bottom-0 right-0 h-8 w-8 items-center justify-center rounded-full" style={{ backgroundColor: colors.primary }} onPress={() => void handlePickAvatar()} accessibilityRole="button" accessibilityLabel={translate('profile.editPhoto')}><Ionicons name="camera" size={16} color="#FFFFFF" /></TouchableOpacity></View><Text className="mt-2 text-xs" style={{ color: colors.textSecondary }}>{translate('profile.profilePhoto')}</Text></View>
      <View className="gap-4 px-4 py-6">
        {failure ? <View className="rounded-xl border p-3" style={{ borderColor: colors.primary, backgroundColor: colors.surface }}><Text style={{ color: colors.textSecondary }}>{failure}</Text></View> : null}
        <Input label={translate('auth.registerScreen.displayName')} value={settings.display_name} onChangeText={(display_name) => setSettings({ ...settings, display_name })} placeholder={translate('profile.yourName')} maxLength={100} />
        <Input label={translate('profile.username')} value={settings.username} editable={false} helperText={translate('profile.youCantChangeYourUsernameYet')} autoCapitalize="none" />
        <Input label={translate('profile.aboutMe')} value={settings.bio ?? ''} onChangeText={(bio) => setSettings({ ...settings, bio })} placeholder={translate('profile.tellUsAboutYourself')} multiline numberOfLines={4} maxLength={500} />
        <FormSelect label={translate('adventure.country')} value={settings.country_code ?? undefined} options={countryOptions} placeholder={countriesQuery.isLoading ? translate('auth.partnerScreen.loadingShort') : translate('auth.registerScreen.selectCountry')} onChange={(country_code) => { setArea({}); setSettings({ ...settings, country_code, city_id: null }); }} />
        {countriesQuery.isError ? <Text className="-mt-3 text-xs" style={{ color: colors.primary }}>{translate('auth.registerScreen.countryFailed')}</Text> : null}
        {/*
          F4 b. La ville n'est plus proposee seule : region, puis arrondissement,
          puis ville, par le MEME composant que la suggestion de lieu et les
          filtres. Une liste de villes sans region oblige a chercher « Yaounde »
          parmi toutes les villes du pays.

          Le quartier est ecarte ici : le profil enregistre un pays et une ville,
          et le serveur n'a pas de champ de localite sur ce chemin.
        */}
        <AdministrativeAreaFields
          countryCode={settings.country_code ?? null}
          value={area}
          onChange={(next) => { setArea(next); setSettings({ ...settings, city_id: next.cityId ?? null }); }}
          includeLocality={false}
        />
        <MultiSelect label={translate('profile.interests')} values={settings.interests} options={AVAILABLE_INTERESTS.map((interest) => ({ label: interest.label, value: interest.id }))} onChange={(interests) => setSettings({ ...settings, interests })} />
        <Text className="-mt-2 text-xs leading-5" style={{ color: colors.textSecondary }}>{translate('profile.theseInterestsAreSavedOnThisDevice')}</Text>
      </View>
      {editingAvatar ? <YeyamoImageFilterEditor asset={editingAvatar} onCancel={() => setEditingAvatar(null)} onConfirm={(filtered) => { setAvatarAsset(filtered); setUploadedAvatar(null); setEditingAvatar(null); }} /> : null}
    </YeyamoFormScreen>
  </View>;
}
