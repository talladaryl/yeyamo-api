import { CultureListScreen } from '@/features/culture/components/CultureListScreen';
import { useT } from '@/features/language/useT';
export default function CulturalStoriesScreen() { const t = useT(); return <CultureListScreen title={t('explore.lists.storiesTitle')} type="STORY" />; }
