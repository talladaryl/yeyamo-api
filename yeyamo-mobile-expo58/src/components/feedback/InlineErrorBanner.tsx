import { useTypedT } from '@/features/language/useT';
import { useEffect } from 'react';
import { Keyboard, Text, TouchableOpacity, View } from 'react-native';
import { Icon } from '@/components/ui/Icon';

export interface InlineErrorBannerProps {
  message: string | null;
  onDismiss?: () => void;
  onRetry?: () => void;
  /**
   * Ferme le clavier a l'apparition du message. Vrai par defaut, pour les
   * ecrans de creation ou le clavier couvre le haut du formulaire.
   *
   * Les feuilles passent `false` : leur champ de saisie est juste au-dessus du
   * clavier, le message s'affiche dans la feuille, et fermer le clavier ferait
   * redescendre la feuille et perdrait la frappe en cours.
   */
  dismissKeyboardOnShow?: boolean;
}

const BACKGROUND = '#FEE2E2';
const FOREGROUND = '#991B1B';

/**
 * Error banner for the creation screens.
 *
 * <p>Rendered by the screen **outside** its ScrollView, directly under the
 * header, so it cannot be scrolled out of sight or hidden under the keyboard —
 * which is how the picker error on the publication screen ended up invisible
 * and left the user with a failure and no text (RAPPORT_14 S7).</p>
 *
 * <p>Dismisses the keyboard as soon as a message appears, because on a short
 * iPhone screen the keyboard covers the top of the form once the caption field
 * has focus.</p>
 */
export function InlineErrorBanner({
  message,
  onDismiss,
  onRetry,
  dismissKeyboardOnShow = true,
}: InlineErrorBannerProps) {
  const translate = useTypedT();
  useEffect(() => {
    if (message && dismissKeyboardOnShow) Keyboard.dismiss();
  }, [dismissKeyboardOnShow, message]);

  if (!message) return null;

  return (
    <View
      className="mx-4 mt-3 flex-row items-start rounded-xl px-3 py-3"
      style={{ backgroundColor: BACKGROUND }}
      accessibilityRole="alert"
      accessibilityLiveRegion="polite"
    >
      <View className="pt-0.5">
        <Icon library="feather" name="alert-circle" size={18} color={FOREGROUND} />
      </View>

      <View className="ml-2 flex-1">
        <Text className="text-sm leading-5" style={{ color: FOREGROUND }}>{message}</Text>
        {onRetry ? (
          <TouchableOpacity
            onPress={onRetry}
            className="mt-2 min-h-9 self-start justify-center rounded-xl px-3 py-2"
            style={{ backgroundColor: FOREGROUND }}
            activeOpacity={0.8}
            accessibilityRole="button"
            accessibilityLabel={translate('common.retry')}
          >
            <Text className="text-xs font-bold text-white">{translate('common.retry')}</Text>
          </TouchableOpacity>
        ) : null}
      </View>

      {onDismiss ? (
        <TouchableOpacity
          onPress={onDismiss}
          className="-mr-1 -mt-1 h-9 w-9 items-center justify-center"
          activeOpacity={0.7}
          accessibilityRole="button"
          accessibilityLabel={translate('feedback.dismissErrorMessage')}
        >
          <Icon library="feather" name="x" size={18} color={FOREGROUND} />
        </TouchableOpacity>
      ) : null}
    </View>
  );
}
