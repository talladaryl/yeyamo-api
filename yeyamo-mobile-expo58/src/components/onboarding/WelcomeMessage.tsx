import { useEffect, useState } from 'react';
import { Modal, Text, View } from 'react-native';
import { Icon } from '@/components/ui/Icon';
import { Button } from '@/components/ui/Button';
import { useThemeStore } from '@/features/theme/theme.store';
import { useT } from '@/features/language/useT';
import { firstNameOf, hasSeenWelcome, markWelcomeSeen } from '@/features/onboarding/welcome.storage';

/**
 * Le message d'accueil, une fois par personne et par appareil (C1 S5).
 *
 * <p>Monte dans le fil, pas dans la navigation : la personne arrive la apres
 * l'inscription, et c'est le premier ecran ou elle a quelque chose a regarder.
 * Tant que le magasin n'a pas repondu, rien n'est affiche -- un message qui
 * apparait puis disparait est pire que pas de message.</p>
 *
 * <p>Le drapeau est pose a la fermeture, et seulement a ce moment : une
 * application fermee avant « Commencer » laisse le message pour la prochaine
 * ouverture.</p>
 */
export function WelcomeMessage({ userId, displayName, onDone }: {
  userId: string;
  displayName: string | null | undefined;
  /**
   * Appele des que le message ne bloque plus : parce qu'il vient d'etre ferme,
   * ou parce qu'il avait deja ete vu. C2 G1 s'en sert pour enchainer le guide
   * APRES la bienvenue, sans jamais les superposer.
   */
  onDone?: () => void;
}) {
  const t = useT();
  const colors = useThemeStore((state) => state.colors);
  const [visible, setVisible] = useState(false);

  useEffect(() => {
    let cancelled = false;
    void (async () => {
      const seen = await hasSeenWelcome(userId);
      if (cancelled) return;
      if (seen) onDone?.();
      else setVisible(true);
    })();
    return () => { cancelled = true; };
  }, [onDone, userId]);

  if (!visible) return null;

  const firstName = firstNameOf(displayName);
  const title = firstName
    ? t('onboarding.welcomeTitleNamed').replace('{name}', firstName)
    : t('onboarding.welcomeTitle');

  const dismiss = () => {
    setVisible(false);
    void markWelcomeSeen(userId);
    onDone?.();
  };

  return (
    <Modal visible transparent animationType="fade" onRequestClose={dismiss} statusBarTranslucent>
      <View className="flex-1 items-center justify-center px-6" style={{ backgroundColor: colors.overlay }}>
        <View
          className="w-full items-center px-6 py-7"
          style={{ borderRadius: 20, backgroundColor: colors.card, borderWidth: 1, borderColor: colors.border }}
        >
          <View
            className="items-center justify-center"
            style={{ width: 56, height: 56, borderRadius: 16, backgroundColor: colors.accentSoft }}
          >
            <Icon library="feather" name="compass" size={26} color={colors.primary} />
          </View>
          <Text
            accessibilityRole="header"
            className="mt-5 text-center text-xl font-extrabold"
            style={{ color: colors.text }}
          >
            {title}
          </Text>
          <Text className="mt-3 text-center text-sm leading-6" style={{ color: colors.textSecondary }}>
            {t('onboarding.welcomeBody')}
          </Text>
          <View className="mt-6 w-full">
            <Button label={t('onboarding.welcomeAction')} onPress={dismiss} />
          </View>
        </View>
      </View>
    </Modal>
  );
}
