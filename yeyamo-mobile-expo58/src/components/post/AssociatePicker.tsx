import { useT, useTypedT } from '@/features/language/useT';
import { useState } from 'react';
import { Text, TextInput, TouchableOpacity, View } from 'react-native';
import { Feather } from '@expo/vector-icons';
import { useThemeStore } from '@/features/theme/theme.store';
import { ASSOCIABLE_KINDS } from '@/features/post/post-reference';
import { usePlaces } from '@/features/places/usePlaces';
import { useUpcomingEvents } from '@/features/events/useEvents';
import { useCultureContents, useChallenges } from '@/features/culture/culture.hooks';
import { useArtworks } from '@/features/artworks/artworks.hooks';
import { useArtisans } from '@/features/artisans/artisans.hooks';

/**
 * L'étape « Associer à » de la création d'une publication (C6c L1).
 *
 * <p>Facultative : ne rien choisir laisse la publication exactement comme
 * avant. Elle étend le sélecteur culturel qui existait — proverbes et recettes —
 * aux autres types que le produit sait OUVRIR : un lieu, un événement, une
 * œuvre, un artisan, un défi. Aucun type sans écran de détail n'est proposé.</p>
 *
 * <p>Pourquoi un composant par type de résultat. Chaque liste a son propre hook,
 * et un hook ne se décroche pas : les monter tous ferait sept requêtes dès
 * l'ouverture. Seul le bloc du type choisi est monté, donc une seule liste est
 * demandée, et seulement quand on la regarde.</p>
 *
 * <p>Les leçons de langue sont absentes de ce choix, et c'est une limite du
 * serveur, pas un oubli : culture-service ne liste les leçons QUE par langue
 * (`GET /culture/languages/{code}/lessons`), ce qui demanderait de choisir
 * d'abord une langue. Une publication qui porte déjà ce lien l'affiche
 * normalement.</p>
 */

export interface AssociateSelection {
  /** PLACE, EVENT, ARTWORK, ARTISAN, CULTURE_CHALLENGE, ou PROVERB / RECIPE. */
  kind: string;
  id: string;
  title: string;
}

export interface AssociatePickerProps {
  selection: AssociateSelection | null;
  onChange: (selection: AssociateSelection | null) => void;
}

export function AssociatePicker({ selection, onChange }: AssociatePickerProps) {
  const translate = useT();
  const colors = useThemeStore((state) => state.colors);
  const [open, setOpen] = useState(false);
  const [kind, setKind] = useState<string | null>(null);
  const [search, setSearch] = useState('');

  const select = (choice: AssociateSelection) => {
    onChange(choice);
    setOpen(false);
    setSearch('');
  };

  return (
    <View className="mt-5">
      <TouchableOpacity
        onPress={() => setOpen((value) => !value)}
        className="flex-row items-center justify-between rounded-xl border px-4 py-3"
        style={{ backgroundColor: colors.surface, borderColor: colors.border }}
        accessibilityRole="button"
        accessibilityLabel={translate('posts.linkThisPostToContent')}
      >
        <View className="flex-1">
          <Text className="text-sm font-semibold" style={{ color: colors.text }}>{translate('posts.linkToOptional')}</Text>
          <Text className="mt-1 text-xs" style={{ color: colors.textSecondary }}>
            {selection ? selection.title : translate('posts.aPlaceEventRecipeProverbArtworkArtisan')}
          </Text>
        </View>
        <Feather name={open ? 'chevron-up' : 'chevron-down'} size={18} color={colors.textSecondary} />
      </TouchableOpacity>

      {/* La puce de l'association retenue, plate et retirable. */}
      {selection ? (
        <View className="mt-2 flex-row items-center gap-2 self-start rounded-xl border px-3 py-2"
          style={{ backgroundColor: colors.elevated, borderColor: colors.border }}>
          <Feather name={iconOf(selection.kind) as never} size={15} color={colors.text} />
          <Text className="text-sm font-semibold" numberOfLines={1} style={{ color: colors.text, maxWidth: 220 }}>
            {selection.title}
          </Text>
          <TouchableOpacity
            onPress={() => onChange(null)}
            hitSlop={8}
            accessibilityRole="button"
            accessibilityLabel={translate('posts.removeLink')}
          >
            <Feather name="x" size={16} color={colors.textSecondary} />
          </TouchableOpacity>
        </View>
      ) : null}

      {open ? (
        <View className="mt-2 rounded-xl border p-3" style={{ borderColor: colors.border, backgroundColor: colors.elevated }}>
          <View className="flex-row flex-wrap gap-2">
            {ASSOCIABLE_KINDS.filter((entry) => entry.key !== 'LANGUAGE_LESSON').map((entry) => {
              const active = kind === entry.key;
              const typeLabel = translate(`reference.${entry.route}.type`);
              return (
                <TouchableOpacity
                  key={entry.key}
                  onPress={() => { setKind(active ? null : entry.key); setSearch(''); }}
                  className="min-h-11 flex-row items-center gap-2 rounded-xl px-3 py-2"
                  style={{ backgroundColor: active ? colors.primary : colors.surface }}
                  accessibilityRole="button"
                  accessibilityState={{ selected: active }}
                  accessibilityLabel={typeLabel}
                >
                  <Feather name={entry.icon as never} size={15} color={active ? '#FFFFFF' : colors.text} />
                  <Text className="text-sm font-semibold" style={{ color: active ? '#FFFFFF' : colors.text }}>
                    {typeLabel}
                  </Text>
                </TouchableOpacity>
              );
            })}
          </View>

          {kind ? (
            <>
              <View className="mt-3 rounded-xl px-3 py-2" style={{ backgroundColor: colors.surface }}>
                <TextInput
                  value={search}
                  onChangeText={setSearch}
                  placeholder={translate('explore.catalog.searchPlaceholder')}
                  placeholderTextColor={colors.textMuted}
                  className="text-sm"
                  style={{ color: colors.text, minHeight: 36 }}
                  accessibilityLabel={translate('posts.searchForContentToLink')}
                />
              </View>

              {kind === 'PLACE' ? <PlaceResults search={search} onSelect={select} /> : null}
              {kind === 'EVENT' ? <EventResults search={search} onSelect={select} /> : null}
              {kind === 'RECIPE' ? <CultureResults type="RECIPE" search={search} onSelect={select} /> : null}
              {kind === 'PROVERB' ? <CultureResults type="PROVERB" search={search} onSelect={select} /> : null}
              {kind === 'ARTWORK' ? <ArtworkResults search={search} onSelect={select} /> : null}
              {kind === 'ARTISAN' ? <ArtisanResults search={search} onSelect={select} /> : null}
              {kind === 'CULTURE_CHALLENGE' ? <ChallengeResults search={search} onSelect={select} /> : null}
            </>
          ) : (
            <Text className="mt-3 text-xs" style={{ color: colors.textSecondary }}>
              {translate('posts.chooseATypeFirst')}
            </Text>
          )}
        </View>
      ) : null}
    </View>
  );
}

function iconOf(kind: string): string {
  return ASSOCIABLE_KINDS.find((entry) => entry.key === kind)?.icon ?? 'link';
}

/** Une ligne de résultat, identique quel que soit le type. */
function ResultRow({ title, subtitle, onPress }: { title: string; subtitle?: string | null; onPress: () => void }) {
  const colors = useThemeStore((state) => state.colors);
  return (
    <TouchableOpacity
      onPress={onPress}
      className="mt-2 min-h-12 justify-center rounded-xl px-3 py-2"
      style={{ backgroundColor: colors.surface }}
      accessibilityRole="button"
      accessibilityLabel={title}
    >
      <Text className="text-sm font-semibold" numberOfLines={1} style={{ color: colors.text }}>{title}</Text>
      {subtitle ? <Text className="text-xs" numberOfLines={1} style={{ color: colors.textSecondary }}>{subtitle}</Text> : null}
    </TouchableOpacity>
  );
}

function Empty({ loading }: { loading: boolean }) {
  const translate = useTypedT();
  const colors = useThemeStore((state) => state.colors);
  return (
    <Text className="mt-3 text-xs" style={{ color: colors.textSecondary }}>
      {loading ? translate('profile.searching') : translate('profile.noResults')}
    </Text>
  );
}

const matches = (value: string, search: string) =>
  !search.trim() || value.toLowerCase().includes(search.trim().toLowerCase());

function PlaceResults({ search, onSelect }: { search: string; onSelect: (selection: AssociateSelection) => void }) {
  // place-service exige un critère : sans recherche, la requête n'est pas envoyée.
  const query = usePlaces({ search: search.trim() || undefined });
  const places = (query.data?.pages ?? []).flatMap((page) => page.data).slice(0, 15);
  if (!places.length) return <Empty loading={query.isLoading} />;
  return <>{places.map((place) => (
    <ResultRow
      key={String(place.id)}
      title={place.name}
      subtitle={place.city ?? place.address ?? null}
      onPress={() => onSelect({ kind: 'PLACE', id: String(place.id), title: place.name })}
    />
  ))}</>;
}

function EventResults({ search, onSelect }: { search: string; onSelect: (selection: AssociateSelection) => void }) {
  // event-service n'expose pas de recherche sur les événements à venir : le
  // filtre se fait sur la liste déjà reçue, jamais sur une page inventée.
  const query = useUpcomingEvents();
  const events = (query.data ?? []).filter((event) => matches(event.title, search)).slice(0, 15);
  if (!events.length) return <Empty loading={query.isLoading} />;
  return <>{events.map((event) => (
    <ResultRow
      key={String(event.id)}
      title={event.title}
      subtitle={event.city ?? event.location ?? null}
      onPress={() => onSelect({ kind: 'EVENT', id: String(event.id), title: event.title })}
    />
  ))}</>;
}

function CultureResults({ type, search, onSelect }: { type: 'PROVERB' | 'RECIPE'; search: string; onSelect: (selection: AssociateSelection) => void }) {
  const query = useCultureContents({ type, search: search.trim() || undefined, size: 20 });
  const contents = (query.data?.content ?? []).slice(0, 15);
  if (!contents.length) return <Empty loading={query.isLoading} />;
  return <>{contents.map((content) => (
    // `slug` est le seul libellé que culture-service expose sur un contenu : ses
    // titres humains vivent dans ses traductions.
    <ResultRow
      key={content.id}
      title={content.slug}
      onPress={() => onSelect({ kind: type, id: content.id, title: content.slug })}
    />
  ))}</>;
}

function ArtworkResults({ search, onSelect }: { search: string; onSelect: (selection: AssociateSelection) => void }) {
  const query = useArtworks({ search: search.trim() || undefined });
  const artworks = (query.data?.content ?? []).slice(0, 15);
  if (!artworks.length) return <Empty loading={query.isLoading} />;
  return <>{artworks.map((artwork) => (
    <ResultRow
      key={artwork.assetId}
      title={artwork.title}
      subtitle={artwork.shortDescription}
      onPress={() => onSelect({ kind: 'ARTWORK', id: artwork.assetId, title: artwork.title })}
    />
  ))}</>;
}

function ArtisanResults({ search, onSelect }: { search: string; onSelect: (selection: AssociateSelection) => void }) {
  const query = useArtisans({ search: search.trim() || undefined });
  const artisans = (query.data?.content ?? []).slice(0, 15);
  if (!artisans.length) return <Empty loading={query.isLoading} />;
  return <>{artisans.map((artisan) => (
    <ResultRow
      key={artisan.partnerId}
      title={artisan.displayName}
      subtitle={artisan.craftDescription}
      onPress={() => onSelect({ kind: 'ARTISAN', id: artisan.partnerId, title: artisan.displayName })}
    />
  ))}</>;
}

function ChallengeResults({ search, onSelect }: { search: string; onSelect: (selection: AssociateSelection) => void }) {
  const query = useChallenges();
  const challenges = (query.data?.content ?? []).filter((challenge) => matches(challenge.title, search)).slice(0, 15);
  if (!challenges.length) return <Empty loading={query.isLoading} />;
  return <>{challenges.map((challenge) => (
    <ResultRow
      key={challenge.id}
      title={challenge.title}
      onPress={() => onSelect({ kind: 'CULTURE_CHALLENGE', id: challenge.id, title: challenge.title })}
    />
  ))}</>;
}
