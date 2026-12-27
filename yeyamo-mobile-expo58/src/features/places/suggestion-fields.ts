/**
 * AP 2.2 — Quelle étape ouvrir quand le serveur refuse un champ précis.
 *
 * <p><strong>Le défaut corrigé.</strong> Les trois refus observés en production
 * sur la suggestion d'un lieu — « Hôtel Mont Fébé, Yaoundé », « Rond-point
 * Deido, Douala », « Carrefour Warda » — n'avaient RIEN à voir avec le texte de
 * l'adresse : `PlaceSuggestionRequest.address` est un simple
 * {@code @NotBlank @Size(max = 500)}, et il est passé à chaque fois. C'est
 * `PlaceSuggestionService.validateGeography` qui rejetait un IDENTIFIANT
 * administratif inconnu de country-service — zone, ville ou localité — en
 * renvoyant {@code INVALID_LOCATION} sans jamais dire lequel. L'application
 * traduisait ce code par « Cette adresse n'est pas valide. »
 * (`errors.ts:385`) : l'explorateur corrigeait donc le seul champ qui n'avait
 * aucun problème, et renvoyait exactement la même suggestion.</p>
 *
 * <p><strong>Ce qui change.</strong> Le serveur nomme maintenant le champ fautif
 * dans {@code details[].field} (`ApiException.getDetails`), que
 * `normalizeApiError` range déjà dans `fieldErrors` pour un 400. Cette table dit
 * à quelle ÉTAPE appartient chaque champ, et sous quel nom il est affiché — pour
 * que le bandeau d'erreur mène là où la correction se fait, et nulle part
 * ailleurs.</p>
 *
 * <p>Aucune règle de validation n'est réécrite ici : le serveur fait foi. On ne
 * fait que router son verdict.</p>
 */

/** Les quatre écrans du parcours « Suggérer un lieu », dans leur ordre. */
export type SuggestionStepRoute =
  | '/(create)/suggest-place-step1'
  | '/(create)/suggest-place-step2'
  | '/(create)/suggest-place-details';

export type SuggestionFieldTarget = {
  /** L'écran à ouvrir pour corriger ce champ. */
  route: SuggestionStepRoute;
  /** Le nom de l'étape, tel que la carte de relecture le porte. */
  step: string;
  /** Le nom du champ, tel que l'explorateur le voit à l'écran. */
  field: string;
};

/**
 * Les champs que place-service peut nommer, et où ils se corrigent.
 *
 * <p>Les clés sont celles du serveur, mot pour mot : les trois identifiants
 * géographiques viennent de `validateGeographyField`, les autres de la
 * validation de `PlaceSuggestionRequest`. Une clé absente de cette table n'est
 * pas une erreur — elle rend simplement `null`, et le bandeau reste générique
 * plutôt que de mentir sur une étape.</p>
 */
const FIELDS: Readonly<Record<string, SuggestionFieldTarget>> = {
  name: { route: '/(create)/suggest-place-step1', step: 'Le lieu', field: 'Nom' },
  category: { route: '/(create)/suggest-place-step1', step: 'Le lieu', field: 'Catégorie' },
  categoryId: { route: '/(create)/suggest-place-step1', step: 'Le lieu', field: 'Catégorie' },
  countryCode: { route: '/(create)/suggest-place-step2', step: 'Localisation', field: 'Pays' },
  administrativeAreaId: { route: '/(create)/suggest-place-step2', step: 'Localisation', field: 'Zone administrative' },
  cityId: { route: '/(create)/suggest-place-step2', step: 'Localisation', field: 'Ville' },
  localityId: { route: '/(create)/suggest-place-step2', step: 'Localisation', field: 'Localité' },
  address: { route: '/(create)/suggest-place-step2', step: 'Localisation', field: 'Adresse' },
  latitude: { route: '/(create)/suggest-place-step2', step: 'Localisation', field: 'Position' },
  longitude: { route: '/(create)/suggest-place-step2', step: 'Localisation', field: 'Position' },
  description: { route: '/(create)/suggest-place-details', step: 'Détails', field: 'Description' },
};

/** Où se corrige ce champ, ou `null` quand le serveur nomme un champ inconnu. */
export function suggestionFieldTarget(field: string | null | undefined): SuggestionFieldTarget | null {
  if (typeof field !== 'string') return null;
  const key = field.trim();
  if (!key) return null;
  return FIELDS[key] ?? null;
}

export type SuggestionSubmissionProblem = {
  /** Le message affiché : celui du serveur quand il nomme un champ. */
  message: string;
  /** L'étape à rouvrir, quand elle est connue. */
  target: SuggestionFieldTarget | null;
};

/**
 * Le bandeau d'erreur de la relecture : son texte, et où il mène.
 *
 * <p>Le message du serveur est préféré au message générique UNIQUEMENT quand il
 * porte sur un champ que l'on sait placer. Sinon on garde la traduction du code,
 * parce qu'un texte serveur sans destination ne vaut pas mieux qu'elle.</p>
 *
 * <p>Un seul champ est montré, le premier que l'on sait placer, dans l'ordre de
 * la table : ouvrir deux étapes à la fois n'a pas de sens, et le serveur refuse
 * de toute façon au premier champ fautif.</p>
 */
export function suggestionSubmissionProblem(
  fallbackMessage: string,
  fieldErrors?: Readonly<Record<string, string>> | null,
): SuggestionSubmissionProblem {
  const entries = Object.entries(fieldErrors ?? {});
  for (const key of Object.keys(FIELDS)) {
    const match = entries.find(([field]) => field.trim() === key);
    if (!match) continue;
    const target = FIELDS[key];
    const serverMessage = match[1]?.trim();
    return {
      message: serverMessage ? serverMessage : fallbackMessage,
      target,
    };
  }
  return { message: fallbackMessage, target: null };
}
