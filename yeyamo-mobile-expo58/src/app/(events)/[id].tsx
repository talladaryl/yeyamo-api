import { ActivityIndicator, Alert, Modal, View, Text, ScrollView, TouchableOpacity, Dimensions, Linking, Share } from 'react-native';
import { useMemo, useState } from 'react';
import { useLocalSearchParams, useRouter, Stack, useIsFocused, type Href } from 'expo-router';
import { VideoPlayBadge } from '@/components/media/VideoPlayBadge';
import { MediaCarousel, type CarouselMediaItem } from '@/components/media/MediaCarousel';
import { useMediaAttachment } from '@/features/media/media.hooks';
import { ticketingNotice } from '@/features/ticketing/ticketing-notice';
import { mediaContentUrl, mediaThumbnailUrl } from '@/services/api/contracts';
import { PostActionButton } from '@/components/ui/PostActionButton';
import { Image } from 'expo-image';
import { Feather, Ionicons } from '@expo/vector-icons';
import { Icon } from '@/components/ui/Icon';
import { useThemeStore } from '@/features/theme/theme.store';
import { useEventDetail, useEventRegistration, useUpcomingEvents } from '@/features/events/useEvents';
import { useCreateTicketOrder, useEventTickets, ticketingKeys } from '@/features/ticketing/useTicketing';
import { useQueryClient } from '@tanstack/react-query';
import { TicketSelectionSheet } from '@/components/tickets/TicketSelectionSheet';
import { usePlaceDetail } from '@/features/places/usePlaces';
import { usePublicPartner } from '@/features/partner-events/public-partner';
import { NativeMap, NativeMarker, PROVIDER_GOOGLE } from '@/components/maps/NativeMap';
import { routeScreenHref } from '@/features/maps/directions';
import { useInteractionStatus, useToggleInteraction } from '@/features/interactions/generic-interactions.hooks';
import { useOutingGroup, useResolveOutingGroup } from '@/features/chat/useChat';
import { decidePrimaryAction, isActivityClosed, resolveActivityKind } from '@/features/events/activity-action';
import { formatDoualaDay, formatPrice } from '@/features/partner-shared/douala-time';
import { reviewsApi, usePublicReviews } from '@/features/reviews/reviews.api';
import { CreateVerifiedReviewSheet } from '@/components/reviews/CreateVerifiedReviewSheet';
import { ErrorState, LoadingState } from '@/components/ui/ViewStates';
import { isServiceUnavailable } from '@/services/api/errors';
import { PersonRow } from '@/components/profile/PersonRow';
import { useContentAuthorIdentity, useCurrentViewerContentIdentity } from '@/features/social/useSocial';
import { useAuthStore } from '@/features/auth/auth.store';

const { width } = Dimensions.get('window');

/**
 * Le maximum de billets par personne et par evenement (T2-C 3, etape 2).
 *
 * <p>Le serveur fait foi : `ticket_sale_configurations.max_tickets_per_buyer`,
 * qui vaut 10 pour l'evenement de production, et un plafond de 10 billets
 * GRATUITS par compte et par evenement dans `OrderService`. Les deux valent 10 ;
 * l'ecran affiche cette valeur et borne son selecteur, le serveur refuse en 409
 * `TICKET_MAX_PER_BUYER` si elle est depassee malgre tout.</p>
 */
const TICKETS_PER_PERSON = 10;

export default function EventDetailScreen() {
  /**
   * T2-D 4.3. La hauteur visible borne le cadre d'une vidéo de couverture
   * (75 %, règle R-a3), et le focus décide si elle a le droit de jouer :
   * c'est la même garde que le fil, le contrôleur unique de CP 1.
   */
  const coverActive = useIsFocused();

  const { id } = useLocalSearchParams<{ id: string }>();
  const router = useRouter();
  const colors = useThemeStore((state) => state.colors);
  const eventQuery = useEventDetail(id);
  const event = eventQuery.data;
  const { data: eventPlace } = usePlaceDetail(event?.place_id ?? '');
  // L'organisateur, quand l'evenement est celui d'un partenaire. Une page lisible
  // sans ce nom vaut mieux qu'une page en erreur : la requete ne reessaie pas.
  const organisingPartner = usePublicPartner(
    event?.organizer_type === 'PARTNER' ? event?.partner_id : null);
  /*
   * C6c X1. L'organisateur d'une sortie : la page ne montrait PERSONNE, alors
   * que `EventResponse.ownerUserId` était reçu. Le nom et la photo viennent du
   * même lot d'identités que le fil ; une résolution en échec laisse la ligne
   * sans action plutôt que de faire disparaître l'organisateur.
   */
  const viewerUserId = useAuthStore((state) => state.user?.id ?? null);
  const { data: viewerIdentity } = useCurrentViewerContentIdentity();
  const organiser = useContentAuthorIdentity(event?.organizer_auth_user_id);
  const isLoading = eventQuery.isLoading;
  const { data: upcomingEvents = [] } = useUpcomingEvents();
  // T2-C 2.2 : la MEME requete sert les mesures et la decision du bouton. L'etat
  // de chargement et l'echec sont desormais lus, pour ne rien promettre tant que
  // la billetterie est inconnue.
  const ticketingQuery = useEventTickets(String(id));
  const ticketing = ticketingQuery.data;
  /*
   * H2 1.2. Les quatre etats de la billetterie, decides par le serveur.
   *
   * La page ne montrait son bloc « Billets disponibles » que si un billet etait
   * vendable : pour le concert du 29 decembre, dont la vente etait fermee depuis
   * le 23 avec cinq cents places libres, elle ne disait rien du tout.
   */
  const ticketNotice = ticketingNotice(ticketing);
  const [selectionOpen, setSelectionOpen] = useState(false);
  /** Le nombre de billets qui viennent d'etre obtenus, ou 0 : pilote la modale. */
  const [obtainedCount, setObtainedCount] = useState(0);
  const createTicketOrder = useCreateTicketOrder(String(id));
  const queryClient = useQueryClient();
  const favorite = useInteractionStatus('EVENT', id);
  const toggleFavorite = useToggleInteraction('EVENT', id);
  const verifiedReviews = usePublicReviews('EVENT', id);
  const registration = useEventRegistration(event?.id ?? id);
  /**
   * Sortie ou événement, et le bouton qui en découle (T2-C 2.2).
   *
   * <p>La décision vit dans `decidePrimaryAction`, pas ici : l'écran ne fait que
   * l'afficher. La billetterie n'est interrogée que pour un événement.</p>
   */
  const activityKind = resolveActivityKind({
    activityKind: event?.activity_kind ?? null,
    organizerType: event?.organizer_type ?? null,
  });
  const activityInput = {
    activityKind,
    organizerType: event?.organizer_type ?? null,
    isParticipating: event?.is_participating ?? false,
    ticketTypes: ticketing?.tickets ?? null,
    ticketsLoading: ticketingQuery.isLoading,
    ticketsError: ticketingQuery.isError,
    closed: event?.closed ?? null,
    closedAt: event?.closed_at ?? null,
    endsAt: event?.end_date ?? null,
  };
  const primaryAction = decidePrimaryAction(activityInput);
  const closed = isActivityClosed(activityInput);
  /**
   * « Sortie terminee depuis le 11 decembre » (T2-C 5.3).
   *
   * <p>La date de fin, ecrite a l'heure de Douala : le serveur ne connait que des
   * instants UTC, et une activite finie a 15:17 UTC s'est finie a 16:17 a Douala
   * -- le meme jour ici, mais pas toujours. `closedAt` est la date de FIN rendue
   * par le serveur ; a defaut, `end_date`.</p>
   */
  const closedSince = closed
    ? `${activityKind === 'OUTING' ? 'Sortie terminée' : 'Événement fermé'} depuis le ${formatDoualaDay(event?.closed_at ?? event?.end_date)}`
    : null;
  /*
   * T2-C, decision de Daryl : un EVENEMENT n'a PAS de groupe de discussion en V1.
   *
   * Le groupe deja cree pour l'evenement de partenaire du test 2 n'est pas
   * supprime -- il reste dans la messagerie de ses trois membres, joignable par
   * la route normale des conversations. Ce qui disparait ici est le chemin par
   * lequel un evenement se comportait comme une sortie : la requete n'est plus
   * emise pour un evenement, et le serveur rend 404 sur cette route s'il l'etait
   * quand meme.
   */
  const outingGroup = useOutingGroup(event?.id ?? id, activityKind === 'OUTING' && Boolean(event?.is_participating));

  /**
   * Ouvre la billetterie de l'evenement (T2-C 2.2).
   *
   * <p>La feuille de selection des categories est livree par la phase 3 ; d'ici
   * la, le bouton mene a l'ecran de paiement existant avec la premiere categorie
   * disponible, ce qui est deja ce que faisait le bouton par type de billet. Il
   * n'invente rien : sans categorie disponible le bouton est desactive, donc ce
   * chemin n'est pas atteignable.</p>
   */
  const openTicketing = () => setSelectionOpen(true);

  /**
   * La confirmation : un billet gratuit est obtenu ici, sans aucun paiement.
   *
   * <p>`createTicketOrder` pose la reservation puis la commande ; le serveur
   * decremente la quantite sous verrou pessimiste et refuse si la categorie est
   * epuisee (409 `TICKETS_SOLD_OUT`), si le maximum par personne est atteint
   * (409 `TICKET_MAX_PER_BUYER`) ou si l'evenement est termine (409
   * `EVENT_CLOSED`). Un total payant passe par l'ecran de paiement existant.</p>
   */
  const confirmTicket = async ({ ticketTypeId, quantity }: { ticketTypeId: string; quantity: number }) => {
    const chosen = (ticketing?.tickets ?? []).find((type) => type.id === ticketTypeId);
    if (!chosen || event?.id == null) return;
    if (chosen.price > 0) {
      setSelectionOpen(false);
      router.push({ pathname: '/(events)/[id]/checkout' as never, params: { id: String(event.id), ticketId: ticketTypeId, quantity: String(quantity) } } as never);
      return;
    }
    try {
      await createTicketOrder.mutateAsync({ ticketTypeId, quantity });
      setSelectionOpen(false);
      setObtainedCount(quantity);
      void queryClient.invalidateQueries({ queryKey: [...ticketingKeys.all, 'mine'] });
      void ticketingQuery.refetch();
    } catch {
      // Le refus du serveur s'affiche dans la feuille, qui reste ouverte : la
      // personne peut changer de categorie ou de quantite sans tout reprendre.
    }
  };
  /**
   * Pourquoi le groupe n'est pas accessible (T2-C 1.2).
   *
   * <p>403 : le serveur dit que ce compte n'est pas membre actif de la
   * conversation. 503 : le serveur n'a pas pu repondre -- depuis T2-C, une panne
   * d'infrastructure sur cette route rend 503 et non plus 500. Tout le reste,
   * dont le 404 d'un groupe pas encore cree, garde le message de preparation.</p>
   */
  const outingGroupRefusal: 'not-member' | 'unavailable' | 'preparing' = (() => {
    if (!outingGroup.isError) return 'preparing';
    const status = (outingGroup.error as { status?: number } | null)?.status;
    if (status === 403) return 'not-member';
    if (isServiceUnavailable(outingGroup.error)) return 'unavailable';
    return 'preparing';
  })();
  const resolveOutingGroup = useResolveOutingGroup();
  const [reviewComposerOpen, setReviewComposerOpen] = useState(false);

  if (isLoading) {
    return (
      <View className="flex-1 items-center justify-center" style={{ backgroundColor: colors.background }}>
        <LoadingState label="Chargement de la sortie…" />
      </View>
    );
  }

  if (!event) {
    // Un message unique couvrait indifferemment le 403 d'une sortie sur
    // invitation, le 404 d'une sortie supprimee et une panne de service, ce qui
    // empechait l'utilisateur comme le developpeur de savoir quoi faire
    // (cf. RAPPORT_15 D3). Les trois cas sont desormais distincts ; seul le
    // dernier est reessayable.
    const error = eventQuery.error;
    const isPrivate = error?.status === 403 && error.code === 'EVENT_PRIVATE';
    const isMissing = error?.status === 404;
    const state = isPrivate
      ? {
          title: 'Sortie sur invitation',
          message: 'Seuls l’organisateur et les participants inscrits peuvent voir cette sortie.',
          retry: undefined,
        }
      : isMissing
        ? {
            title: 'Sortie introuvable',
            message: 'Cette sortie n’existe plus ou a été supprimée.',
            retry: undefined,
          }
        : {
            title: 'Sortie indisponible',
            message: 'Les informations de cette sortie n’ont pas pu être récupérées.',
            retry: () => void eventQuery.refetch(),
          };
    return <View className="flex-1" style={{ backgroundColor: colors.background }}><ErrorState title={state.title} message={state.message} retry={state.retry} /></View>;
  }

  const shareEvent = () => Share.share({ message: `${event.title}\n${new Date(event.start_date).toLocaleString('fr-FR')}` });
  const canRegister = event.status === 'PUBLISHED';
  // C6 R2. Le trajet vers la sortie, dans YeYamo. La position vient du lieu
  // quand la sortie en designe un -- c'est la source la plus sure -- et sinon du
  // point signale par l'organisateur. Aucun bouton si aucune des deux n'existe.
  const outingRouteHref = routeScreenHref({
    latitude: eventPlace?.lat ?? event.latitude ?? null,
    longitude: eventPlace?.lng ?? event.longitude ?? null,
    label: eventPlace?.name ?? event.location ?? 'Lieu de la sortie',
  });
  const locationLabel = eventPlace
    ? [eventPlace.name, eventPlace.address, eventPlace.city].filter(Boolean).join(' · ')
    : [event.location, event.address].filter(Boolean).join(' · ');
  const changeRegistration = () => {
    if (!canRegister) {
      Alert.alert('Sortie en attente', 'Cette sortie doit d’abord être publiée par la modération avant de pouvoir accepter des participants.');
      return;
    }
    registration.mutate(event.is_participating, {
      onError: (error) => Alert.alert('Participation impossible', error instanceof Error ? error.message : 'Réessayez plus tard.'),
    });
  };
  const openOutingGroup = async () => {
    if (!event || resolveOutingGroup.isPending) return;
    try {
      const group = await resolveOutingGroup.mutateAsync(event.id);
      router.push(`/(chat)/${group.id}`);
    } catch (error) {
      const status = (error as { status?: number } | null)?.status;
      Alert.alert('Groupe indisponible', status === 403
        ? 'Votre participation doit être confirmée avant l’accès au groupe.'
        : 'Le groupe de cette sortie est encore en cours de préparation. Réessayez dans un instant.');
    }
  };
  const addToCalendar = () => {
    const dates = `${event.start_date.replace(/[-:]/g, '').replace(/\.\d+Z$/, 'Z')}/${event.end_date.replace(/[-:]/g, '').replace(/\.\d+Z$/, 'Z')}`;
    const url = `https://calendar.google.com/calendar/render?action=TEMPLATE&text=${encodeURIComponent(event.title)}&dates=${encodeURIComponent(dates)}&details=${encodeURIComponent(event.description ?? '')}`;
    void Linking.openURL(url).catch(() => Alert.alert('Calendrier indisponible', "L'événement ne peut pas être ouvert dans le calendrier."));
  };

  return (
    <View className="flex-1" style={{ backgroundColor: colors.background }}>
      {/* T2-A 3.1 et 3.2. `headerShown`, `headerTransparent`, la teinte et la
          présentation sont STATIQUES, déclarées dans `src/app/_layout.tsx`.
          Cet écran les basculait de `false` (chargement) à `true` (chargé) :
          React Navigation voyait la visibilité de l'en-tête changer et
          remontait l'écran. Seul le contenu de droite reste ici, parce qu'il
          dépend de l'état de l'écran — et un changement de CONTENU ne remonte
          rien. */}
      <Stack.Screen
        options={{
          headerRight: () => (
            <View className="flex-row gap-2 mr-4">
              <TouchableOpacity 
                onPress={() => toggleFavorite.mutate(Boolean(favorite.data))}
                disabled={toggleFavorite.isPending}
                className="bg-black/50 w-10 h-10 rounded-full items-center justify-center"
                accessibilityRole="button"
                accessibilityLabel={favorite.data ? 'Retirer des favoris' : 'Ajouter aux favoris'}
              >
                <Ionicons name={favorite.data ? 'heart' : 'heart-outline'} size={22} color="#FFFFFF" />
              </TouchableOpacity>
              <TouchableOpacity onPress={() => void shareEvent()} className="bg-black/50 w-10 h-10 rounded-full items-center justify-center" accessibilityRole="button" accessibilityLabel="Partager la sortie">
                <Ionicons name="share-outline" size={22} color="#FFFFFF" />
              </TouchableOpacity>
            </View>
          ),
        }}
      />

      <ScrollView showsVerticalScrollIndicator={false}>
        {/* Hero Image with Date Badge */}
        <View className="relative">
          {/*
            T2-D 4.2 et 4.3. La couverture peut être une VIDÉO.

            `cover_image_url` est l'adresse du CONTENU : pour une vidéo, c'est le
            fichier entier, qu'un composant image ne sait pas rendre -- la page
            affichait donc un rectangle vide. La couverture passe maintenant par
            `EventCover`, qui lit le média auprès de media-service : une vidéo s'y
            lit au ratio réel avec sa miniature en affiche, une image reste une
            image.
          */}
          {event.cover_media_id || event.cover_image_url
            ? <EventCover
                mediaId={event.cover_media_id ?? null}
                mediaIds={event.media_ids ?? []}
                coverMediaType={event.cover_media_type ?? null}
                fallbackUri={event.cover_image_url}
                width={width}
                isActive={coverActive}
              /> : (
                /*
                  CORRECTION D. Le bandeau sans media reprend la hauteur fixe
                  d'avant F1, la meme que la couverture : aucune page ne saute
                  de hauteur entre un evenement sans photo et un evenement avec.
                */
                <View style={{ width, height: EVENT_COVER_HEIGHT, backgroundColor: colors.elevated }} className="items-center justify-center"><Ionicons name="calendar-outline" size={52} color={colors.textMuted} /></View>
              )}
          {/* Date Badge */}
          <View className="absolute top-4 left-4 bg-[#EF4444] rounded-2xl items-center justify-center px-3 py-2">
            <Text className="text-2xl font-bold text-white">
              {new Date(event.start_date).getDate()}
            </Text>
            <Text className="text-xs font-semibold uppercase text-white">
              {new Date(event.start_date).toLocaleDateString('fr-FR', { month: 'short' })}
            </Text>
          </View>
        </View>

        <View className="px-4">
          {/* Title */}
          <Text style={{ color: colors.text }} className=" text-2xl font-bold mt-4 mb-2">{event.title}</Text>
          
          {/* Location */}
          {eventPlace ? <TouchableOpacity onPress={() => event.place_id && router.push(`/(places)/${event.place_id}`)} className="flex-row items-center gap-2 mb-3"><Ionicons name="location-outline" size={18} color={colors.textSecondary} /><Text style={{ color: colors.textSecondary }} className=" text-sm">{[eventPlace.name, eventPlace.address, eventPlace.city].filter(Boolean).join(' · ')}</Text></TouchableOpacity> : null}
          {!eventPlace && locationLabel ? <View className="flex-row items-center gap-2 mb-3"><Ionicons name="location-outline" size={18} color={colors.textSecondary} /><Text style={{ color: colors.textSecondary }} className=" text-sm">{locationLabel}</Text></View> : null}

          {/* C6c X1. L'organisateur, photo et nom cliquables vers son profil.
              Le sien ouvre l'onglet profil ; un compte supprimé n'est pas
              cliquable du tout. */}
          {event.organizer_auth_user_id ? (
            <View className="mb-4 rounded-xl border px-3 py-3" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
              <PersonRow
                viewer={{
                  authUserId: viewerUserId == null ? null : String(viewerUserId),
                  profileId: viewerIdentity?.profileId ?? null,
                }}
                authUserId={event.organizer_auth_user_id}
                profileId={organiser.data?.profileId ?? null}
                displayName={organiser.data?.displayName ?? 'Organisateur'}
                avatarUrl={organiser.data?.avatarUrl ?? null}
                certified={organiser.data?.certified === true}
                deleted={organiser.data?.accountState === 'DELETED'}
                role="Organisateur"
              />
            </View>
          ) : null}

          {/* Un evenement de partenaire : son organisateur, son adresse et son point
              sur la carte, meme si le lieu signale attend encore sa verification. */}
          {organisingPartner.data ? <View className="mb-3 flex-row items-center gap-2">
            <Ionicons name="business-outline" size={18} color={colors.textSecondary} />
            <Text style={{ color: colors.textSecondary }} className="text-sm">
              Organise par {organisingPartner.data.name}
            </Text>
          </View> : null}
          {event.proposed_place_status === 'PENDING' ? <Text className="mb-3 text-xs" style={{ color: colors.textMuted }}>
            Ce lieu est en cours de verification par YeYamo.
          </Text> : null}
          {/* T2-D 2.1. Action secondaire : contour neutre, et le bouton partagé.
              Il faisait 48 de haut, soit la même présence que la billetterie. */}
          {outingRouteHref ? <PostActionButton
            className="mb-4"
            variant="secondary"
            label="Voir le trajet"
            accessibilityLabel="Voir le trajet vers cette sortie"
            icon="navigation"
            onPress={() => router.push(outingRouteHref)}
          /> : null}
          {!eventPlace && event.latitude != null && event.longitude != null ? <View className="mb-4 overflow-hidden" style={{ height: 160, borderRadius: 12, borderWidth: 1, borderColor: colors.border }}>
            <NativeMap
              provider={PROVIDER_GOOGLE}
              style={{ flex: 1 }}
              pointerEvents="none"
              initialRegion={{ latitude: event.latitude, longitude: event.longitude, latitudeDelta: 0.01, longitudeDelta: 0.01 }}
            >
              <NativeMarker coordinate={{ latitude: event.latitude, longitude: event.longitude }} />
            </NativeMap>
          </View> : null}

          {/* Date & Time */}
          <View className="flex-row items-center gap-2 mb-4">
            <Ionicons name="time-outline" size={18} color={colors.textSecondary} />
            <Text style={{ color: colors.text }} className=" text-sm">
              {new Date(event.start_date).toLocaleDateString('fr-FR', { 
                weekday: 'short', 
                day: 'numeric', 
                month: 'short', 
                year: 'numeric' 
              })} • {event.start_time}
            </Text>
          </View>

          {/*
            T2-C, decision de Daryl. Le compte des inscriptions ne s'affiche que
            pour une SORTIE.

            Un evenement de partenaire publie avant T2-C porte des inscriptions
            -- trois pour celui du test 2 -- qui ne donnent droit a AUCUN billet.
            Les afficher laisserait croire que la participation fonctionne. Elles
            ne sont ni supprimees ni modifiees en base ; elles ne sont simplement
            plus presentees ici. Pour un evenement, ce sont les places restantes
            PAR CATEGORIE, juste en dessous, qui font foi.
          */}
          {activityKind === 'OUTING' ? (
            <View className="flex-row items-center gap-2 mb-5">
              <Ionicons name="people-outline" size={18} color={colors.textSecondary} />
              <Text style={{ color: colors.text }} className=" text-sm">
                {event.participants_count} inscription(s) confirmée(s){event.remaining_capacity !== undefined ? ` · ${event.remaining_capacity} place(s) restante(s)` : ''}
              </Text>
            </View>
          ) : null}

          {/* Description */}
          {event.description ? <View className="mb-5">
            <Text style={{ color: colors.text }} className=" text-base leading-6">{event.description}</Text>
          </View> : null}

          {/*
            T2-C 2.2. Un seul bouton principal, decide par `decidePrimaryAction`.

            Avant : la billetterie ne s'affichait que si `event.ticket_types`
            etait non vide -- un champ que l'API reelle ne renseigne jamais, son
            unique producteur etant `mockData.ts`. Toute activite, sortie comme
            evenement, montrait donc « Participer » / « Se desinscrire », et le
            bouton de chaque type de billet portait lui aussi « Participer ».
            C'est exactement C2.
          */}
          {activityKind === 'EVENT' && ticketing && ticketing.tickets.length > 0 ? (
            <View className="mb-5">
              {ticketing.tickets.map((ticket) => (
                <View
                  key={ticket.id}
                  className="rounded-2xl border p-4 mb-3 flex-row items-center justify-between"
                  style={{ backgroundColor: colors.card, borderColor: colors.border }}
                >
                  <View className="flex-1">
                    <Text style={{ color: colors.text }} className="font-semibold text-base mb-1">{ticket.name}</Text>
                    <Text style={{ color: colors.textSecondary }} className="text-sm">
                      {ticket.price === 0 ? 'Gratuit' : `${ticket.price.toLocaleString('fr-FR')} ${ticketing.currency ?? 'FCFA'}`}
                      {ticket.available && ticket.remaining > 0 ? ` · ${ticket.remaining} place${ticket.remaining > 1 ? 's' : ''} restante${ticket.remaining > 1 ? 's' : ''}` : ' · complet'}
                    </Text>
                  </View>
                </View>
              ))}
            </View>
          ) : null}

          <View className="flex-row gap-3 mb-5">
            <TouchableOpacity
              onPress={() => { if (primaryAction.kind === 'participate' || primaryAction.kind === 'leave') void changeRegistration(); else openTicketing(); }}
              disabled={registration.isPending || !primaryAction.enabled}
              style={{ opacity: registration.isPending || !primaryAction.enabled ? 0.6 : 1 }}
              className="flex-1 bg-[#EF4444] py-3.5 rounded-xl items-center"
              accessibilityRole="button"
              accessibilityState={{ disabled: !primaryAction.enabled }}
              accessibilityLabel={primaryAction.label}
            >
              <Text className="text-base font-semibold text-white">{primaryAction.label}</Text>
            </TouchableOpacity>
            <TouchableOpacity onPress={() => void shareEvent()} className="border px-5 py-3.5 rounded-xl items-center justify-center" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
              <Ionicons name="share-social-outline" size={20} color={colors.text} />
            </TouchableOpacity>
            <TouchableOpacity onPress={addToCalendar} className="border px-5 py-3.5 rounded-xl items-center justify-center" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
              <Ionicons name="add-outline" size={24} color={colors.text} />
            </TouchableOpacity>
          </View>

          {/*
            T2-C 5.3. La raison, sous le bouton grise : « Sortie terminee depuis le
            11 decembre ». Le bouton seul ne dit pas POURQUOI il ne repond pas.
          */}
          {closedSince ? (
            <View className="mb-5 flex-row items-center rounded-xl border px-4 py-3" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
              <Icon library="feather" name="clock" size={16} color={colors.textMuted} />
              <Text className="ml-3 flex-1 text-sm" style={{ color: colors.textSecondary }}>{closedSince}</Text>
            </View>
          ) : null}

          {/*
            T2-C, decision de Daryl. La participation et le groupe n'existent que
            pour une SORTIE : sur un evenement, ni « Participer », ni
            « Se desinscrire », ni « Acceder au groupe » -- seule l'action de
            billetterie. Le bloc d'informations de la billetterie, lui, reste.
          */}
          {activityKind === 'OUTING' && event.is_participating ? <View className="mb-5">
            {outingGroup.isLoading ? <View className="flex-row items-center rounded-xl border px-4 py-3" style={{ backgroundColor: colors.card, borderColor: colors.border }}><ActivityIndicator size="small" color={colors.primary} /><Text className="ml-3 flex-1 text-sm" style={{ color: colors.textSecondary }}>Préparation de votre groupe de sortie…</Text></View> : null}
            {/* T2-C 5.3 : une fois la sortie terminee, le bouton reste VISIBLE
                mais grise et desactive -- le groupe a existe, et le dire est plus
                juste que de le faire disparaitre. Sa fermeture automatique
                releve de T2-E. */}
            {/* T2-D 2.1. Le bouton partagé. « Accéder au groupe » n'est pas
                l'action principale de cette page -- c'est la billetterie -- et il
                faisait pourtant 52 de haut sur toute la largeur. Il reste
                VISIBLE et désactivé une fois la sortie terminée (T2-C 5.3) :
                le composant atténue sans faire disparaître. */}
            {outingGroup.isSuccess ? <PostActionButton
              /* T2-D 3.0. Seul enfant de son conteneur : `my-1` lui donne les 4
                 points de marge dont le debord vertical a besoin pour rester
                 DANS le cadre du parent, faute de quoi Android perd l'appui. */
              className="my-1"
              label="Accéder au groupe"
              accessibilityLabel="Accéder au groupe de cette sortie"
              icon="users"
              trailingIcon="chevron-right"
              disabled={closed}
              isLoading={resolveOutingGroup.isPending}
              onPress={() => void openOutingGroup()}
            /> : null}
            {/*
              T2-C 1.2. Le message disait « Votre participation est confirmée. Le
              groupe sera accessible dès sa préparation terminée. » QUELLE QUE SOIT
              la cause, et proposait « Réessayer ». Un 403 veut dire que le compte
              n'est pas participant : la participation n'est donc PAS confirmée, et
              réessayer ne change rien. Les trois causes sont maintenant distinctes.
            */}
            {outingGroup.isError ? <View className="rounded-xl border px-4 py-3" style={{ backgroundColor: colors.card, borderColor: colors.border }}><Text className="text-sm" style={{ color: colors.textSecondary }}>{outingGroupRefusal === 'not-member'
              ? 'Rejoignez la sortie pour accéder au groupe.'
              : outingGroupRefusal === 'unavailable'
                ? 'Le groupe de cette sortie est momentanément indisponible.'
                : 'Votre participation est confirmée. Le groupe sera accessible dès sa préparation terminée.'}</Text>{outingGroupRefusal === 'not-member' ? null : <TouchableOpacity onPress={() => void outingGroup.refetch()} className="mt-2 min-h-10 self-start justify-center" accessibilityRole="button" accessibilityLabel="Réessayer de charger le groupe"><Text className="font-bold" style={{ color: colors.primary }}>Réessayer</Text></TouchableOpacity>}</View> : null}
          </View> : null}

          {/*
            H2 1.2. Quand aucun billet n'est vendable, le bloc disparaissait tout
            entier : la page d'un evenement avec cinq cents places libres mais une
            fenetre de vente fermee ne disait RIEN. Il dit maintenant lequel des
            quatre etats s'applique.
          */}
          {activityKind === 'EVENT' && ticketNotice.title ? (
            <View className="mb-5 rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
              <View className="flex-row items-center gap-2">
                <View className="h-10 w-10 items-center justify-center rounded-xl" style={{ backgroundColor: colors.elevated }}>
                  <Feather name={(ticketNotice.icon ?? 'info') as never} size={20} color={colors.textSecondary} />
                </View>
                <View className="flex-1">
                  <Text className="text-base font-bold" style={{ color: colors.text }}>{ticketNotice.title}</Text>
                  {ticketNotice.message ? (
                    <Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }}>{ticketNotice.message}</Text>
                  ) : null}
                </View>
              </View>
            </View>
          ) : null}

          {ticketing && ticketing.tickets.some((ticket) => ticket.available) ? (
            <View className="mb-5 rounded-2xl border p-4" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
              <View className="flex-row items-center gap-2">
                <View className="h-10 w-10 items-center justify-center rounded-xl bg-[#FEE2E2]">
                  <Ionicons name="ticket-outline" size={21} color={colors.primary} />
                </View>
                <View className="flex-1">
                  <Text className="text-base font-bold" style={{ color: colors.text }}>Billets disponibles</Text>
                  <Text className="mt-0.5 text-xs" style={{ color: colors.textSecondary }}>Achat distinct de votre participation sociale</Text>
                </View>
              </View>
              <View className="my-4 flex-row justify-between">
                <TicketingMetric label="À partir de" value={formatPrice(Math.min(...ticketing.tickets.filter((ticket) => ticket.available).map((ticket) => ticket.price)))} />
                <TicketingMetric label="Types" value={String(ticketing.tickets.filter((ticket) => ticket.available).length)} />
                <TicketingMetric label="Places restantes" value={ticketing.tickets.reduce((total, ticket) => total + (ticket.available ? ticket.remaining : 0), 0).toLocaleString('fr-FR')} />
              </View>
              {/* T2-D 2.2. L'action PRINCIPALE d'une page de détail garde sa
                  pleine largeur, mais dans la même famille visuelle que les
                  boutons compacts : même rayon, même fond plat, même texte. */}
              <PostActionButton
                label="Acheter un billet"
                icon="credit-card"
                fullWidth
                onPress={() => router.push(`/(events)/${id}/tickets` as Href)}
              />
            </View>
          ) : null}

          <View className="mb-5"><View className="mb-2 flex-row items-center justify-between"><Text className="text-lg font-bold" style={{ color: colors.text }}>Avis vérifiés</Text><TouchableOpacity onPress={() => setReviewComposerOpen(true)}><Text className="font-semibold" style={{ color: colors.primary }}>Laisser un avis</Text></TouchableOpacity></View><Text className="text-sm" style={{ color: colors.textSecondary }}>{verifiedReviews.aggregate.data?.averageRating?.toFixed(1) ?? '—'} · {verifiedReviews.aggregate.data?.count ?? 0} avis</Text>{verifiedReviews.reviews.data?.content.map((review) => <View key={review.id} className="mt-3 rounded-xl border p-3" style={{ borderColor: colors.border, backgroundColor: colors.card }}><Text className="font-semibold" style={{ color: colors.text }}>Utilisateur vérifié · {review.rating}/5</Text>{review.comment ? <Text className="mt-1 text-sm" style={{ color: colors.textSecondary }}>{review.comment}</Text> : null}<TouchableOpacity onPress={() => void reviewsApi.report(review.id).then(() => Alert.alert('Signalement envoyé', 'Cet avis a été transmis à la modération.')).catch((error) => Alert.alert('Signalement impossible', error instanceof Error ? error.message : 'Réessayez plus tard.'))} className="mt-2 self-start"><Text className="text-xs font-semibold text-[#EF4444]">Signaler</Text></TouchableOpacity></View>)}</View>

          {/* Événements similaires Section */}
          <View className="mb-5">
            <View className="flex-row items-center justify-between mb-3">
              <Text style={{ color: colors.text }} className=" text-lg font-bold">Événements similaires</Text>
              <TouchableOpacity onPress={() => router.push('/(explore)/events')}>
                <Text className="text-[#EF4444] text-sm font-semibold">Voir tout</Text>
              </TouchableOpacity>
            </View>

            <ScrollView horizontal showsHorizontalScrollIndicator={false} className="-mx-4 px-4">
              {upcomingEvents
                .filter(e => String(e.id) !== String(event.id))
                .slice(0, 3)
                .map((similarEvent) => (
                  <TouchableOpacity
                    key={similarEvent.id}
                    onPress={() => router.push(`/(events)/${similarEvent.id}`)}
                    className="mr-3"
                  >
                    {/* T2-D 4.2. La VIGNETTE, pas le contenu : pour une
                        couverture vidéo, le contenu est le fichier entier, et une
                        carte afficherait un rectangle vide. */}
                    {similarEvent.cover_media_id || similarEvent.cover_image_url ? (
                      <Image
                        source={{ uri: similarEvent.cover_media_id ? mediaThumbnailUrl(similarEvent.cover_media_id) : similarEvent.cover_image_url! }}
                        style={{ width: 160, height: 120 }}
                        className="rounded-xl mb-2"
                        contentFit="cover"
                      />
                    ) : (
                      <View
                        style={{ width: 160, height: 120, backgroundColor: colors.elevated }}
                        className="mb-2 items-center justify-center rounded-xl"
                      >
                        <Ionicons name="calendar-outline" size={30} color={colors.textMuted} />
                      </View>
                    )}
                    <Text style={{ color: colors.text }} className=" font-semibold text-sm w-[160px]" numberOfLines={1}>
                      {similarEvent.title}
                    </Text>
                    <Text style={{ color: colors.textSecondary }} className=" text-xs mt-0.5">
                      {new Date(similarEvent.start_date).toLocaleDateString('fr-FR', {
                        day: 'numeric',
                        month: 'short'
                      })}
                    </Text>
                  </TouchableOpacity>
                ))}
            </ScrollView>
          </View>
        </View>

        <View className="h-20" />
      </ScrollView>
      {/*
        T2-C 3, etapes 2 a 4. La feuille de selection : categories cote a cote,
        prix, places restantes, quantite bornee par le maximum par personne, et
        le total. « 0 FCFA » pour un billet gratuit, et la mention explicite
        qu'aucun paiement ne sera demande.
      */}
      <TicketSelectionSheet
        visible={selectionOpen}
        onClose={() => setSelectionOpen(false)}
        types={ticketing?.tickets ?? []}
        currency={ticketing?.currency ?? 'FCFA'}
        maxPerPerson={TICKETS_PER_PERSON}
        submitting={createTicketOrder.isPending}
        failure={createTicketOrder.error}
        onConfirm={(selection) => void confirmTicket(selection)}
      />

      {/*
        T2-C 3, etape 6. Une modale PLATE : pas de degrade, bords a 12 au
        minimum, deux actions seulement. Avant, un billet gratuit ne declenchait
        rien du tout -- `if (free) return;` dans l'ecran de paiement -- et un
        billet payant une `Alert.alert` du systeme.
      */}
      <Modal visible={obtainedCount > 0} transparent animationType="fade" onRequestClose={() => setObtainedCount(0)} statusBarTranslucent>
        <View className="flex-1 items-center justify-center px-8" style={{ backgroundColor: colors.overlay }}>
          <View className="w-full rounded-2xl border p-5" style={{ backgroundColor: colors.card, borderColor: colors.border }}>
            <View className="flex-row items-center">
              <Icon library="feather" name="check-circle" size={22} color={colors.primary} />
              <Text className="ml-3 text-lg font-extrabold" style={{ color: colors.text }}>
                {obtainedCount > 1 ? 'Billets obtenus' : 'Billet obtenu'}
              </Text>
            </View>
            <Text className="mt-3 text-sm leading-5" style={{ color: colors.textSecondary }}>
              {obtainedCount > 1
                ? `Vos ${obtainedCount} billets sont dans « Mes billets ».`
                : 'Votre billet est dans « Mes billets ».'}
            </Text>
            <TouchableOpacity
              onPress={() => { setObtainedCount(0); router.push('/(profile)/tickets'); }}
              className="mt-5 min-h-13 items-center justify-center rounded-xl bg-[#EF4444] px-4 py-3.5"
              accessibilityRole="button"
              accessibilityLabel="Voir mon billet"
            >
              <Text className="text-base font-bold text-white">Voir mon billet</Text>
            </TouchableOpacity>
            <TouchableOpacity
              onPress={() => setObtainedCount(0)}
              className="mt-2 min-h-11 items-center justify-center"
              accessibilityRole="button"
              accessibilityLabel="Fermer"
            >
              <Text className="font-bold" style={{ color: colors.textSecondary }}>Fermer</Text>
            </TouchableOpacity>
          </View>
        </View>
      </Modal>

      <CreateVerifiedReviewSheet visible={reviewComposerOpen} targetType="EVENT" targetId={String(event.id)} onClose={() => setReviewComposerOpen(false)} />
    </View>
  );
}

function TicketingMetric({ label, value }: { label: string; value: string }) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <View className="max-w-[38%]">
      <Text className="text-[10px]" style={{ color: colors.textMuted }}>{label}</Text>
      <Text className="mt-1 text-xs font-bold" style={{ color: colors.text }}>{value}</Text>
    </View>
  );
}

/**
 * La couverture d'un événement : une image, ou une vidéo (T2-D 4.2 et 4.3).
 *
 * <p><strong>Pourquoi elle demande le média.</strong> L'événement ne porte que
 * l'identifiant de sa couverture ; sa nature, ses dimensions et l'état de sa
 * vignette appartiennent à media-service. Une requête, gardée une heure : ces
 * trois valeurs ne changent jamais pour un média donné.</p>
 *
 * <p><strong>Une vidéo se lit ici.</strong> Par {@code MediaCarousel}, donc par
 * le contrôleur unique de CP 1 : la lecture s'arrête quand on quitte l'écran,
 * quand l'application passe en arrière-plan, et dès qu'un autre lecteur réclame
 * la lecture. La miniature sert d'affiche avant la première image.</p>
 *
 * <p><strong>Ce qui s'affiche pendant que la vignette se prépare.</strong> Rien
 * de cassé : la vidéo elle-même est déjà lisible, et c'est elle qu'on montre.
 * C'est la raison pour laquelle le serveur n'exige pas une vignette prête pour
 * accepter la vidéo (voir {@code MediaOwnershipClient}).</p>
 */
/**
 * La hauteur de la couverture d'un evenement : celle d'AVANT F1 (correction D).
 *
 * <p>Prouvee par {@code git show 2ad3ec27:yeyamo-mobile-expo58/src/app/(events)/[id].tsx},
 * le commit qui precede F1 : la couverture y valait
 * {@code style={{ width: coverWidth, height: 280 }} contentFit="cover"}, et le
 * substitut sans media la meme chose.</p>
 *
 * <p>F1.1 l'avait remplacee par la regle proportionnelle. C'etait une mauvaise
 * consigne, et elle a ete retiree des QUATRE ecrans de detail : chacun a repris
 * son cadre d'avant F1, l'offre comprise. Un cadre de detail ne depend donc plus
 * d'aucun media -- c'est ce que le carrousel exige, toutes ses pages ayant la
 * meme hauteur.</p>
 */
const EVENT_COVER_HEIGHT = 280;

function EventCover({ mediaId, mediaIds, coverMediaType, fallbackUri, width: coverWidth, isActive }: {
  mediaId: string | null;
  /** F1.2. Toute la galerie, couverture en premier. */
  mediaIds: string[];
  /** F2.2. `'VIDEO'` quand le serveur le sait ; nul sinon. */
  coverMediaType: string | null;
  fallbackUri: string | null;
  width: number;
  isActive: boolean;
}) {
  const colors = useThemeStore((state) => state.colors);

  /*
   * F1.2. LE CARROUSEL PORTE TOUTE LA GALERIE.
   *
   * Ce composant ne construisait qu'UN element, celui de la couverture, et
   * `MediaCarousel` rend alors sa page unique sans FlatList, sans compteur et
   * sans defilement (`MediaCarousel.tsx:188`). C'est la cause de P5 : cinq images
   * sur le serveur, une seule a l'ecran, et rien ne glisse.
   *
   * La galerie arrive maintenant jusqu'ici : `EventResponse.java:50` la rend,
   * `events.api.ts` la recopie sous `media_ids`, couverture en position 0.
   */
  const items = useMemo<CarouselMediaItem[]>(() => {
    const ids = mediaIds.length ? mediaIds : (mediaId ? [mediaId] : []);
    return ids.map((id) => ({
      id,
      /*
       * Le TYPE n'est connu que pour le premier media, celui dont on lit les
       * metadonnees. Les suivants sont declares `image` : une page video non
       * encore identifiee affiche alors sa vignette, ce que `CarouselImagePage`
       * fait deja. Rien ne se lit a tort.
       */
      type: 'image' as const,
      url: mediaContentUrl(id),
      thumbnailUrl: mediaThumbnailUrl(id),
    }));
  }, [mediaId, mediaIds]);

  /*
   * CORRECTION D. La hauteur est de nouveau FIXE, celle d'avant F1.
   *
   * <p>F1.1 avait pose la regle proportionnelle ici. C'etait une mauvaise
   * consigne : la preuve P2 ne portait que sur les OFFRES. La couverture d'un
   * evenement est un bandeau, pas une image a regarder en entier, et son cadre
   * d'avant F1 etait le bon -- 280 points, en remplissage `cover`, verifie par
   * {@code git show 2ad3ec27:...(events)/[id].tsx}.</p>
   *
   * <p>Une hauteur fixe est aussi ce que le carrousel exige : toutes les pages
   * d'un meme carrousel doivent avoir la MEME hauteur, sinon le defilement page
   * par page saute. La regle proportionnelle, elle, ne connait que le PREMIER
   * media.</p>
   */
  const first = items[0] ?? null;

  /*
   * F2.2. La nature de la couverture est SUE AVANT la reponse de media-service.
   *
   * <p>`frame.isVideo` vient de `useMediaAttachment`, donc d'une requete : entre
   * l'affichage et sa reponse, une couverture video n'avait pas son badge, puis il
   * apparaissait. `cover_media_type` arrive avec l'evenement lui-meme, donc des le
   * premier rendu. Les deux sont lus : le champ du serveur d'abord, la requete en
   * repli pour un evenement que le rattrapage n'a pas encore atteint.</p>
   */
  /*
   * CORRECTION D. La nature du media est lue DIRECTEMENT, sans passer par la
   * regle de cadre : seul le badge de lecture en depend desormais, puisque la
   * hauteur ne vient plus du media. C'est la lecture d'avant F1.
   *
   * <p>F2.2 reste en place : `cover_media_type` arrive avec l'evenement, donc des
   * le premier rendu ; la requete ne sert que de repli pour un evenement que le
   * rattrapage n'a pas encore atteint.</p>
   */
  const coverAttachment = useMediaAttachment(first?.id ?? null).data;
  const isVideoCover = coverMediaType === 'VIDEO' || coverAttachment?.type === 'video';

  if (!first) {
    if (!fallbackUri) {
      return (
        <View style={{ width: coverWidth, height: EVENT_COVER_HEIGHT, backgroundColor: colors.elevated }} className="items-center justify-center">
          <Ionicons name="calendar-outline" size={52} color={colors.textMuted} />
        </View>
      );
    }
    return <Image source={{ uri: fallbackUri }} style={{ width: coverWidth, height: EVENT_COVER_HEIGHT }} contentFit="cover" />;
  }

  const carouselItems = isVideoCover
    ? items.map((item, index) => (index === 0 ? { ...item, type: 'video' as const } : item))
    : items;

  return (
    <View style={{ width: coverWidth, height: EVENT_COVER_HEIGHT, backgroundColor: colors.elevated }}>
      <MediaCarousel
        items={carouselItems}
        width={coverWidth}
        height={EVENT_COVER_HEIGHT}
        contentFit="cover"
        isActive={isActive}
      />
      {/*
        Partie 5. Le badge n'apparait QUE lorsque la lecture est arretee --
        l'ecran n'a plus le focus, ou l'application est passee en arriere-plan.
        C'est alors la miniature qui est visible, et rien ne dirait qu'il y a une
        video a regarder. Pendant la lecture il serait au contraire genant.
      */}
      {isVideoCover && !isActive ? <VideoPlayBadge /> : null}
    </View>
  );
}
