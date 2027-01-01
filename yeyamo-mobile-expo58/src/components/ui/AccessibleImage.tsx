import { Image as ExpoImage, ImageSource } from 'expo-image';
import { View, Text } from 'react-native';
import { useState } from 'react';
import { useThemeStore } from '@/features/theme/theme.store';
import { useTypedT as useT } from '@/features/language/useT';

interface AccessibleImageProps {
  source: ImageSource;
  alt: string;
  className?: string;
  contentFit?: 'cover' | 'contain' | 'fill' | 'none' | 'scale-down';
  priority?: 'low' | 'normal' | 'high';
  onLoad?: () => void;
  onError?: () => void;
}

/**
 * Image accessible avec alt text et fallback
 */
export function AccessibleImage({
  source,
  alt,
  className = '',
  contentFit = 'cover',
  priority = 'normal',
  onLoad,
  onError,
}: AccessibleImageProps) {
  const t = useT();
  const colors = useThemeStore((state) => state.colors);
  const [hasError, setHasError] = useState(false);

  const handleLoad = () => {
    onLoad?.();
  };

  const handleError = () => {
    setHasError(true);
    onError?.();
  };

  if (hasError) {
    return (
      <View
        className={`items-center justify-center ${className}`}
        style={{ backgroundColor: colors.elevated }}
        accessible={true}
        accessibilityLabel={t('ui.imageUnavailableWith', { alt })}
        accessibilityRole="image"
      >
        <Text className="px-4 text-center text-sm" style={{ color: colors.textSecondary }}>
          {t('ui.imageUnavailable')}
        </Text>
      </View>
    );
  }

  return (
    <ExpoImage
      source={source}
      contentFit={contentFit}
      priority={priority}
      className={className}
      onLoad={handleLoad}
      onError={handleError}
      accessible={true}
      accessibilityLabel={alt}
      accessibilityRole="image"
      accessibilityIgnoresInvertColors={true}
    />
  );
}
