import { TouchableOpacity, Text, View } from 'react-native';
import { Icon } from './Icon';
import { useThemeStore } from '@/features/theme/theme.store';

type ActionButtonProps = {
  icon: string;
  iconLibrary?: 'ionicons' | 'material' | 'material-community' | 'feather';
  label?: string;
  onPress?: () => void;
  size?: 'small' | 'medium' | 'large';
  variant?: 'default' | 'filled';
};

const sizeMap = {
  small: { container: 32, icon: 18, text: 'text-xs' },
  medium: { container: 40, icon: 22, text: 'text-sm' },
  large: { container: 48, icon: 26, text: 'text-base' },
};

export function ActionButton({
  icon,
  iconLibrary = 'ionicons',
  label,
  onPress,
  size = 'medium',
  variant = 'default',
}: ActionButtonProps) {
  const colors = useThemeStore((state) => state.colors);
  const config = sizeMap[size];
  // H2 3.1 : le fond plein vient du theme, et non d'un gris de l'ancienne palette.
  const background = variant === 'filled' ? colors.elevated : 'transparent';

  return (
    <TouchableOpacity
      onPress={onPress}
      className="items-center gap-1"
      activeOpacity={0.7}
    >
      <View
        className="rounded-full items-center justify-center"
        style={{ backgroundColor: background, width: config.container, height: config.container }}
      >
        {/* H2 3.1. Ce bouton se pose sur un media sombre : son contenu reste
            blanc dans les deux themes, par le jeton qui le nomme. */}
        <Icon library={iconLibrary} name={icon} size={config.icon} color={colors.onPrimary} />
      </View>
      {label && (
        <Text className={`${config.text} font-medium`} style={{ color: colors.onPrimary }}>{label}</Text>
      )}
    </TouchableOpacity>
  );
}
