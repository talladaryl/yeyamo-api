import type { AppLanguage } from '@/features/language/language.mapping';
import { translateIn } from '@/features/language/translate';
import { resolveResourceRoute } from '@/utils/resource-route';
import { activityActionFor } from '@/features/events/activity-action';

/**
 * La carte « Associé à » d'une publication (C6c L1 et L3).
 *
 * <p>Un seul endroit décide de l'icône, du libellé et de la destination de
 * chaque type : la carte du fil et la page de détail affichent la même chose, et
 * l'écran de création n'offre que des types qui ont une destination. Aucun type
 * n'est proposé sans écran de détail — c'était la condition de L1.</p>
 *
 * <p>Fonction pure, sans appel réseau : le titre vient du serveur, figé à
 * l'écriture (`referenceTitle`), et jamais d'une lecture par carte.</p>
 */

/** Les types d'association que le produit sait ouvrir. */
export type PostReferenceKind =
  | 'PLACE'
  | 'EVENT'
  | 'ARTWORK'
  | 'ARTISAN'
  | 'CULTURE_CHALLENGE'
  | 'LANGUAGE_LESSON'
  | 'CULTURE_CONTENT';

/** Les cibles culturelles, qui précisent un CULTURE_CONTENT. */
export type PostCulturalTarget = 'PROVERB' | 'RECIPE';

export interface PostReferenceInput {
  referenceType?: string | null;
  referenceId?: string | null;
  /** Figé à l'écriture par content-service ; absent des cartes du fil. */
  referenceTitle?: string | null;
  targetType?: string | null;
  targetId?: string | null;
  /**
   * Sortie ou événement, pour une référence `EVENT` (T2-C 2.4).
   *
   * <p>Les deux vivent dans la même table côté serveur et portaient donc le même
   * libellé d'action, « Voir l'événement », y compris pour une sortie — dont la
   * vraie destination est son groupe de discussion. Absent, le libellé d'avant
   * est conservé.</p>
   */
  activityKind?: string | null;
  /**
   * L'état de l'élément associé (T2-D 5.2).
   *
   * <p>`CANCELLED` quand l'organisateur a annulé l'événement. La publication
   * reste visible — son texte, ses commentaires et ses mentions j'aime sont
   * ceux de personnes réelles — mais sa carte le dit et n'ouvre plus rien :
   * mener à une page d'événement annulé serait une fausse promesse.</p>
   *
   * <p>Absent ou `ACTIVE` : rien ne change.</p>
   */
  referenceState?: string | null;
}

export interface PostReferenceCardModel {
  /** Le type retenu, après prise en compte de la cible culturelle. */
  kind: PostReferenceKind;
  /** Nom d'icône Feather. */
  icon: string;
  /** « Voir la recette », « Voir le lieu »… */
  action: string;
  /** Le titre figé, ou null : la carte montre alors le libellé du type seul. */
  title: string | null;
  /** Le libellé du type, toujours présent : « Recette », « Lieu »… */
  typeLabel: string;
  /** La destination, ou null quand l'élément n'est pas joignable. */
  href: string | null;
  /** Vrai quand rien ne peut être ouvert : carte sans action. */
  unavailable: boolean;
  /** Ce que la carte dit à la place du titre quand l'élément est introuvable. */
  unavailableLabel: string;
  /**
   * Vrai quand l'élément associé est annulé (T2-D 5.2).
   *
   * <p>La carte reste affichée, dit « Événement annulé » et n'ouvre rien.</p>
   */
  cancelled: boolean;
}

/** Ce que dit la carte d'un événement annulé. */
export const CANCELLED_EVENT_LABEL = translateIn('fr', 'reference.cancelled');

/** Icône et route utilisée comme clé de traduction, par type. */
const KINDS: Record<PostReferenceKind, { icon: string; route: string }> = {
  PLACE: { icon: 'map-pin', route: 'place' },
  EVENT: { icon: 'calendar', route: 'event' },
  ARTWORK: { icon: 'image', route: 'artwork' },
  ARTISAN: { icon: 'tool', route: 'artisan' },
  CULTURE_CHALLENGE: { icon: 'award', route: 'challenge' },
  LANGUAGE_LESSON: { icon: 'book-open', route: 'language_lesson' },
  CULTURE_CONTENT: { icon: 'book', route: 'culture' },
};

/** Un contenu culturel précisé par sa cible : un proverbe, une recette. */
const TARGETS: Record<PostCulturalTarget, { icon: string; route: string }> = {
  PROVERB: { icon: 'message-square', route: 'proverb' },
  RECIPE: { icon: 'coffee', route: 'recipe' },
};

function normalize(value?: string | null): string | null {
  const text = typeof value === 'string' ? value.trim().toUpperCase() : '';
  return text ? text : null;
}

/** Les types proposés par l'étape « Associer à », dans l'ordre d'affichage. */
export const ASSOCIABLE_KINDS: readonly { key: string; route: string; icon: string }[] = [
  { key: 'PLACE', route: KINDS.PLACE.route, icon: KINDS.PLACE.icon },
  { key: 'EVENT', route: KINDS.EVENT.route, icon: KINDS.EVENT.icon },
  { key: 'RECIPE', route: TARGETS.RECIPE.route, icon: TARGETS.RECIPE.icon },
  { key: 'PROVERB', route: TARGETS.PROVERB.route, icon: TARGETS.PROVERB.icon },
  { key: 'ARTWORK', route: KINDS.ARTWORK.route, icon: KINDS.ARTWORK.icon },
  { key: 'ARTISAN', route: KINDS.ARTISAN.route, icon: KINDS.ARTISAN.icon },
  { key: 'CULTURE_CHALLENGE', route: KINDS.CULTURE_CHALLENGE.route, icon: KINDS.CULTURE_CHALLENGE.icon },
  { key: 'LANGUAGE_LESSON', route: KINDS.LANGUAGE_LESSON.route, icon: KINDS.LANGUAGE_LESSON.icon },
];

/**
 * Ce que la carte doit montrer, ou `null` quand il n'y a rien à montrer.
 *
 * <p>`null` pour une publication sans association (`NONE`, type absent) : aucune
 * carte n'est dessinée. Une association dont l'identifiant manque, ou dont le
 * type n'a pas de destination, rend une carte `unavailable` — visible, sans
 * action, parce que la publication, elle, annonce bien un lien.</p>
 */
export function postReferenceCard(input: PostReferenceInput, language: AppLanguage = 'fr'): PostReferenceCardModel | null {
  const rawType = normalize(input.referenceType);
  if (!rawType || rawType === 'NONE') return null;
  if (!(rawType in KINDS)) return null;
  const kind = rawType as PostReferenceKind;

  // Une cible culturelle précise le contenu : un proverbe et une recette ont
  // chacun leur écran, et leur propre libellé.
  const target = normalize(input.targetType);
  const refined = kind === 'CULTURE_CONTENT' && target && target in TARGETS
    ? TARGETS[target as PostCulturalTarget]
    : KINDS[kind];

  const id = typeof input.referenceId === 'string' && input.referenceId.trim()
    ? input.referenceId.trim()
    : (typeof input.targetId === 'string' && input.targetId.trim() ? input.targetId.trim() : null);

  const route = id ? resolveResourceRoute({ type: refined.route, id }) : { href: null };
  /*
   * T2-C 2.4, puis 3b D3 : une SORTIE mène à son groupe, un événement à sa page.
   *
   * <p>La décision vient désormais de `activityActionFor`, partagée avec le fil
   * et le profil. Cette ligne appliquait DÉJÀ la bonne règle — seul un `OUTING`
   * explicite mène au groupe — mais elle la réécrivait pour son compte, et le
   * fil, lui, en appliquait une autre. C'est cette divergence qui a produit
   * « Accéder au groupe » sur un événement.</p>
   *
   * <p><strong>AP 2.3.</strong> Le libellé vient maintenant de la règle, sans
   * être réécrit ici. La carte n'a jamais ouvert le groupe — sa destination est
   * et reste la page de l'activité — mais elle en portait le libellé, et promettre
   * « Accéder au groupe » à un non-membre est exactement le refus 403 observé sur
   * la sortie 685c627f. Comme la carte ne connaît pas l'appartenance, une sortie
   * y porte « Rejoindre la sortie » et un événement « Voir l'événement ».</p>
   */
  const activity = kind === 'EVENT' ? activityActionFor(input.activityKind, undefined, language) : null;
  const action = activity?.label ?? translateIn(language, `reference.${refined.route}.action`);
  const title = typeof input.referenceTitle === 'string' && input.referenceTitle.trim()
    ? input.referenceTitle.trim()
    : null;

  /*
   * T2-D 5.2. Un événement annulé : la carte reste, mais elle n'ouvre plus rien.
   *
   * `unavailable` est réutilisé à dessein — c'est déjà l'état « carte sans
   * action » — et seul le libellé change. Mener à la page d'un événement annulé
   * serait une fausse promesse, et faire disparaître la carte effacerait ce que
   * la publication annonce.
   */
  const cancelled = normalize(input.referenceState) === 'CANCELLED';

  return {
    kind,
    icon: refined.icon,
    action,
    typeLabel: translateIn(language, `reference.${refined.route}.type`),
    title,
    href: cancelled ? null : route.href,
    unavailable: cancelled || !route.href,
    unavailableLabel: translateIn(language, cancelled ? 'reference.cancelled' : 'reference.unavailable'),
    cancelled,
  };
}
