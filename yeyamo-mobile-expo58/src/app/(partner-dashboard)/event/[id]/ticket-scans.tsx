import { useTypedT } from '@/features/language/useT';
import { useEffect, useRef, useState } from 'react';
import { ActivityIndicator, Alert, Text, TouchableOpacity, View } from 'react-native';
import { CameraView, useCameraPermissions, type BarcodeScanningResult } from 'expo-camera';
import * as Haptics from 'expo-haptics';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { SafeScreen } from '@/components/ui/SafeScreen';
import { Button } from '@/components/ui/Button';
import { Icon } from '@/components/ui/Icon';
import { randomUuid } from '@/utils/id';
import { useScanTicket } from '@/features/ticketing/useTicketing';
import { useThemeStore } from '@/features/theme/theme.store';
import type { ScanResult } from '@/features/ticketing/types';
import { normalizeApiError } from '@/services/api/errors';
import { participantsApi } from '@/features/partner-offers/participants.api';
import {
  CHECK_IN_PARTY_CHOICES,
  checkInDetail,
  enteredByThisScan,
  partyChoiceLabel,
} from '@/features/partner-offers/check-in-detail';
import { BOOKING_QR_PREFIX } from '@/features/partner-offers/partner-offers.types';
import { createIdempotencyKey } from '@/services/api/contracts';
import { formatDoualaDateTime } from '@/features/partner-shared/douala-time';
import { ticketCategoryLabel } from '@/features/ticketing/ticket-category';

/**
 * Les resultats affichables.
 *
 * <p>Les quatre derniers viennent du controle des <strong>reservations</strong> de P5 :
 * un QR de reservation porte le prefixe `YYB1.` et passe par une autre route que les
 * billets d'evenement.</p>
 */
type UiScanResult = ScanResult | 'NETWORK_ERROR' | 'SERVER_ERROR' | 'STAFF_FORBIDDEN'
  | 'CHECKED_IN' | 'ALREADY_CHECKED_IN' | 'WRONG_SLOT' | 'NOT_CONFIRMED'
  | 'IDEMPOTENCY_KEY_REQUIRED';
const SCAN_RESET_DELAY_MS = 1800;
function getResult(translate: ReturnType<typeof useTypedT>): Record<UiScanResult, { title: string; color: string; icon: string; feedback: Haptics.NotificationFeedbackType }> {
  return {
  VALID: { title: translate('partner.validTicket'), color: '#22C55E', icon: 'checkmark-circle', feedback: Haptics.NotificationFeedbackType.Success },
  ALREADY_USED: { title: translate('partner.alreadyUsed'), color: '#F59E0B', icon: 'warning', feedback: Haptics.NotificationFeedbackType.Warning },
  INVALID: { title: translate('partner.invalidTicket'), color: '#EF4444', icon: 'close-circle', feedback: Haptics.NotificationFeedbackType.Error },
  EXPIRED: { title: translate('partner.expiredTicket'), color: '#EF4444', icon: 'time', feedback: Haptics.NotificationFeedbackType.Error },
  CANCELLED: { title: translate('partner.canceledTicket'), color: '#EF4444', icon: 'ban', feedback: Haptics.NotificationFeedbackType.Error },
  REFUNDED: { title: translate('partner.refundedTicket'), color: '#EF4444', icon: 'return-down-back', feedback: Haptics.NotificationFeedbackType.Error },
  WRONG_EVENT: { title: translate('partner.ticketForAnotherEvent'), color: '#EF4444', icon: 'swap-horizontal', feedback: Haptics.NotificationFeedbackType.Error },
  WRONG_GATE: { title: translate('partner.wrongEntrance'), color: '#F59E0B', icon: 'enter-outline', feedback: Haptics.NotificationFeedbackType.Warning },
  NOT_YET_VALID: { title: translate('partner.ticketNotValidYet'), color: '#F59E0B', icon: 'hourglass-outline', feedback: Haptics.NotificationFeedbackType.Warning },
  ACCESS_DENIED: { title: translate('partner.scanNotAuthorized'), color: '#EF4444', icon: 'shield-outline', feedback: Haptics.NotificationFeedbackType.Error },
  NETWORK_ERROR: { title: translate('partner.noConnection'), color: '#EF4444', icon: 'cloud-offline', feedback: Haptics.NotificationFeedbackType.Error },
  SERVER_ERROR: { title: translate('partner.validationServiceUnavailable'), color: '#EF4444', icon: 'server-outline', feedback: Haptics.NotificationFeedbackType.Error },
  STAFF_FORBIDDEN: { title: translate('partner.youCantCheckTicketsForThisEvent'), color: '#EF4444', icon: 'shield-outline', feedback: Haptics.NotificationFeedbackType.Error },
  CHECKED_IN: { title: translate('offers.bookingConfirmed'), color: '#22C55E', icon: 'checkmark-circle', feedback: Haptics.NotificationFeedbackType.Success },
  ALREADY_CHECKED_IN: { title: translate('partner.alreadyCheckedIn'), color: '#F59E0B', icon: 'warning', feedback: Haptics.NotificationFeedbackType.Warning },
  WRONG_SLOT: { title: translate('partner.differentTimeSlot'), color: '#F59E0B', icon: 'swap-horizontal', feedback: Haptics.NotificationFeedbackType.Warning },
  NOT_CONFIRMED: { title: translate('partner.bookingNotConfirmed'), color: '#EF4444', icon: 'close-circle', feedback: Haptics.NotificationFeedbackType.Error },
  IDEMPOTENCY_KEY_REQUIRED: { title: translate('partner.validationNotSaved'), color: '#EF4444', icon: 'close-circle', feedback: Haptics.NotificationFeedbackType.Error },
};
}

export default function TicketScansScreen() {
  const translate = useTypedT();
  const RESULT = getResult(translate);
  const params = useLocalSearchParams<{ id?: string | string[]; title?: string; slotId?: string }>();
  const eventId = Array.isArray(params.id) ? params.id[0] ?? '' : params.id ?? '';
  // Le titre, quand l'appelant le passe : un identifiant ne dit rien a la personne
  // qui scanne a l'entree.
  const eventTitle = typeof params.title === 'string' && params.title ? params.title : translate('partner.eventV0', { v0: String(eventId) });
  // Le creneau courant, quand le scanner est ouvert depuis les participants d'une
  // offre : un QR de reservation d'un autre creneau sera refuse.
  const slotId = typeof params.slotId === 'string' && params.slotId ? params.slotId : null;
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const [permission, requestPermission] = useCameraPermissions();
  const requestedPermission = useRef(false);
  const scan = useScanTicket();
  const [torch, setTorch] = useState(false);
  const [blocked, setBlocked] = useState(false);
  const [result, setResult] = useState<UiScanResult | null>(null);
  const [history, setHistory] = useState<UiScanResult[]>([]);
  const [gate, setGate] = useState('Porte principale');
  const [checkedInCount, setCheckedInCount] = useState(0);
  /**
   * Combien de personnes font entrer au prochain scan (F3.2).
   *
   * <p>`null` fait entrer tout le groupe : c'est le cas courant, et c'est ce que
   * faisait l'ecran avant. Le choix est pris AVANT le scan, parce qu'un QR lu est
   * deja un geste : demander apres coup supposerait une lecture sans effet, que le
   * serveur n'expose pas -- et n'exposera pas, un QR lisible sans controle d'acces
   * etant precisement ce qu'on evite.</p>
   */
  const [party, setParty] = useState<number | null>(null);
  /** La phrase secondaire de l'ecran de resultat, quand le serveur en dit plus. */
  const [detail, setDetail] = useState<string | null>(null);

  useEffect(() => {
    if (permission && !permission.granted && permission.canAskAgain && !requestedPermission.current) {
      requestedPermission.current = true;
      void requestPermission();
    }
  }, [permission, requestPermission]);

  const handleScan = async ({ data }: BarcodeScanningResult) => {
    if (blocked || scan.isPending || !eventId) return;
    setBlocked(true);
    setDetail(null);
    // Un QR de reservation porte son prefixe : aucune devinette, et le chemin des
    // billets d'evenement reste inchange pour tout le reste.
    if (data.startsWith(BOOKING_QR_PREFIX)) {
      await handleBookingScan(data);
      return;
    }
    let code: UiScanResult;
    try {
      const response = await scan.mutateAsync({
        qrToken: data,
        eventId,
        gateId: gate,
        deviceId: 'expo-camera',
        clientScanReference: randomUuid(),
        scannedAtClient: new Date().toISOString(),
      });
      code = response.result;
      // T2-C 6.4 : un billet deja utilise se refuse AVEC l'heure du premier
      // passage. « Deja utilise » sans rien d'autre ne permet ni de trancher un
      // litige a la porte, ni de distinguer un double scan d'une fraude.
      if (code === 'ALREADY_USED' && response.usedAt) {
        setDetail(translate('partner.firstEntryOnV0', { v0: String(formatDoualaDateTime(response.usedAt)) }));
      }
      if (code === 'VALID') {
        setCheckedInCount((count) => count + 1);
        // T2-C 4.4 : « Entree validee » AVEC la categorie. Le portier a besoin de
        // savoir si la personne entre en Standard ou en VVIP ; l'ecran n'avait
        // que le nom libre du type de billet, quand il l'avait.
        setDetail(translate('partner.categoryV0V1', { v0: String(ticketCategoryLabel(response.category)), v1: String(response.accessZone ? ` · ${response.accessZone}` : '') }));
      }
    } catch (error) {
      const apiError = normalizeApiError(error);
      if (!apiError.status) code = 'NETWORK_ERROR';
      // Un compte qui n'est ni le partenaire proprietaire ni un membre d'equipe
      // affecte : ticket-service repond ACCESS_DENIED dans le resultat du scan, et
      // TICKET_SCAN_FORBIDDEN quand la route elle-meme refuse.
      else if (apiError.status === 403 || apiError.code === 'TICKET_SCAN_FORBIDDEN') code = 'STAFF_FORBIDDEN';
      else if (apiError.status === 409 && apiError.code && apiError.code in RESULT) code = apiError.code as ScanResult;
      else code = 'SERVER_ERROR';
    }
    void Haptics.notificationAsync(RESULT[code].feedback);
    setResult(code);
    setHistory((items) => [code, ...items].slice(0, 20));
    setTimeout(() => { setResult(null); setBlocked(false); }, SCAN_RESET_DELAY_MS);
  };

  /**
   * Un QR de reservation : controle par `POST /api/v1/bookings/check-in`.
   *
   * <p>Le `slotId` courant est transmis quand l'ecran en a un : le serveur rend alors
   * `WRONG_SLOT` pour une reservation d'un autre creneau, plutot que de la valider par
   * megarde.</p>
   */
  const handleBookingScan = async (token: string) => {
    let code: UiScanResult;
    try {
      // Une cle par GESTE : deux lectures du meme QR pendant l'aller-retour sont
      // un seul geste et comptent une fois, mais un second passage volontaire du
      // meme groupe porte une autre cle et fait bien entrer le reste.
      const outcome = await participantsApi.checkIn(token, slotId, party, createIdempotencyKey());
      code = outcome.result;
      if (outcome.result === 'CHECKED_IN') {
        setCheckedInCount((count) => count + enteredByThisScan(outcome.entered));
        setDetail(checkInDetail(outcome.partySize, outcome.checkedInCount, outcome.remaining));
      }
      if (outcome.result === 'ALREADY_CHECKED_IN') {
        setDetail(outcome.checkedInAt
          ? translate('partner.everyoneCheckedInOnV0', { v0: String(formatDoualaDateTime(outcome.checkedInAt)) })
          : translate('partner.everyoneHasAlreadyCheckedIn'));
      }
      if (outcome.result === 'WRONG_SLOT') {
        setDetail(translate('partner.thisBookingIsForADifferentTime'));
      }
    } catch (error) {
      const apiError = normalizeApiError(error);
      code = !apiError.status ? 'NETWORK_ERROR'
        : apiError.status === 403 ? 'STAFF_FORBIDDEN' : 'SERVER_ERROR';
    }
    void Haptics.notificationAsync(RESULT[code].feedback);
    setResult(code);
    setHistory((items) => [code, ...items].slice(0, 20));
    setTimeout(() => { setResult(null); setBlocked(false); setDetail(null); }, SCAN_RESET_DELAY_MS);
  };

  /** Le selecteur « combien entrent », pose avant le scan. */
  const changeParty = () => Alert.alert(translate('partner.howManyPeopleAreEntering'),
    translate('partner.thisChoiceAppliesToTheNextCheck'),
    [...CHECK_IN_PARTY_CHOICES.map((choice) => ({
      text: partyChoiceLabel(choice),
      onPress: () => setParty(choice),
    })), { text: translate('common.cancel'), style: 'cancel' as const }]);

  const changeGate = () => Alert.alert(translate('partner.changeEntrance'), undefined, [
    { text: translate('partner.mainEntrance'), onPress: () => setGate('Porte principale') },
    { text: translate('partner.vipEntrance'), onPress: () => setGate('Entrée VIP') }, // i18n-exempt: identifiant de porte envoyé au serveur, libellé traduit séparément
    { text: translate('common.cancel'), style: 'cancel' },
  ]);

  if (!permission) return <SafeScreen><View className="flex-1 items-center justify-center"><ActivityIndicator color="#EF4444" /></View></SafeScreen>;
  if (!permission.granted) return <SafeScreen><Header title={eventTitle} count={checkedInCount} onBack={() => router.back()} /><View className="flex-1 items-center justify-center px-8"><Icon name="camera-outline" size={44} color={colors.textMuted} /><Text className="mt-4 text-center font-bold" style={{ color: colors.text }}>{translate('partner.cameraAccessRequired')}</Text><View className="mt-5"><Button label={translate('partner.allowCameraAccess')} onPress={requestPermission} /></View></View></SafeScreen>;

  return <SafeScreen style={{ backgroundColor: '#000000' }}><Header title={eventTitle} count={checkedInCount} onBack={() => router.back()} /><View className="flex-1 overflow-hidden"><CameraView style={{ flex: 1 }} facing="back" enableTorch={torch} barcodeScannerSettings={{ barcodeTypes: ['qr'] }} onBarcodeScanned={blocked || scan.isPending ? undefined : handleScan} /><View pointerEvents="none" className="absolute inset-0 items-center justify-center"><View className="h-64 w-64 rounded-3xl border-4 border-white/90" /><Text className="mt-5 rounded-full bg-black/60 px-4 py-2 text-xs font-semibold text-white">{translate('partner.centerTheYeyamoQrCode')}</Text></View>{result ? <ResultOverlay code={result} detail={detail} /> : null}</View><View className="border-t border-white/10 bg-black px-4 pb-4 pt-3"><Text className="mb-3 text-xs text-white/60">{gate === 'Porte principale' ? translate('partner.mainEntrance') : translate('partner.vipEntrance')}</Text><View className="flex-row justify-around"><Action icon={torch ? 'flash' : 'flash-outline'} label={translate('partner.flashlight')} onPress={() => setTorch((value) => !value)} /><Action icon="time-outline" label={translate('partner.history')} onPress={() => Alert.alert(translate('partner.history'), history.length ? translate('partner.v0ScanSThisSession', { v0: String(history.length) }) : translate('partner.noScans'))} /><Action icon="people-outline" label={party === null ? translate('partner.wholeGroup') : partyChoiceLabel(party)} onPress={changeParty} /><Action icon="enter-outline" label={translate('partner.switchEntrance')} onPress={changeGate} /></View></View></SafeScreen>;
}

function Header({ title, count, onBack }: { title: string; count: number; onBack: () => void }) {
  const translate = useTypedT(); return <View className="flex-row items-center bg-black px-4 py-2"><TouchableOpacity onPress={onBack} className="mr-3 h-11 w-11 items-center justify-center rounded-full bg-white/10" accessibilityRole="button" accessibilityLabel={translate('common.back')}><Icon name="arrow-back" size={21} color="#FFFFFF" /></TouchableOpacity><View className="flex-1"><Text className="text-sm font-bold text-white" numberOfLines={1}>{title}</Text><Text className="text-[10px] text-white/60">{translate('profile.ticketChecks')}</Text></View><Text className="text-lg font-extrabold text-white">{count}</Text></View>; }
function Action({ icon, label, onPress }: { icon: string; label: string; onPress: () => void }) { return <TouchableOpacity onPress={onPress} className="items-center px-3"><View className="h-10 w-10 items-center justify-center rounded-full bg-white/10"><Icon name={icon} size={20} color="#FFFFFF" /></View><Text className="mt-1 text-[10px] text-white/70">{label}</Text></TouchableOpacity>; }
function ResultOverlay({ code, detail }: { code: UiScanResult; detail?: string | null }) {
  const translate = useTypedT();
  const RESULT = getResult(translate); const item = RESULT[code]; return <View className="absolute inset-0 items-center justify-center bg-black/75 px-8"><View className="h-20 w-20 items-center justify-center rounded-full" style={{ backgroundColor: item.color }}><Icon name={item.icon} size={44} color="#FFFFFF" /></View><Text className="mt-5 text-center text-xl font-extrabold text-white">{item.title}</Text>{detail ? <Text className="mt-2 text-center text-sm text-white/80">{detail}</Text> : null}{code === 'NETWORK_ERROR' || code === 'SERVER_ERROR' ? <Text className="mt-2 text-center text-sm text-white/70">{translate('partner.ticketNotValidatedTryAgainLater')}</Text> : null}{code === 'ACCESS_DENIED' || code === 'STAFF_FORBIDDEN' ? <Text className="mt-2 text-center text-sm text-white/70">{translate('partner.askTheOrganizerToAddYouTo')}</Text> : null}{code === 'ALREADY_USED' ? <Text className="mt-2 text-center text-sm text-white/70">{translate('partner.thisTicketWasAlreadyUsedForEntry')}</Text> : null}</View>; }
