import { useAppLanguage, useTypedT } from '@/features/language/useT';
import { forwardRef, memo, useCallback, useMemo, useRef, useState } from 'react';
import { Pressable, Text, TouchableOpacity, View } from 'react-native';
import { Gesture, GestureDetector } from 'react-native-gesture-handler';
import * as Haptics from 'expo-haptics';
import { type Href } from 'expo-router';
import { openDetail } from '@/features/navigation/modal-stack';
import { activityActionFor } from '@/features/events/activity-action';
import { PostActionButton } from '@/components/ui/PostActionButton';
import { Avatar } from '@/components/ui/Avatar';
import { Icon } from '@/components/ui/Icon';
import { VerifiedBadge } from '@/components/ui/VerifiedBadge';
import { CertifiedBadge } from '@/components/ui/CertifiedBadge';
import { MediaCarousel, COUNTER_INSET, type CarouselMediaItem } from '@/components/media/MediaCarousel';
import { PostReferenceCard } from '@/components/post/PostReferenceCard';
import { postReferenceCard } from '@/features/post/post-reference';
import { DoubleTapHeart, type DoubleTapHeartHandle } from './DoubleTapHeart';
import { traceFeedRuntime } from '@/features/social/social.runtime-trace';
import { formatCount } from '@/utils/format';
import type { FeedPost } from '@/features/feed/types';
import { useSafeAreaInsets } from 'react-native-safe-area-context';

const COLLAPSED_DESCRIPTION_LINES = 5;

/**
 * Every prop is a primitive or a reference the list keeps stable, so the
 * shallow comparison of {@link VerticalFeedItem}'s `React.memo` is enough to
 * keep a card from redrawing when an unrelated card changes.
 *
 * <p>`post` is the organic Feed item (`FeedPost` from
 * `@/features/feed/types`), not the `FeedItem` union: a sponsored item is
 * rendered by `SponsoredFeedCard` instead.</p>
 */
export interface VerticalFeedItemProps {
  post: FeedPost;
  isActive: boolean;
  isFollowing: boolean;
  isSaved: boolean;
  /** Replaces the former `canFollow`: the card derives it from the author id. */
  isOwnPost: boolean;
  /** Single tap asked for a pause; only this card's video is concerned. */
  isManuallyPaused: boolean;
  playbackRate: number;
  /** Replaces the former `height`, named after the list measurement it carries. */
  itemHeight: number;
  /**
   * AP 2.6. La largeur de la carte, mesuree UNE fois par la liste.
   *
   * <p><strong>Ce qui a change, et pourquoi.</strong> La carte appelait
   * `useWindowDimensions()`. Chaque carte montee ouvrait donc son propre
   * abonnement a `Dimensions`, et tout evenement de dimension -- rotation,
   * ouverture du clavier, changement d'insets sur Android -- redessinait TOUTES
   * les cartes a la fois, memo compris : la largeur arrive par un hook, pas par
   * une prop, et `React.memo` ne compare que les props.</p>
   *
   * <p>La liste mesure deja sa hauteur avec `onLayout` ; elle y mesure
   * maintenant aussi la largeur, et la passe. Un seul abonnement pour tout le
   * fil, et c'est la largeur reelle du conteneur -- pas celle de la fenetre, qui
   * differe en ecran partage.</p>
   */
  itemWidth: number;
  bottomOverlayInset: number;
  /** Bord haut de la barre de navigation : la ligne de progression s'y pose. */
  progressBarBottom: number;
  /** Marges laterales de la barre de navigation, reprises par la ligne. */
  progressBarSideInset: number;
  onLike: (postId: string) => void;
  onComment: (postId: string) => void;
  onShare: (postId: string) => void;
  onSave: (postId: string) => void;
  onFollow: (postId: string) => void;
  onAuthorPress: (postId: string) => void;
  onOpenOutingGroup: (postId: string) => void;
  onTogglePause: (postId: string) => void;
  onDoubleTapLike: (postId: string) => void;
  onLongPress: (postId: string) => void;
  /**
   * Refs vers les boutons J'aime et commentaire, pour le guide de premiere
   * utilisation (C2 G1). Facultatives : la liste ne les passe qu'a la premiere
   * carte, et le rendu est identique sans elles.
   */
  actionRefs?: { like?: React.RefObject<View | null>; comment?: React.RefObject<View | null> };
}

/** A single full-height Feed card with information overlaid on the media. */
/**
 * Ce qui separe le bas du panneau d'information de l'inset du fil (H2 3.x).
 *
 * <p><strong>Le calcul, en entier.</strong> L'ecart reellement visible entre le
 * texte et le bord haut de la barre vaut
 * {@code TAB_BAR_CONTENT_GAP (8) + FEED_OVERLAY_GAP + PANEL_BOTTOM_OFFSET}.
 * Il valait 8 + 18 + 8 = 34 points : le nom de l'auteur et la legende
 * flottaient loin au-dessus de la barre. Il vaut desormais 8 + 0 + 4 = 12.</p>
 *
 * <p>La marge de securite d'Android et d'iOS n'entre pas dans ce calcul : elle
 * est comptee SOUS la barre (`tabBarMetrics.ts:74`). Baisser cet ecart ne fait
 * donc jamais passer le texte sous le menu du telephone.</p>
 */
const PANEL_BOTTOM_OFFSET = 4;

function VerticalFeedItemComponent({
  post,
  isActive,
  isFollowing,
  isSaved,
  isOwnPost,
  isManuallyPaused,
  playbackRate,
  itemHeight,
  itemWidth,
  bottomOverlayInset,
  progressBarBottom,
  progressBarSideInset,
  onLike,
  onComment,
  onShare,
  onSave,
  onFollow,
  onAuthorPress,
  onOpenOutingGroup,
  onTogglePause,
  onDoubleTapLike,
  onLongPress,
  actionRefs,
}: VerticalFeedItemProps) {
  const translate = useTypedT();
  const language = useAppLanguage();
  const [descriptionExpanded, setDescriptionExpanded] = useState(false);
  // Height of the caption panel, measured so the pagination dots can sit just
  // above it instead of behind the text.
  const [panelHeight, setPanelHeight] = useState(0);
  /** 3b.1 h : la marge de securite du haut, pour que la pastille evite l'heure. */
  const insets = useSafeAreaInsets();
  const heartRef = useRef<DoubleTapHeartHandle>(null);
  const postId = String(post.id);

  /*
   * Instrumentation de recette : combien de cartes redessinent vraiment par
   * interaction.
   *
   * <p>AP 2.6. Le compteur est ajoute parce que la ligne seule ne se compte pas
   * a l'oeil dans un journal de plusieurs centaines de lignes. `renders` repart
   * de 1 a chaque montage -- c'est voulu : une carte demontee puis remontee par
   * la virtualisation est un rendu legitime, pas un memo casse. Un memo casse se
   * lit a un `renders` qui monte sans que l'on ait touche a la carte.</p>
   */
  const renderCount = useRef(0);
  renderCount.current += 1;
  if (__DEV__) traceFeedRuntime('FEED_ITEM_RENDER', { postId, renders: renderCount.current });

  const carouselItems = useMemo<CarouselMediaItem[]>(
    () => post.media.map((media) => ({
      id: String(media.id),
      type: media.type,
      url: media.url,
      thumbnailUrl: media.thumbnail_url,
    })),
    [post.media],
  );
  // MediaCarousel is memoized: an inline callback here would change on every
  // render of this card and defeat its shallow comparison.
  const handleCarouselIndexChange = useCallback(
    (index: number) => traceFeedRuntime('CAROUSEL_PAGE_CHANGE', { postId, index, total: carouselItems.length }),
    [carouselItems.length, postId],
  );
  const hasVideo = useMemo(() => post.media.some((media) => media.type === 'video'), [post.media]);

  // ─── Gestes sur la zone média ─────────────────────────────────────────────
  // `runOnJS(true)` est requis : chacun de ces rappels appelle du code React.
  // `maxDistance` laisse le défilement vertical du Feed et le balayage
  // horizontal du carrousel gagner dès que le doigt se déplace.
  const singleTap = useMemo(() => Gesture.Tap()
    .maxDuration(250)
    .maxDistance(10)
    .runOnJS(true)
    .onEnd(() => {
      // Une image n'a rien à mettre en pause.
      if (hasVideo) onTogglePause(postId);
    }), [hasVideo, onTogglePause, postId]);

  const doubleTap = useMemo(() => Gesture.Tap()
    .numberOfTaps(2)
    .maxDelay(250)
    .maxDistance(10)
    .runOnJS(true)
    .onEnd((event) => {
      // L'animation joue toujours ; c'est le gestionnaire de la liste qui
      // décide de ne jamais retirer un J'aime déjà posé.
      heartRef.current?.spawn(event.x, event.y);
      onDoubleTapLike(postId);
    }), [onDoubleTapLike, postId]);

  const longPress = useMemo(() => Gesture.LongPress()
    .minDuration(400)
    .maxDistance(10)
    .runOnJS(true)
    .onStart(() => {
      void Haptics.impactAsync(Haptics.ImpactFeedbackStyle.Light).catch(() => undefined);
      onLongPress(postId);
    }), [onLongPress, postId]);

  const mediaGesture = useMemo(
    () => Gesture.Race(longPress, Gesture.Exclusive(doubleTap, singleTap)),
    [doubleTap, longPress, singleTap],
  );

  const backendLinked = post.linkedContent;
  const legacyLinked = post.linked_content;
  const linkedRoute = backendLinked
    ? (backendLinked.type === 'PROVERB' ? '/(explore)/proverbs/' : '/(explore)/recipes/')
    : legacyLinked ? ({ proverb: '/(explore)/proverbs/', recipe: '/(explore)/recipes/', artwork: '/(explore)/artworks/', artist: '/(explore)/artisans/', language: '/(explore)/languages/', culture: '/(explore)/culture/' } as const)[legacyLinked.type] : null;
  const linkedId = backendLinked?.id ?? legacyLinked?.id;
  const linkedLabel = backendLinked ? backendLinked.title ?? (backendLinked.type === 'PROVERB' ? translate('feed.viewProverb') : translate('feed.viewRecipe')) : legacyLinked?.label;
  const description = post.caption?.trim() ?? '';
  const descriptionExpandable = description.length > 200 || description.split(/\r?\n/).length > COLLAPSED_DESCRIPTION_LINES;
  const isActivity = post.reference_type === 'EVENT' && Boolean(post.reference_id);
  /*
   * H2 2.3. Une SORTIE mene a son groupe, un EVENEMENT a sa page.
   *
   * Ce qui n'allait pas : `isOuting` ne regardait que `reference_type`, qui vaut
   * « EVENT » pour les DEUX. Toute publication d'activite portait donc « Acceder
   * au groupe », y compris pour un evenement -- qui n'a pas de groupe en V1
   * (decision T2-C). Le champ qui tranche, `reference_subtype`, etait bien lu
   * trois lignes plus bas pour la carte d'association, mais pas ici.
   *
   * Et il arrivait toujours nul : content-service le posait sur la publication
   * (T2-C 2.4) sans l'emettre, et `FeedItem` n'avait pas le champ. Corrige dans
   * le meme lot, de l'outbox jusqu'ici.
   *
   * Un sous-type ABSENT vaut sortie, et c'est volontaire : avant T2-C, une
   * reference « EVENT » ne pouvait etre qu'une sortie -- les evenements de
   * partenaire n'existaient pas. Une publication d'avant garde donc son libelle,
   * exactement comme le promet le contrat du champ.
   */
  /*
   * 3b D3. La regle vient de `activityActionFor`, et de nulle part ailleurs.
   *
   * <p><strong>Ce que la production a montre.</strong> Cette ligne faisait
   * `post.reference_subtype === 'EVENT' ? 'EVENT' : 'OUTING'` : un sous-type NUL
   * tombait donc sur « sortie ». Or la projection du fil porte NUL pour toute
   * publication anterieure a la migration V14 -- « Concert Daryl », un EVENEMENT,
   * affichait donc « Acceder au groupe » vers un groupe qui n'existe pas.</p>
   *
   * <p>D3 inverse la regle : seul un {@code OUTING} EXPLICITE mene au groupe. Le
   * detail d'une publication l'appliquait deja (`post-reference.ts:149`) ; c'est
   * cette divergence que la fonction partagee supprime.</p>
   */
  /*
   * AP 2.3. L'appartenance decide, et le fil ne la connait pas.
   *
   * <p>La projection du fil ne porte aucun drapeau de participation : elle n'a
   * ni colonne ni evenement pour cela. `activityActionFor` recoit donc
   * `undefined`, ce qui vaut « on ne sait pas » -- et une sortie mene alors a sa
   * PAGE, sous le libelle « Rejoindre la sortie », au lieu d'ouvrir un groupe
   * dont messaging-service refuserait l'acces en 403.</p>
   */
  const activityAction = activityActionFor(post.reference_subtype, undefined, language);
  const isOuting = isActivity && activityAction.opensGroup;
  /** Tout ce qui mene a une PAGE : un evenement, et une sortie qu'on n'a pas rejointe. */
  const opensActivityPage = isActivity && !activityAction.opensGroup;
  /*
   * C6c L3. La carte « Associé à », sous le média, pour les types qui n'ont pas
   * déjà leur propre affichage ici :
   *   - EVENT a son propre bouton, en bas du panneau : « Accéder au groupe »
   *     pour une sortie -- qui fait plus qu'ouvrir un écran, il rejoint la
   *     conversation -- et « Voir l'événement » pour un événement (H2 2.3). Une
   *     carte au-dessus serait le même lien deux fois, à deux centimètres
   *     d'écart ;
   *   - un proverbe ou une recette a déjà sa puce (`linkedContent`), posée avant
   *     cette phase : la carte ferait doublon.
   * Les autres types — lieu, œuvre, artisan, défi, leçon — n'affichaient RIEN.
   */
  const hasLinkedChip = Boolean(linkedRoute && linkedId && linkedLabel);
  /*
   * H2 2.3. `isActivity`, et non `isOuting`, dans les deux lignes suivantes.
   *
   * Premier piege : la carte « Associe a » porte deja « Voir l'evenement ». En la
   * laissant sur `!isOuting`, un evenement de partenaire aurait recu la carte ET
   * le nouveau bouton -- le meme lien deux fois, a deux centimetres d'ecart,
   * exactement ce que le commentaire de C6c L3 ci-dessus cherche a eviter.
   *
   * Second piege : le panneau d'information ne s'affiche que si quelque chose le
   * remplit. Sur `isOuting`, un evenement sans description et sans lieu n'aurait
   * rien rempli -- donc pas de panneau, donc pas de bouton du tout.
   */
  const showReferenceCard = !isActivity && !hasLinkedChip;
  const hasInformationPanel = Boolean(description || linkedRoute || post.place_tag || isActivity
    || (showReferenceCard && postReferenceCard({ referenceType: post.reference_type, referenceId: post.reference_id, activityKind: post.reference_subtype }, language)));
  // Compte supprime ou indisponible (X5) : il n'y a plus de profil a ouvrir ni
  // personne a suivre. L'avatar passe en silhouette grise et le nom cesse
  // d'etre un lien, plutot que de mener a un ecran « profil introuvable ».
  const reachable = (post.author.account_state ?? 'ACTIVE') === 'ACTIVE';
  // Same rule as the former `canFollow` prop: a post of one's own, or one whose
  // author has no social profile, has nothing to follow.
  const canFollow = reachable && !isOwnPost
    && post.author_profile_id !== null && post.author_profile_id !== undefined;

  return <View style={{ height: itemHeight }} className="bg-[#0A0A0A]">
    <View className="flex-1 overflow-hidden bg-[#0A0A0A]">
      {/* La colonne d'actions et le panneau d'information sont rendus après ce
          détecteur et en position absolue : ils gardent leurs propres touchers. */}
      <GestureDetector gesture={mediaGesture}>
        <View style={{ flex: 1 }}>
          {carouselItems.length ? <MediaCarousel
            items={carouselItems}
            width={itemWidth}
            height={itemHeight}
            /*
             * H2 2.1. L'image est montree EN ENTIER, dans une page qui reste
             * plein ecran.
             *
             * Ce qui n'allait pas : `cover` agrandit le media jusqu'a ce qu'il
             * REMPLISSE la page, puis coupe ce qui depasse. Un ecran de telephone
             * etant bien plus allonge qu'une photo ordinaire, l'agrandissement
             * etait enorme -- sur 1080x2400, une photo 4:5 etait portee a 1920
             * points de large pour 1080 disponibles, soit 44 % de la largeur
             * coupee et un sujet grossi 1,8 fois ; un paysage 16:9 perdait 75 %
             * de sa largeur. D'ou l'impression, juste, que l'image avait ete
             * zoomee. Une photo deja verticale, elle, passait bien : c'est
             * pourquoi le defaut ne touchait que « certaines » images.
             *
             * Ce qui ne change PAS : la page garde toute la hauteur de l'ecran
             * (`height: itemHeight`) et le fil reste un defilement page par page.
             * C'est la difference avec la phase 3.3 de T2-D, qui avait rendu la
             * HAUTEUR DE LA PAGE variable et transforme le fil en liste -- ce que
             * Daryl a fait annuler. Ici seul le cadrage du media change.
             *
             * Les bandes laissees au-dessus et au-dessous sont le fond uni du fil
             * (`#0A0A0A`) : ni flou, ni degrade, conformement a la regle de
             * design. Les videos suivent la meme regle, sur decision de Daryl --
             * une video paysage etait rognee exactement pareil.
             */
            contentFit="contain"
            /*
             * 3b.1 h (D5). Le cadre du fil EST l'ecran : sans cette marge, la
             * pastille « 2/5 » se posait a 12 points du haut de l'ECRAN, donc
             * dans la barre d'etat, a cote de l'heure.
             */
            counterTopInset={insets.top + COUNTER_INSET}
            isActive={isActive}
            paused={isManuallyPaused}
            playbackRate={playbackRate}
            indicatorBottomInset={bottomOverlayInset + PANEL_BOTTOM_OFFSET + (hasInformationPanel ? panelHeight + 8 : 0)}
            progressBarBottomInset={progressBarBottom}
            progressBarSideInset={progressBarSideInset}
            onIndexChange={handleCarouselIndexChange}
          /> : <View className="flex-1 items-center justify-center bg-[#171717] px-8"><Text className="text-center text-2xl font-bold leading-9 text-white">{description || translate('feed.yeyamoPost')}</Text></View>}
          <DoubleTapHeart ref={heartRef} />
        </View>
      </GestureDetector>

      {/*
        AP 2.7 b. La colonne d'actions se pose au MEME bas que le texte.

        Ce qui n'allait pas : elle portait `bottomOverlayInset + 18` alors que le
        panneau d'information porte `bottomOverlayInset + PANEL_BOTTOM_OFFSET`,
        soit + 4. La colonne flottait donc 14 points au-dessus du texte, et le
        decalage se voyait d'autant plus que le panneau avait ete rapproche de la
        barre de navigation en phase 3 de T2-D : les deux colonnes ne partageaient
        plus la meme ligne de base.

        Les deux valent maintenant la meme expression. Ce n'est pas un nombre
        choisi : c'est la MEME base, donc le decalage ne peut plus reapparaitre
        quand l'une des deux bouge.
      */}
      <View className="absolute right-3 gap-4" style={{ bottom: bottomOverlayInset + PANEL_BOTTOM_OFFSET }}>
        <View className="items-center pb-1">
          {reachable
            ? <TouchableOpacity onPress={() => onAuthorPress(postId)} activeOpacity={0.8} accessibilityRole="button" accessibilityLabel={translate('posts.openV0SProfile', { v0: String(post.author.display_name) })}><Avatar uri={post.author.avatar_url} displayName={post.author.display_name} size={44} /></TouchableOpacity>
            : <Avatar displayName={post.author.display_name} size={44} muted />}
          {canFollow ? <TouchableOpacity onPress={() => onFollow(postId)} activeOpacity={0.8} className="-mt-2 h-6 w-6 items-center justify-center rounded-full border-2 border-white bg-[#EF4444]" accessibilityRole="button" accessibilityLabel={isFollowing ? translate('feed.unfollowV0', { v0: String(post.author.display_name) }) : translate('feed.followV0', { v0: String(post.author.display_name) })}><Icon library="ionicons" name={isFollowing ? 'checkmark' : 'add'} size={16} color="#FFFFFF" /></TouchableOpacity> : null}
        </View>
        <FeedAction ref={actionRefs?.like} icon={post.is_liked ? 'heart' : 'heart-outline'} active={post.is_liked} label={formatCount(post.likes_count)} accessibilityLabel={translate('feed.likePost2')} onPress={() => onLike(postId)} />
        <FeedAction ref={actionRefs?.comment} icon="chatbubble-outline" label={formatCount(post.comments_count)} accessibilityLabel={translate('feed.openComments')} onPress={() => onComment(postId)} />
        <FeedAction icon="arrow-redo-outline" label={formatCount(post.shares_count)} accessibilityLabel={translate('posts.sharePost')} onPress={() => onShare(postId)} />
        <TouchableOpacity onPress={() => onSave(postId)} className="items-center" activeOpacity={0.7} accessibilityRole="button" accessibilityLabel={isSaved ? translate('experiences.removeFromFavorites') : translate('feed.savePost2')}><Icon library="ionicons" name={isSaved ? 'bookmark' : 'bookmark-outline'} size={29} color="#FFFFFF" /></TouchableOpacity>
      </View>

      {hasInformationPanel ? <View className="absolute left-4 right-20" style={{ bottom: bottomOverlayInset + PANEL_BOTTOM_OFFSET }} onLayout={(event) => setPanelHeight(Math.round(event.nativeEvent.layout.height))}>
        {reachable
          ? <Pressable onPress={() => onAuthorPress(postId)} className="mb-1 flex-row items-center gap-1.5"><Text className="text-[15px] font-extrabold text-white" style={{ textShadowColor: '#000000', textShadowRadius: 3 }}>{post.author.display_name}</Text>{post.author.is_verified ? <VerifiedBadge size={16} /> : null}{post.author.certified ? <CertifiedBadge size="md" /> : null}</Pressable>
          : <View className="mb-1 flex-row items-center gap-1.5"><Text className="text-[15px] font-extrabold text-white/70" style={{ textShadowColor: '#000000', textShadowRadius: 3 }}>{post.author.display_name}</Text></View>}
        {description ? <>
          <Text
            className="text-sm leading-5 text-white"
            style={{ textShadowColor: '#000000', textShadowOffset: { width: 0, height: 1 }, textShadowRadius: 3 }}
            numberOfLines={descriptionExpanded ? undefined : COLLAPSED_DESCRIPTION_LINES}
          >{description}</Text>
          {descriptionExpandable ? <TouchableOpacity onPress={() => setDescriptionExpanded((value) => !value)} className="min-h-8 self-start justify-center" accessibilityRole="button" accessibilityLabel={descriptionExpanded ? translate('feed.showLessOfTheDescription') : translate('feed.showMoreOfTheDescription')}><Text className="text-sm font-extrabold text-white" style={{ textShadowColor: '#000000', textShadowRadius: 3 }}>{descriptionExpanded ? translate('stories.showLess') : translate('stories.showMore')}</Text></TouchableOpacity> : null}
        </> : null}

        {/* T2-D 2.1. Même bouton, variante posée sur le média : la puce était
            un troisième dessin, en rayon plein et en texte 12. */}
        {linkedRoute && linkedId && linkedLabel ? <PostActionButton
          className="mb-2 mt-2"
          variant="overlay"
          label={linkedLabel}
          icon="book-open"
          trailingIcon="chevron-right"
          onPress={() => openDetail(`${linkedRoute}${linkedId}` as Href)}
        /> : null}

        {post.place_tag ? <View className="mb-2 flex-row items-center gap-1"><Icon library="ionicons" name="location" size={14} color="#EF4444" /><Text className="text-xs text-white">{post.place_tag.name}</Text></View> : null}

        {showReferenceCard ? (
          <PostReferenceCard
            variant="overlay"
            className="mb-2 mt-1"
            referenceType={post.reference_type}
            referenceId={post.reference_id}
            referenceTitle={post.reference_title}
            activityKind={post.reference_subtype}
            /* T2-D 5.2. Un événement annulé : la carte le dit et n'ouvre plus
               rien, la publication reste visible. */
            referenceState={post.reference_state}
            targetType={post.linkedContent?.type ?? null}
            targetId={post.linkedContent?.id ?? null}
          />
        ) : null}

        {/* T2-D 2.1. Le bouton partagé : 36 de haut, zone tactile 44, largeur
            ajustée au contenu. Il faisait 48 de haut et TOUTE la largeur du
            panneau, posé sur le média -- plus imposant que la légende. */}
        {isOuting ? <PostActionButton
          /* T2-D 3.0. `mb-1` n'est pas de l'esthetique : le bouton est le DERNIER
             enfant du panneau, et sans ces 4 points le debord vertical du bas
             tomberait hors du cadre du parent -- sur Android, un appui y serait
             perdu. `mt-1` fait de meme au-dessus. */
          className="mt-1 mb-1"
          label={activityAction.label}
          accessibilityLabel={translate('events.openGroupLabel')}
          icon="users"
          trailingIcon="chevron-right"
          onPress={() => onOpenOutingGroup(postId)}
        /> : null}

        {/*
          H2 2.3. L'evenement : sa page, jamais un groupe.
          Meme emplacement et memes marges que le bouton de la sortie -- dernier
          enfant du panneau, donc au-dessus de la barre de navigation, dont la
          marge de securite est deja comprise dans `bottomOverlayInset`
          (`tabBarMetrics.ts:74`, qui additionne `useSafeAreaInsets().bottom`).
          Il est frere de la legende dans une colonne : il ne peut pas la
          chevaucher.
        */}
        {opensActivityPage ? <PostActionButton
          className="mt-1 mb-1"
          label={activityAction.label}
          accessibilityLabel={`${activityAction.label}${post.reference_title ? ` : ${post.reference_title}` : ''}`}
          icon="calendar"
          trailingIcon="chevron-right"
          onPress={() => openDetail(`/(events)/${post.reference_id}` as Href)}
        /> : null}
      </View> : null}
    </View>
  </View>;
}

/**
 * Shallow comparison on purpose: every prop is a primitive, a stable handler or
 * the post object itself, which the Feed cache only replaces for the post that
 * actually changed (see `updateFeedPosts` in `@/features/feed/useFeed`).
 */
export const VerticalFeedItem = memo(VerticalFeedItemComponent);
VerticalFeedItem.displayName = 'VerticalFeedItem';

/**
 * Une action du fil. `forwardRef` sert uniquement au guide de premiere
 * utilisation (C2 G1), qui mesure le bouton avec `measureInWindow` : ni le rendu
 * ni le comportement ne changent, et sans `ref` le composant est exactement
 * celui d'avant.
 */
const FeedAction = forwardRef<View, { icon: 'heart' | 'heart-outline' | 'chatbubble-outline' | 'arrow-redo-outline'; active?: boolean; label: string; accessibilityLabel: string; onPress: () => void }>(
  function FeedAction({ icon, active = false, label, accessibilityLabel, onPress }, ref) {
  // `forwardRef<View>` expose le type demande par `CoachMarkStep.targetRef` ;
  // `TouchableOpacity` attend le type de son element natif. La valeur transmise
  // est la meme, seule la declaration differe.
  return <TouchableOpacity ref={ref as never} onPress={onPress} className="items-center" activeOpacity={0.7} accessibilityRole="button" accessibilityLabel={accessibilityLabel}><Icon library="ionicons" name={icon} size={30} color={active ? '#EF4444' : '#FFFFFF'} />{label ? <Text className="mt-1 text-xs font-semibold text-white">{label}</Text> : null}</TouchableOpacity>;
});
