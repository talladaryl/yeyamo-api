import { useT } from '@/features/language/useT';
import { CultureListScreen } from '@/features/culture/components/CultureListScreen';
export default function TraditionsScreen() {
  const t = useT();
  return <CultureListScreen title={t('explore.traditions')} type="TRADITION" />;
}
