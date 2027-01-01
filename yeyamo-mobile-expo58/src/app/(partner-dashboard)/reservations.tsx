import { useTypedT } from '@/features/language/useT';
import { useMemo, useState } from 'react';
import { FilterChips, PartnerPage } from '@/components/partner-dashboard/PartnerPage';
import { ReservationCard } from '@/components/partner-dashboard/ReservationCard';
import { reservations } from '@/features/partner-dashboard/mockData';
import { useAuthStore } from '@/features/auth/auth.store';

const FILTERS = ['partner.filters.all3', 'partner.filters.confirmed', 'partner.filters.pending', 'partner.filters.cancelled'] as const;
export default function ReservationsScreen() {
  const translate = useTypedT();
  const [filter, setFilter] = useState<string>(FILTERS[0]);
  const isDemo = useAuthStore((state) => state.sessionMode === 'demo-partner');
  const data = useMemo(() => {
    if (filter === 'partner.filters.confirmed') return reservations.filter((item) => item.status === 'confirmed');
    if (filter === 'partner.filters.pending') return reservations.filter((item) => item.status === 'pending');
    if (filter === 'partner.filters.cancelled') return reservations.filter((item) => item.status === 'cancelled');
    return reservations;
  }, [filter]);
  return (
    <PartnerPage title={translate('partner.myBookings')} subtitle={translate('partner.trackIncomingBookingsAndRequests')}>
      <FilterChips values={FILTERS} selected={filter} onSelect={setFilter} />
      {(isDemo ? data : []).map((item) => <ReservationCard key={item.id} reservation={item} />)}
    </PartnerPage>
  );
}
