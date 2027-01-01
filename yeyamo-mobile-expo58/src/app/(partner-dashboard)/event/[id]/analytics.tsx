import { useTypedT } from '@/features/language/useT';
import { useLocalSearchParams } from 'expo-router';
import { TicketingPageState } from '@/components/partner-dashboard/ticketing/TicketingPageState';
import { useEventTicketing } from '@/features/ticketing/useTicketing';

export default function EventAnalyticsScreen() {
  const translate = useTypedT();
  const { id = '' } = useLocalSearchParams<{ id: string }>();
  const { data } = useEventTicketing(id);
  return <TicketingPageState title={translate('partner.ticketAnalytics')} eventName={data?.eventName ?? translate('create.event')} icon="stats-chart-outline" description={translate('partner.trackSalesRevenueAndCheckInRates')} />;
}
