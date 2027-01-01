import { useTypedT } from '@/features/language/useT';
import { AppErrorScreen } from '@/components/ui/AppErrorScreen';

export default function NotFoundScreen() {
  const translate = useTypedT();
  return (
    <AppErrorScreen
      title={translate('ui.pageNotFound')}
      message={translate('ui.thisPageDoesntExistOrHasMoved')}
      showContinue
    />
  );
}
