import { useTypedT } from '@/features/language/useT';
import { useLocalSearchParams } from 'expo-router';
import { TicketingPageState } from '@/components/partner-dashboard/ticketing/TicketingPageState';
import { useEventTicketing } from '@/features/ticketing/useTicketing';

export default function TicketOrdersScreen() {
  const translate = useTypedT();
  const { id = '' } = useLocalSearchParams<{ id: string }>();
  const { data } = useEventTicketing(id);
  return <TicketingPageState title={translate('partner.orders')} eventName={data?.eventName ?? translate('create.event')} icon="receipt-outline" description={translate('partner.viewCombinedOrdersAndPaymentStatus')} />;
}
