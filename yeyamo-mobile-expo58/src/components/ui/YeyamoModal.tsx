import { useTypedT } from '@/features/language/useT';
import type { ReactNode } from 'react';
import { KeyboardAvoidingView, Modal, Platform, Pressable, ScrollView, Text, TouchableOpacity, useWindowDimensions, View } from 'react-native';
import { SafeAreaView, useSafeAreaInsets } from 'react-native-safe-area-context';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';

type YeyamoModalProps = {
  visible: boolean;
  onClose: () => void;
  title: string;
  children: ReactNode;
};

/** Au-dela, le contenu defile au lieu de deborder. */
const MAX_HEIGHT_RATIO = 0.9;

/**
 * Shared keyboard-safe sheet foundation for selectors and simple dialogs.
 *
 * <p>La feuille prend la hauteur de son contenu et le fait defiler elle-meme :
 * ne pas y placer de `ScrollView` vertical. La limite est en pixels car un
 * pourcentage se calculerait sur le contenu, pas sur l'ecran.</p>
 */
export function YeyamoModal({ visible, onClose, title, children }: YeyamoModalProps) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  const insets = useSafeAreaInsets();
  const { height: windowHeight } = useWindowDimensions();
  return (
    <Modal visible={visible} transparent animationType="slide" onRequestClose={onClose} statusBarTranslucent>
      <View className="flex-1">
        <Pressable className="absolute inset-0" style={{ backgroundColor: colors.overlay }} onPress={onClose} accessibilityLabel={translate('common.close')} />
        <KeyboardAvoidingView className="flex-1 justify-end" style={{ paddingTop: insets.top }} behavior={Platform.OS === 'ios' ? 'padding' : 'height'}>
          <SafeAreaView edges={['bottom']} className="rounded-t-[28px] border-t" style={{ backgroundColor: colors.card, borderColor: colors.border, flexShrink: 1, maxHeight: windowHeight * MAX_HEIGHT_RATIO }}>
            <View className="px-4 pb-4 pt-3" style={{ flexShrink: 1 }}>
              <View className="mb-4 h-1 w-10 self-center rounded-full" style={{ backgroundColor: colors.textMuted }} />
              <View className="mb-3 flex-row items-center">
                <Text className="flex-1 text-xl font-extrabold" style={{ color: colors.text }}>{title}</Text>
                <TouchableOpacity onPress={onClose} className="h-11 w-11 items-center justify-center rounded-full" style={{ backgroundColor: colors.elevated }} accessibilityRole="button" accessibilityLabel={translate('common.close')}>
                  <Icon name="close" size={22} color={colors.text} />
                </TouchableOpacity>
              </View>
              <ScrollView alwaysBounceVertical={false} keyboardShouldPersistTaps="handled">
                {children}
              </ScrollView>
            </View>
          </SafeAreaView>
        </KeyboardAvoidingView>
      </View>
    </Modal>
  );
}
