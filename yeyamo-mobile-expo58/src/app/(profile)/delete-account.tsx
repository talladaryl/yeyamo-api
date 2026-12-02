import { useCallback, useEffect, useRef, useState } from 'react';
import { ScrollView, Text, TouchableOpacity, View } from 'react-native';
import { useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { CodeInput } from '@/components/auth/CodeInput';
import { useThemeStore } from '@/features/theme/theme.store';
import { useAuthStore } from '@/features/auth/auth.store';
import { authService } from '@/features/auth/auth.service';
import {
  DELETION_REASONS,
  accountDeletionApi,
  readAttemptsLeft,
  type DeletionReason,
} from '@/features/auth/account-deletion.api';
import { getUserMessage } from '@/services/api/errors';
import { formatDate } from '@/utils/format';

/**
 * Supprimer son compte, en trois etapes dans un seul ecran.
 *
 * <p>Un seul ecran plutot qu'une pile de trois : la personne voit en
 * permanence ou elle en est, et un retour en arriere ne la laisse jamais sur
 * une etape orpheline dont le code a deja ete envoye.</p>
 *
 * <p>Le compte est desactive des l'etape 2. L'effacement n'a lieu que trente
 * jours plus tard, et une simple reconnexion l'annule : c'est ce que l'etape 3
 * explique, avec la date.</p>
 */

/**
 * Le rouge des actions irreversibles.
 *
 * <p>Depuis la cloture X5-X7, c'est un jeton du theme
 * ({@code src/constants/theme.ts}) : {@code #B91C1C} en clair, eclairci en
 * sombre ou il manquait de contraste. Distinct de {@code primary}, qui est le
 * rouge de la marque -- sans cette distinction, ce bouton serait indiscernable
 * d'une action ordinaire. Couleur pleine, sans degrade.</p>
 *
 * <p>Les composants de ce fichier qui n'ont pas {@code colors} en portee
 * passent par {@code useThemeStore} ; les autres lisent {@code colors.danger}
 * directement.</p>
 */
function useDanger(): string {
  return useThemeStore((state) => state.colors.danger);
}

type Step = 'explain' | 'code' | 'done';

export default function DeleteAccountScreen() {
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const isDemo = useAuthStore((state) => state.sessionMode?.startsWith('demo-') ?? false);

  const [step, setStep] = useState<Step>('explain');
  const [reason, setReason] = useState<DeletionReason | null>(null);
  const [code, setCode] = useState('');
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<string | null>(null);
  const [attemptsLeft, setAttemptsLeft] = useState<number | null>(null);
  const [resendAt, setResendAt] = useState<number | null>(null);
  const [secondsLeft, setSecondsLeft] = useState(0);
  const [scheduledAt, setScheduledAt] = useState<string | null>(null);

  // Le compte a rebours de la nouvelle demande. Un seul intervalle, arrete des
  // que l'echeance change ou que l'ecran se ferme, pour qu'il ne continue pas
  // a tourner en arriere-plan.
  const timer = useRef<ReturnType<typeof setInterval> | null>(null);
  useEffect(() => {
    if (resendAt === null) return;
    const tick = () => setSecondsLeft(Math.max(0, Math.ceil((resendAt - Date.now()) / 1000)));
    tick();
    timer.current = setInterval(tick, 1000);
    return () => {
      if (timer.current) clearInterval(timer.current);
      timer.current = null;
    };
  }, [resendAt]);

  const sendCode = useCallback(async () => {
    setBusy(true);
    setFailure(null);
    try {
      const sent = await accountDeletionApi.requestCode();
      const available = Date.parse(sent.resendAvailableAt);
      setResendAt(Number.isNaN(available) ? null : available);
      setCode('');
      setAttemptsLeft(null);
      setStep('code');
    } catch (error: unknown) {
      setFailure(getUserMessage(error));
    } finally {
      setBusy(false);
    }
  }, []);

  const confirm = useCallback(async () => {
    setBusy(true);
    setFailure(null);
    try {
      const confirmed = await accountDeletionApi.confirm(code, reason);
      setScheduledAt(confirmed.scheduledDeletionAt);
      setStep('done');
    } catch (error: unknown) {
      setFailure(getUserMessage(error));
      setAttemptsLeft(readAttemptsLeft(error));
      setCode('');
    } finally {
      setBusy(false);
    }
  }, [code, reason]);

  // La session locale ne part qu'apres la confirmation du serveur : c'est la
  // reponse 200 qui autorise a effacer les donnees protegees, jamais l'ecran.
  const finish = useCallback(async () => {
    setBusy(true);
    try {
      await authService.clearLocalSession();
      router.replace('/');
    } finally {
      setBusy(false);
    }
  }, [router]);

  return (
    <SafeScreen>
      <View className="flex-row items-center border-b px-4 py-3" style={{ borderColor: colors.border }}>
        {step === 'done' ? (
          // Plus de retour : le compte est deja desactive, revenir en arriere
          // afficherait un ecran qui propose ce qui vient d'etre fait.
          <View className="p-2" />
        ) : (
          <TouchableOpacity
            onPress={() => router.back()}
            className="-ml-2 p-2"
            accessibilityRole="button"
            accessibilityLabel="Retour"
          >
            <Icon library="feather" name="chevron-left" size={24} color={colors.text} />
          </TouchableOpacity>
        )}
        <Text className="ml-2 text-xl font-bold" style={{ color: colors.text }}>Supprimer le compte</Text>
      </View>

      <ScrollView contentContainerStyle={{ padding: 16, paddingBottom: 40 }} keyboardShouldPersistTaps="handled">
        {isDemo ? (
          <Panel>
            <Icon library="feather" name="info" size={26} color={colors.primary} />
            <Text className="mt-4 text-lg font-bold" style={{ color: colors.text }}>Indisponible en mode demonstration</Text>
            <Text className="mt-2 leading-6" style={{ color: colors.textSecondary }}>
              Une session de demonstration n{"’"}a pas de compte serveur a supprimer. Connectez-vous avec vos identifiants pour utiliser cet ecran.
            </Text>
          </Panel>
        ) : step === 'explain' ? (
          <Explain reason={reason} onReason={setReason} onSend={sendCode} busy={busy} failure={failure} />
        ) : step === 'code' ? (
          <CodeStep
            code={code}
            onCode={setCode}
            onConfirm={confirm}
            onResend={sendCode}
            secondsLeft={secondsLeft}
            attemptsLeft={attemptsLeft}
            busy={busy}
            failure={failure}
          />
        ) : (
          <Done scheduledAt={scheduledAt} onFinish={finish} busy={busy} />
        )}
      </ScrollView>
    </SafeScreen>
  );
}

// ---- Etape 1 : ce qui va se passer ----------------------------------------

function Explain({ reason, onReason, onSend, busy, failure }: {
  reason: DeletionReason | null;
  onReason: (value: DeletionReason | null) => void;
  onSend: () => void;
  busy: boolean;
  failure: string | null;
}) {
  const colors = useThemeStore((state) => state.colors);
  const danger = useDanger();
  return (
    <View>
      <Panel borderColor={danger}>
        <Icon library="feather" name="alert-triangle" size={26} color={danger} />
        <Text className="mt-4 text-lg font-bold" style={{ color: colors.text }}>Votre compte sera desactive immediatement</Text>
        <Text className="mt-2 leading-6" style={{ color: colors.textSecondary }}>
          Des la confirmation, votre profil, vos publications, vos commentaires et vos avis disparaissent pour les autres. Vous n{"’"}apparaissez plus dans les recherches ni dans les classements.
        </Text>
      </Panel>

      <Panel className="mt-4">
        <Text className="font-bold" style={{ color: colors.text }}>Vous avez trente jours pour revenir</Text>
        <Text className="mt-2 leading-6" style={{ color: colors.textSecondary }}>
          Pendant ce delai, rien n{"’"}est detruit. Il suffit de vous reconnecter avec vos identifiants habituels : tout revient exactement comme avant, y compris vos abonnes, vos points et vos badges.
        </Text>
        <Text className="mt-3 leading-6" style={{ color: colors.textSecondary }}>
          Passe ce delai, l{"’"}effacement est definitif et ne peut plus etre annule.
        </Text>
      </Panel>

      <Panel className="mt-4">
        <Text className="font-bold" style={{ color: colors.text }}>Ce qui est conserve</Text>
        <Row icon="file-text" label="Vos factures et vos commandes" detail="La loi impose de les garder, mais elles ne portent plus votre nom." />
        <Row icon="message-square" label="Vos messages dans les conversations" detail="Ils restent lisibles par vos interlocuteurs, sous « Compte supprime »." />
        <Row icon="award" label="Vos certificats d'authenticite" detail="Ils prouvent l'origine d'une oeuvre a son acheteur." />
      </Panel>

      <Panel className="mt-4">
        <Text className="font-bold" style={{ color: colors.text }}>Pourquoi partez-vous ?</Text>
        <Text className="mt-1 text-sm" style={{ color: colors.textMuted }}>Facultatif. Cela ne change rien a la suppression.</Text>
        <View className="mt-3">
          {DELETION_REASONS.map((choice) => {
            const picked = reason === choice.value;
            return (
              <TouchableOpacity
                key={choice.value}
                onPress={() => onReason(picked ? null : choice.value)}
                className="mt-2 flex-row items-center rounded-xl border px-4 py-3"
                style={{
                  borderColor: picked ? colors.primary : colors.border,
                  backgroundColor: picked ? colors.elevated : 'transparent',
                }}
                accessibilityRole="radio"
                accessibilityState={{ selected: picked }}
              >
                <Icon
                  library="feather"
                  name={picked ? 'check-circle' : 'circle'}
                  size={19}
                  color={picked ? colors.primary : colors.textMuted}
                />
                <Text className="ml-3 flex-1" style={{ color: colors.text }}>{choice.label}</Text>
              </TouchableOpacity>
            );
          })}
        </View>
      </Panel>

      {failure ? <Failure message={failure} /> : null}

      <Button
        label="Recevoir le code par e-mail"
        onPress={onSend}
        isLoading={busy}
        fullWidth
        className="mt-5"
        style={{ backgroundColor: danger }}
        accessibilityHint="Un code a six chiffres sera envoye a l'adresse de votre compte."
      />
      <Text className="mt-3 text-center text-xs leading-5" style={{ color: colors.textMuted }}>
        Un code a six chiffres sera envoye a l{"’"}adresse e-mail de votre compte. Rien n{"’"}est supprime avant que vous ne l{"’"}ayez saisi.
      </Text>
    </View>
  );
}

// ---- Etape 2 : le code ----------------------------------------------------

function CodeStep({ code, onCode, onConfirm, onResend, secondsLeft, attemptsLeft, busy, failure }: {
  code: string;
  onCode: (value: string) => void;
  onConfirm: () => void;
  onResend: () => void;
  secondsLeft: number;
  attemptsLeft: number | null;
  busy: boolean;
  failure: string | null;
}) {
  const colors = useThemeStore((state) => state.colors);
  const danger = useDanger();
  const plural = attemptsLeft !== null && attemptsLeft > 1 ? 's' : '';
  return (
    <View>
      <Panel>
        <Icon library="feather" name="mail" size={26} color={colors.primary} />
        <Text className="mt-4 text-lg font-bold" style={{ color: colors.text }}>Saisissez le code recu</Text>
        <Text className="mt-2 leading-6" style={{ color: colors.textSecondary }}>
          Nous avons envoye un code a six chiffres a l{"’"}adresse e-mail de votre compte.
        </Text>
        <View className="mt-5">
          <CodeInput value={code} onChangeText={onCode} disabled={busy} />
        </View>
        {attemptsLeft !== null ? (
          <Text className="mt-3 text-center text-sm font-semibold" style={{ color: danger }}>
            {attemptsLeft > 0
              ? `${attemptsLeft} essai${plural} restant${plural}.`
              : 'Plus aucun essai. Demandez un nouveau code.'}
          </Text>
        ) : null}
      </Panel>

      {failure ? <Failure message={failure} /> : null}

      <Button
        label="Confirmer la suppression"
        onPress={onConfirm}
        isLoading={busy}
        disabled={code.length !== 6}
        fullWidth
        className="mt-5"
        style={{ backgroundColor: danger }}
      />
      <Button
        label={secondsLeft > 0 ? `Nouveau code dans ${secondsLeft} s` : 'Envoyer un nouveau code'}
        variant="outline"
        onPress={onResend}
        disabled={busy || secondsLeft > 0}
        fullWidth
        className="mt-3"
      />
    </View>
  );
}

// ---- Etape 3 : c'est fait -------------------------------------------------

function Done({ scheduledAt, onFinish, busy }: {
  scheduledAt: string | null;
  onFinish: () => void;
  busy: boolean;
}) {
  const colors = useThemeStore((state) => state.colors);
  const deadline = scheduledAt ? formatDate(scheduledAt) : null;
  return (
    <View>
      <Panel>
        <Icon library="feather" name="check-circle" size={26} color={colors.primary} />
        <Text className="mt-4 text-lg font-bold" style={{ color: colors.text }}>Votre compte est desactive</Text>
        <Text className="mt-2 leading-6" style={{ color: colors.textSecondary }}>
          Vous n{"’"}apparaissez plus pour les autres. Vos donnees ne sont pas encore effacees.
        </Text>
      </Panel>

      <Panel className="mt-4" borderColor={colors.primary}>
        <Text className="font-bold" style={{ color: colors.text }}>
          {deadline ? `Vous pouvez revenir jusqu'au ${deadline}` : 'Vous pouvez revenir pendant trente jours'}
        </Text>
        <Text className="mt-2 leading-6" style={{ color: colors.textSecondary }}>
          Reconnectez-vous avec vos identifiants habituels et votre compte reprend sa place, intact. Nous vous proposerons d{"’"}annuler la suppression des l{"’"}ecran de connexion.
        </Text>
        <Text className="mt-3 leading-6" style={{ color: colors.textSecondary }}>
          {deadline ? `Apres le ${deadline}, l'effacement est definitif.` : 'Passe ce delai, l’effacement est definitif.'}
        </Text>
      </Panel>

      <Button label="Fermer la session" onPress={onFinish} isLoading={busy} fullWidth className="mt-5" />
    </View>
  );
}

// ---- Briques partagees ----------------------------------------------------

function Panel({ children, className, borderColor }: {
  children: React.ReactNode;
  className?: string;
  borderColor?: string;
}) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <View
      className={`rounded-2xl border p-5 ${className ?? ''}`}
      style={{ backgroundColor: colors.surface, borderColor: borderColor ?? colors.border }}
    >
      {children}
    </View>
  );
}

function Row({ icon, label, detail }: { icon: string; label: string; detail: string }) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <View className="mt-4 flex-row">
      <Icon library="feather" name={icon} size={19} color={colors.textMuted} />
      <View className="ml-3 flex-1">
        <Text className="font-semibold" style={{ color: colors.text }}>{label}</Text>
        <Text className="mt-1 text-sm leading-5" style={{ color: colors.textSecondary }}>{detail}</Text>
      </View>
    </View>
  );
}

function Failure({ message }: { message: string }) {
  const danger = useDanger();
  return (
    <View className="mt-4 flex-row items-start rounded-xl border p-4" style={{ borderColor: danger }}>
      <Icon library="feather" name="alert-circle" size={19} color={danger} />
      <Text className="ml-3 flex-1 leading-5" style={{ color: danger }}>{message}</Text>
    </View>
  );
}
