import { useTypedT } from '@/features/language/useT';
import { useState } from 'react';
import { Alert, Linking, Text, TouchableOpacity, View } from 'react-native';
import { Image } from 'expo-image';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import {
  expectedSides,
  type DocumentSide,
  type IdentityDocumentKind,
  type KycRequirements,
  type PartnerDocument,
} from '@/features/partner-dashboard/partner-documents.api';
import { captureIdentityPhoto, type PhotoSource } from '@/features/partner-dashboard/identity-photo';
import { documentFor, useUploadIdentityPhoto } from '@/features/partner-dashboard/usePartnerDossier';

/** Rapport largeur/hauteur des deux pièces, pour que l'aperçu ait la forme du document. */
const PREVIEW_RATIO: Record<IdentityDocumentKind, number> = {
  NATIONAL_ID_CARD: 1.586,
  PASSPORT: 1.42,
};

function getKindChoices(translate: ReturnType<typeof useTypedT>): readonly {
  value: IdentityDocumentKind;
  label: string;
  subtitle: string;
  icon: string;
  guidance: string;
}[] {
  return [
  {
    value: 'NATIONAL_ID_CARD',
    label: translate('partner.nationalIdCard'),
    subtitle: translate('partner.frontAndBack'),
    icon: 'credit-card',
    guidance: translate('partner.layTheCardFlatInGoodLight'),
  },
  {
    value: 'PASSPORT',
    label: translate('partner.passport'),
    subtitle: translate('partner.identityPage'),
    icon: 'book',
    guidance: translate('partner.openYourPassportToThePhotoPage'),
  },
];
}

function getSideLabel(translate: ReturnType<typeof useTypedT>): Record<IdentityDocumentKind, Record<DocumentSide, string>> {
  return {
  NATIONAL_ID_CARD: { FRONT: translate('partner.frontOfId'), BACK: translate('partner.backOfId') },
  PASSPORT: { FRONT: translate('partner.identityPage'), BACK: translate('partner.backOfId') },
};
}

type Props = {
  documents: PartnerDocument[] | undefined;
  requirements: KycRequirements | undefined;
  selectedKind: IdentityDocumentKind | null;
  onSelectKind: (kind: IdentityDocumentKind) => void;
  /** Face signalée comme manquante par le serveur au moment de l'envoi. */
  highlighted?: DocumentSide | null;
  disabled?: boolean;
};

export function IdentityDocumentStep({
  documents, requirements, selectedKind, onSelectKind, highlighted, disabled = false,
}: Props) {
  const translate = useTypedT();
  const KIND_CHOICES = getKindChoices(translate);
  const SIDE_LABEL = getSideLabel(translate);
  const colors = useThemeStore((state) => state.colors);
  const uploaded = documents?.filter((item) => item.type === 'OWNER_IDENTITY') ?? [];

  const choose = (kind: IdentityDocumentKind) => {
    if (kind === selectedKind) return;
    const hasOtherPhotos = uploaded.some((item) => item.identityKind && item.identityKind !== kind);
    if (!hasOtherPhotos) {
      onSelectKind(kind);
      return;
    }
    Alert.alert(
      translate('partner.changeId'),
      translate('partner.photosUploadedForThePreviousIdWill'),
      [
        { text: translate('common.cancel'), style: 'cancel' },
        { text: translate('location.change'), style: 'destructive', onPress: () => onSelectKind(kind) },
      ],
    );
  };

  const choice = KIND_CHOICES.find((item) => item.value === selectedKind);
  const sides = selectedKind ? expectedSides(requirements, selectedKind) : [];

  return (
    <View className="gap-5">
      <Text className="text-lg font-bold" style={{ color: colors.text }}>{translate('partner.yourId')}</Text>

      {/*
        C1 S4. Demander une pièce d'identité sans dire pourquoi est le moment où un
        partenaire abandonne son dossier. Le texte dit l'usage et la limite de
        l'usage, avant les boutons d'appareil photo, et n'avance rien que le
        serveur ne garantisse : la pièce n'est servie qu'à la vérification.
      */}
      <View
        className="flex-row items-start p-4"
        style={{ borderRadius: 12, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
      >
        <Icon library="feather" name="lock" size={18} color={colors.textSecondary} />
        <Text className="ml-3 flex-1 text-xs leading-5" style={{ color: colors.textSecondary }}>
          {translate('partner.yourIdIsOnlyUsedToVerify')}
        </Text>
      </View>

      <View className="flex-row gap-3">
        {KIND_CHOICES.map((item) => {
          const selected = selectedKind === item.value;
          return (
            <TouchableOpacity
              key={item.value}
              onPress={() => choose(item.value)}
              disabled={disabled}
              accessibilityRole="radio"
              accessibilityState={{ selected, disabled }}
              accessibilityLabel={`${item.label}, ${item.subtitle}`}
              className="flex-1 items-start p-4"
              style={{
                borderRadius: 12,
                backgroundColor: selected ? colors.accentSoft : colors.card,
                borderColor: selected ? colors.primary : colors.border,
                borderWidth: selected ? 2 : 1,
                opacity: disabled ? 0.6 : 1,
              }}
            >
              <View className="w-full flex-row items-start justify-between">
                <Icon library="feather" name={item.icon} size={22} color={selected ? colors.primary : colors.textSecondary} />
                {selected ? <Icon library="feather" name="check" size={18} color={colors.primary} /> : null}
              </View>
              <Text className="mt-3 text-sm font-bold" style={{ color: selected ? colors.primary : colors.text }}>{item.label}</Text>
              <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>{item.subtitle}</Text>
            </TouchableOpacity>
          );
        })}
      </View>

      {choice ? (
        <Text className="text-sm" style={{ color: colors.textSecondary }}>{choice.guidance}</Text>
      ) : (
        <Text className="text-sm" style={{ color: colors.textSecondary }}>{translate('partner.chooseAnIdTypeToContinue')}</Text>
      )}

      {selectedKind && choice ? sides.map((side) => (
        <FaceCard
          key={side}
          kind={selectedKind}
          side={side}
          label={SIDE_LABEL[selectedKind][side]}
          existing={documentFor(documents, selectedKind, side)}
          highlighted={highlighted === side}
          disabled={disabled}
        />
      )) : null}
    </View>
  );
}

type FaceProps = {
  kind: IdentityDocumentKind;
  side: DocumentSide;
  label: string;
  existing: PartnerDocument | undefined;
  highlighted: boolean;
  disabled: boolean;
};

function FaceCard({ kind, side, label, existing, highlighted, disabled }: FaceProps) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const upload = useUploadIdentityPhoto();
  const [preview, setPreview] = useState<string | null>(null);
  const [progress, setProgress] = useState(0);
  const [failure, setFailure] = useState<string | null>(null);

  const sent = Boolean(existing) && !upload.isPending;

  const start = async (source: PhotoSource) => {
    setFailure(null);
    const photo = await captureIdentityPhoto(source);
    if (photo.outcome === 'cancelled') return;
    if (photo.outcome === 'permission-denied') {
      Alert.alert(
        source === 'camera' ? translate('partner.cameraBlocked') : translate('partner.galleryBlocked'),
        source === 'camera'
          ? translate('partner.yeyamoNeedsCameraAccessToPhotographYour')
          : translate('partner.yeyamoNeedsGalleryAccessToSelectYour'),
        [
          { text: translate('events.later'), style: 'cancel' },
          { text: translate('explore.lists.openSettings'), onPress: () => void Linking.openSettings() },
        ],
      );
      return;
    }
    if (photo.outcome === 'failed') {
      setFailure(translate('partner.couldntProcessThePhotoTakeAnotherOne'));
      return;
    }
    setPreview(photo.uri);
    setProgress(0);
    try {
      // L'envoi part dès maintenant : le dossier se reprend si l'application se ferme.
      await upload.mutateAsync({ photo, identityKind: kind, side, onProgress: setProgress });
    } catch {
      setFailure(translate('partner.uploadFailedTakeThePhotoAgain'));
      setPreview(null);
    }
  };

  const ratio = PREVIEW_RATIO[kind];
  const borderColor = highlighted ? colors.danger : sent ? colors.primary : colors.border;

  return (
    <View
      className="p-4"
      style={{ borderRadius: 12, backgroundColor: colors.card, borderColor, borderWidth: highlighted ? 2 : 1 }}
    >
      <View className="flex-row items-center justify-between">
        <Text className="text-sm font-bold" style={{ color: colors.text }}>{label}</Text>
        {sent ? (
          <View className="flex-row items-center">
            <Icon library="feather" name="check" size={16} color={colors.primary} />
            <Text className="ml-1 text-xs font-semibold" style={{ color: colors.primary }}>{translate('feed.sent')}</Text>
          </View>
        ) : null}
      </View>

      {preview || sent ? (
        <View className="mt-3 overflow-hidden" style={{ borderRadius: 12, aspectRatio: ratio, backgroundColor: colors.elevated }}>
          {preview ? <Image source={{ uri: preview }} contentFit="cover" style={{ width: '100%', height: '100%' }} /> : (
            <View className="flex-1 items-center justify-center">
              <Icon library="feather" name="check" size={28} color={colors.primary} />
              <Text className="mt-2 text-xs" style={{ color: colors.textSecondary }}>{translate('partner.photoSaved')}</Text>
            </View>
          )}
        </View>
      ) : null}

      {upload.isPending ? (
        <View className="mt-3">
          <Text className="text-xs" style={{ color: colors.textSecondary }}>{translate('partner.sending')} {Math.round(progress * 100)} %</Text>
          <View className="mt-2 h-1.5 overflow-hidden rounded-full" style={{ backgroundColor: colors.elevated }}>
            <View style={{ width: `${Math.round(progress * 100)}%`, height: '100%', backgroundColor: colors.primary }} />
          </View>
        </View>
      ) : null}

      {failure ? <Text className="mt-3 text-xs" style={{ color: colors.danger }}>{failure}</Text> : null}

      <View className="mt-4 flex-row gap-3">
        <FaceAction
          icon="camera"
          label={sent ? translate('partner.resume') : translate('places.takePhoto')}
          onPress={() => void start('camera')}
          disabled={disabled || upload.isPending}
        />
        <FaceAction
          icon="image"
          label={translate('create.chooseFromGallery')}
          onPress={() => void start('library')}
          disabled={disabled || upload.isPending}
        />
      </View>
    </View>
  );
}

function FaceAction({ icon, label, onPress, disabled }: { icon: string; label: string; onPress: () => void; disabled: boolean }) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <TouchableOpacity
      onPress={onPress}
      disabled={disabled}
      accessibilityRole="button"
      accessibilityLabel={label}
      className="flex-1 flex-row items-center justify-center px-3"
      style={{
        minHeight: 44,
        borderRadius: 12,
        borderWidth: 1,
        borderColor: colors.border,
        backgroundColor: colors.surface,
        opacity: disabled ? 0.5 : 1,
      }}
    >
      <Icon library="feather" name={icon} size={16} color={colors.text} />
      <Text className="ml-2 text-xs font-semibold" style={{ color: colors.text }}>{label}</Text>
    </TouchableOpacity>
  );
}
