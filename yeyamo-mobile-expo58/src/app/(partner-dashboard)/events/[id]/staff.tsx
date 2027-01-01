import { useTypedT } from '@/features/language/useT';
import { KeyboardAvoidingView, Platform, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { usePartnerEvent } from '@/features/partner-events/usePartnerEvents';
import { EventTeamInvite } from '@/components/partner-events/EventTeamInvite';

export default function EventStaffScreen() {
  const translate = useTypedT();
  const params = useLocalSearchParams<{ id?: string }>();
  const eventId = Array.isArray(params.id) ? params.id[0] ?? '' : params.id ?? '';
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const event = usePartnerEvent(eventId);

  return (
    <SafeScreen>
      <View className="flex-row items-center px-4 pb-3 pt-2">
        <TouchableOpacity
          onPress={() => router.back()}
          accessibilityRole="button"
          accessibilityLabel={translate('common.back')}
          className="mr-3 h-11 w-11 items-center justify-center rounded-full"
          style={{ backgroundColor: colors.elevated }}
        >
          <Icon name="arrow-back" size={22} color={colors.text} />
        </TouchableOpacity>
        <View className="flex-1">
          <Text className="text-lg font-extrabold" style={{ color: colors.text }}>{translate('partner.team')}</Text>
          <Text className="text-xs" numberOfLines={1} style={{ color: colors.textSecondary }}>
            {event.data?.title ?? translate('create.event')}
          </Text>
        </View>
      </View>

      <KeyboardAvoidingView className="flex-1" behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
        <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={{ padding: 16, paddingBottom: 40 }}>
          {/*
            H2 1.4. Le MÊME écran que l'étape « Équipe » du parcours de création.

            Cet écran portait son propre formulaire, limité à une adresse e-mail,
            dont l'aide disait encore « La personne doit déjà avoir un compte
            YeYamo » — ce qui n'était plus vrai depuis T2-D 5.1, qui garde
            l'invitation jusqu'à l'inscription. Un seul composant désormais : ce
            que l'organisateur vient d'utiliser pendant la création est ce qu'il
            retrouve ici.
          */}
          <EventTeamInvite eventId={eventId} />
        </ScrollView>
      </KeyboardAvoidingView>
    </SafeScreen>
  );
}
