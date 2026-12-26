import { useState } from 'react';
import { ActivityIndicator, Alert, KeyboardAvoidingView, Platform, ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Input } from '@/components/ui/Input';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { usePartnerEvent } from '@/features/partner-events/usePartnerEvents';
import { useAddStaffByEmail, useEventStaff, useRemoveStaff } from '@/features/partner-events/useEventStaff';
import { getUserMessage } from '@/services/api/errors';
import type { StaffMember } from '@/features/partner-events/partner-events.types';

/** Ce qu'un membre d'équipe peut faire. Le partenaire n'accorde que celui-là. */
const ROLE_LABEL: Record<StaffMember['role'], string> = {
  ACCESS_CONTROLLER: 'Contrôle des billets',
  EVENT_MANAGER: 'Gestion de l’événement',
  CASHIER: 'Caisse',
  SUPERVISOR: 'Supervision',
};

export default function EventStaffScreen() {
  const params = useLocalSearchParams<{ id?: string }>();
  const eventId = Array.isArray(params.id) ? params.id[0] ?? '' : params.id ?? '';
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const event = usePartnerEvent(eventId);
  const staff = useEventStaff(eventId);
  const add = useAddStaffByEmail(eventId);
  const remove = useRemoveStaff(eventId);

  const [email, setEmail] = useState('');
  const [adding, setAdding] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);

  const members = (staff.data ?? []).filter((member) => member.status === 'ACTIVE');

  const submit = async () => {
    setFailure(null);
    try {
      await add.mutateAsync(email.trim());
      setEmail('');
      setAdding(false);
      /*
       * T2-D 5.1. Le MÊME message, que le compte existe ou non.
       *
       * Il disait « Membre ajouté » suivi du nom du compte trouvé : sa seule
       * présence apprenait à l'organisateur qu'une adresse a un compte YeYamo,
       * et une série d'adresses lui donnait la liste des comptes. Le serveur ne
       * rend plus ni nom ni identifiant d'affectation, et l'écran ne peut donc
       * plus rien en dire.
       *
       * Quand le compte n'existe pas encore, l'invitation est gardée et un
       * courriel part : la personne rejoint l'équipe en créant son compte avec
       * cette adresse. La liste ci-dessous ne montre que les membres déjà
       * affectés — c'est voulu : y faire figurer les invitations en attente
       * rétablirait la distinction.
       */
      Alert.alert(
        'Invitation envoyée',
        "Si cette adresse a déjà un compte YeYamo, l'accès au scan est immédiat. Sinon, la personne rejoindra l'équipe en créant son compte avec cette adresse.",
      );
    } catch (error) {
      setFailure(getUserMessage(error));
    }
  };

  const confirmRemove = (member: StaffMember) => {
    Alert.alert('Retirer ce membre ?', `${member.displayName} ne pourra plus contrôler les billets de cet événement.`, [
      { text: 'Annuler', style: 'cancel' },
      {
        text: 'Retirer',
        style: 'destructive',
        onPress: async () => {
          setFailure(null);
          try {
            await remove.mutateAsync(member.assignmentId);
          } catch (error) {
            setFailure(getUserMessage(error));
          }
        },
      },
    ]);
  };

  return (
    <SafeScreen>
      <View className="flex-row items-center px-4 pb-3 pt-2">
        <TouchableOpacity
          onPress={() => router.back()}
          accessibilityRole="button"
          accessibilityLabel="Retour"
          className="mr-3 h-11 w-11 items-center justify-center rounded-full"
          style={{ backgroundColor: colors.elevated }}
        >
          <Icon name="arrow-back" size={22} color={colors.text} />
        </TouchableOpacity>
        <View className="flex-1">
          <Text className="text-lg font-extrabold" style={{ color: colors.text }}>Équipe</Text>
          <Text className="text-xs" numberOfLines={1} style={{ color: colors.textSecondary }}>
            {event.data?.title ?? 'Événement'}
          </Text>
        </View>
      </View>

      <KeyboardAvoidingView className="flex-1" behavior={Platform.OS === 'ios' ? 'padding' : undefined}>
        <ScrollView keyboardShouldPersistTaps="handled" contentContainerStyle={{ padding: 16, paddingBottom: 40 }}>
          <View className="mb-4 p-3.5" style={{ borderRadius: 12, backgroundColor: colors.elevated }}>
            <Text className="text-xs" style={{ color: colors.text }}>
              Un membre d’équipe peut seulement scanner les billets de cet événement. Il ne voit ni vos ventes ni
              vos revenus.
            </Text>
          </View>

          {staff.isPending ? <ActivityIndicator color={colors.primary} /> : null}
          {!staff.isPending && members.length === 0 ? (
            <Text className="text-sm" style={{ color: colors.textSecondary }}>
              Aucun membre d’équipe. Ajoutez la personne qui contrôlera les billets à l’entrée.
            </Text>
          ) : null}

          {members.map((member) => (
            <View
              key={member.assignmentId}
              className="mb-3 flex-row items-center p-3.5"
              style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
            >
              <View className="h-10 w-10 items-center justify-center rounded-full" style={{ backgroundColor: colors.accentSoft }}>
                <Icon library="feather" name="user" size={17} color={colors.primary} />
              </View>
              <View className="ml-3 flex-1">
                <Text className="text-sm font-bold" style={{ color: colors.text }}>{member.displayName}</Text>
                <Text className="text-xs" style={{ color: colors.textSecondary }}>{ROLE_LABEL[member.role]}</Text>
              </View>
              <TouchableOpacity
                onPress={() => confirmRemove(member)}
                accessibilityRole="button"
                accessibilityLabel={`Retirer ${member.displayName}`}
                style={{ minHeight: 44, justifyContent: 'center', paddingHorizontal: 8 }}
              >
                <Text className="text-sm font-bold" style={{ color: colors.danger }}>Retirer</Text>
              </TouchableOpacity>
            </View>
          ))}

          {adding ? (
            <View className="mt-2 p-4" style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}>
              <Input
                label="Adresse e-mail du compte YeYamo"
                value={email}
                onChangeText={setEmail}
                keyboardType="email-address"
                autoCapitalize="none"
                autoCorrect={false}
                placeholder="prenom.nom@exemple.com"
                helperText="La personne doit déjà avoir un compte YeYamo."
              />
              {failure ? <Text className="mt-2 text-sm" style={{ color: colors.danger }}>{failure}</Text> : null}
              <View className="mt-4">
                <Button
                  label="Ajouter ce membre"
                  disabled={!/.+@.+\..+/.test(email.trim()) || add.isPending}
                  isLoading={add.isPending}
                  onPress={() => void submit()}
                />
              </View>
              <TouchableOpacity
                onPress={() => { setAdding(false); setFailure(null); }}
                accessibilityRole="button"
                className="mt-2 items-center justify-center"
                style={{ minHeight: 44 }}
              >
                <Text className="text-sm font-semibold" style={{ color: colors.textSecondary }}>Annuler</Text>
              </TouchableOpacity>
            </View>
          ) : (
            <View className="mt-4">
              <Button label="Ajouter un membre" variant="outline" onPress={() => setAdding(true)} />
              {failure ? <Text className="mt-3 text-sm" style={{ color: colors.danger }}>{failure}</Text> : null}
            </View>
          )}
        </ScrollView>
      </KeyboardAvoidingView>
    </SafeScreen>
  );
}
