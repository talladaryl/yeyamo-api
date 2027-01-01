import fr from '@/i18n/locales/fr.json';
import en from '@/i18n/locales/en.json';
import type { AppLanguage } from '@/features/language/language.mapping';
/**
 * AP 3.1 — plus aucun code brut à l'écran, même pour les notifications déjà
 * enregistrées.
 *
 * <p><strong>Le défaut, côté serveur.</strong> `JpaTemplateAdapter.render`
 * retombe sur le modèle `default`, dont le corps est <code>{{message}}</code>, et
 * `EventNotificationPolicy.variables` posait `message = notificationType`. Les
 * dix-neuf types qui n'avaient pas de modèle affichaient donc leur CODE :
 * `BOOKING_CONFIRMED`, `EVENT_REGISTRATION_RECEIVED`, et les autres. La migration
 * V16 leur donne un texte, et `UnknownNotificationText` remplace le code par une
 * phrase pour tout type à venir.</p>
 *
 * <p><strong>Pourquoi ce module existe quand même.</strong> Le titre et le corps
 * sont rendus À L'ÉCRITURE et stockés dans la ligne de notification. Les
 * notifications déjà créées en production portent donc le code brut pour
 * toujours, et les corriger demanderait une migration sur la table
 * `notifications` — ce qui exige l'accord écrit de Daryl. Ce module les rattrape
 * à l'affichage, sans rien toucher en base : c'est ce qui rend l'écran propre dès
 * la prochaine ouverture de l'application, avant même le déploiement du serveur.</p>
 *
 * <p>Les textes français sont EXACTEMENT ceux de la migration V16, pour qu'une
 * ancienne notification et une nouvelle disent la même chose.</p>
 *
 * <p>Sans React : le harnais l'exerce directement.</p>
 */

/** Ce qu'on affiche quand le type lui-même est inconnu. */
export const UNKNOWN_NOTIFICATION = fr.notifications.templates.unknown;

/**
 * Vrai si ce texte est une chaîne de machine, pas une phrase.
 *
 * <p>Trois formes, et seulement celles-là :</p>
 * <ul>
 *   <li>un code en majuscules avec un tiret bas — `BOOKING_CONFIRMED` ;</li>
 *   <li>un type d'événement en points — `interaction.like.added` ;</li>
 *   <li>un texte vide, qui laisse une ligne blanche à l'écran.</li>
 * </ul>
 *
 * <p>Un titre légitime ne ressemble à aucune des trois. « YeYamo » n'en est pas
 * une : pas de tiret bas, pas de point, et c'est le titre voulu du modèle de
 * repli.</p>
 */
export function looksTechnical(value: string | null | undefined): boolean {
  const text = (value ?? '').trim();
  if (!text) return true;
  if (/^[A-Z][A-Z0-9]*(_[A-Z0-9]+)+$/.test(text)) return true;
  if (/^[a-z][a-z0-9]*(\.[a-z0-9_]+)+$/.test(text)) return true;
  return false;
}

/**
 * Le titre et le corps à afficher pour cette notification.
 *
 * <p><strong>La règle, et pourquoi elle porte sur le CORPS.</strong> Quand le
 * serveur ne trouve pas de modèle, il rend le modèle `default` : son corps est
 * <code>{{message}}</code>, donc le code brut, et son titre vaut « YeYamo ». Un
 * corps technique est donc le signe fiable que TOUTE la notification vient du
 * repli — le titre « YeYamo » qui l'accompagne ne dit rien non plus. Les deux
 * sont alors remplacés.</p>
 *
 * <p>Si seul le titre est technique, seul le titre est remplacé : le corps, lui,
 * porte peut-être une vraie phrase.</p>
 *
 * <p>Un texte que le serveur a bien rendu passe INTACT : ce module ne réécrit
 * jamais une phrase. C'est important — les modèles portent des variables déjà
 * remplies (le nom d'un événement, celui d'un lieu) et les écraser par un texte
 * générique ferait perdre de l'information.</p>
 */
export function notificationText(
  type: string | null | undefined,
  title: string | null | undefined,
  body: string | null | undefined,
  language: AppLanguage = 'fr',
): { title: string; body: string } {
  const templates = (language === 'en' ? en : fr).notifications.templates;
  const label = type && Object.prototype.hasOwnProperty.call(templates, type)
    ? templates[type as keyof typeof templates] : templates.unknown;
  const bodyIsTechnical = looksTechnical(body);
  return {
    title: bodyIsTechnical || looksTechnical(title) ? label.title : (title as string).trim(),
    body: bodyIsTechnical ? label.body : (body as string).trim(),
  };
}
