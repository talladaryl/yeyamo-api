import { useTypedT } from '@/features/language/useT';
import { useState } from 'react';
import { Alert, View, Text, TextInput } from 'react-native';
import { useRouter } from 'expo-router';
import { Icon } from '@/components/ui/Icon';
import { Stepper } from '@/components/ui/Stepper';
import { YeyamoFormScreen } from '@/components/forms/YeyamoFormScreen';
import { YeyamoFormFooter } from '@/components/forms/YeyamoFormFooter';
import { usePartnerStore } from '@/features/partner/partner.store';
import { useThemeStore } from '@/features/theme/theme.store';
import { formValidation } from '@/utils/formValidation';

export default function AddPlaceStep3Screen() {
  const translate = useTypedT();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const { placeForm, setPlaceForm, setPlaceStep } = usePartnerStore();
  
  const [phone, setPhone] = useState(placeForm.phone || '');
  const [email, setEmail] = useState(placeForm.contact_email || '');
  const [website, setWebsite] = useState(placeForm.website || '');
  const [facebook, setFacebook] = useState(placeForm.facebook || '');
  const [instagram, setInstagram] = useState(placeForm.instagram || '');
  const [twitter, setTwitter] = useState(placeForm.twitter || '');

  const handleContinue = () => {
    const error = formValidation.phone(phone, true) ?? formValidation.email(email) ?? formValidation.url(website);
    if (error) { Alert.alert(translate('partner.checkYourContactDetails'), error); return; }
    setPlaceForm({
      phone,
      contact_email: email,
      website,
      facebook,
      instagram,
      twitter,
    });
    setPlaceStep(4);
    router.push('/(partner)/add-place-photos');
  };

  /*
   * T2-A 3.2 : l'en-tête est déclaré dans `(partner)/_layout.tsx`.
   * T2-B 2.2 : le pied de formulaire partagé remplace la barre `absolute
   * bottom-0`, qui passait derrière le clavier — une vue absolue ne se décale
   * pas, quel que soit le `KeyboardAvoidingView` qui l'entoure.
   */
  return (
    <YeyamoFormScreen
      footer={<YeyamoFormFooter onBack={() => router.back()} onContinue={handleContinue} disabled={!phone} />}
    >
      <View>
        <View className="px-4 py-6">
          {/* Stepper */}
          <Stepper currentStep={3} totalSteps={5} />

          {/* Icon Illustration */}
          <View className="items-center mb-6 mt-4">
            <View className="w-24 h-24 bg-[#EF4444]/20 rounded-full items-center justify-center mb-4">
              <Icon library="ionicons" name="call" size={48} color={colors.primary} />
            </View>
          </View>

          {/* Section: Détails du lieu */}
          <Text className="text-lg font-bold mb-4" style={{ color: colors.text }}>
            {translate('partner.placeDetails')}
          </Text>

          {/* Téléphone */}
          <View className="mb-4">
            <Text className="text-sm font-medium mb-2" style={{ color: colors.text }}>
              {translate('auth.registerScreen.phone')} <Text className="text-[#EF4444]">*</Text>
            </Text>
            <View className="flex-row items-center rounded-xl px-4 py-3 border" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
              <Icon library="ionicons" name="call-outline" size={20} color={colors.textSecondary} />
              <TextInput
                className="flex-1 text-sm ml-3" style={{ color: colors.text }}
                placeholder="+237 6 74 38 50 76"
                placeholderTextColor={colors.textSecondary}
                value={phone}
                onChangeText={setPhone}
                keyboardType="phone-pad"
              />
            </View>
          </View>

          {/* Email */}
          <View className="mb-4">
            <Text className="text-sm font-medium mb-2" style={{ color: colors.text }}>
              {translate('auth.email')}
            </Text>
            <View className="flex-row items-center rounded-xl px-4 py-3 border" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
              <Icon library="ionicons" name="mail-outline" size={20} color={colors.textSecondary} />
              <TextInput
                className="flex-1 text-sm ml-3" style={{ color: colors.text }}
                placeholder="contact@lafalaiseresort.com"
                placeholderTextColor={colors.textSecondary}
                value={email}
                onChangeText={setEmail}
                keyboardType="email-address"
                autoCapitalize="none"
              />
            </View>
          </View>

          {/* Site web */}
          <View className="mb-4">
            <Text className="text-sm font-medium mb-2" style={{ color: colors.text }}>
              {translate('partner.websiteOptional')}
            </Text>
            <View className="flex-row items-center rounded-xl px-4 py-3 border" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
              <Icon library="ionicons" name="globe-outline" size={20} color={colors.textSecondary} />
              <TextInput
                className="flex-1 text-sm ml-3" style={{ color: colors.text }}
                placeholder="www.lafalaiseresort.com"
                placeholderTextColor={colors.textSecondary}
                value={website}
                onChangeText={setWebsite}
                keyboardType="url"
                autoCapitalize="none"
              />
            </View>
          </View>

          {/* Section: Réseaux sociaux */}
          <Text className="text-base font-semibold mb-3 mt-4" style={{ color: colors.text }}>
            {translate('partner.websiteAndSocialMedia')}
          </Text>
          <Text className="text-xs mb-4" style={{ color: colors.textSecondary }}>
            {translate('partner.eGWwwExampleComOrExample')}
          </Text>

          {/* Facebook */}
          <View className="mb-4">
            <View className="flex-row items-center rounded-xl px-4 py-3 border" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
              <Icon library="ionicons" name="logo-facebook" size={20} color="#1877F2" />
              <TextInput
                className="flex-1 text-sm ml-3" style={{ color: colors.text }}
                placeholder="Facebook"
                placeholderTextColor={colors.textSecondary}
                value={facebook}
                onChangeText={setFacebook}
                autoCapitalize="none"
              />
            </View>
          </View>

          {/* Instagram */}
          <View className="mb-4">
            <View className="flex-row items-center rounded-xl px-4 py-3 border" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
              <Icon library="ionicons" name="logo-instagram" size={20} color="#E4405F" />
              <TextInput
                className="flex-1 text-sm ml-3" style={{ color: colors.text }}
                placeholder="Instagram"
                placeholderTextColor={colors.textSecondary}
                value={instagram}
                onChangeText={setInstagram}
                autoCapitalize="none"
              />
            </View>
          </View>

          {/* Twitter */}
          <View className="mb-4">
            <View className="flex-row items-center rounded-xl px-4 py-3 border" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
              <Icon library="ionicons" name="logo-twitter" size={20} color="#1DA1F2" />
              <TextInput
                className="flex-1 text-sm ml-3" style={{ color: colors.text }}
                placeholder="Twitter"
                placeholderTextColor={colors.textSecondary}
                value={twitter}
                onChangeText={setTwitter}
                autoCapitalize="none"
              />
            </View>
          </View>
        </View>

      </View>
    </YeyamoFormScreen>
  );
}
