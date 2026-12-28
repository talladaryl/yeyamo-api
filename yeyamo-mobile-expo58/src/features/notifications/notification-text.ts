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
export const UNKNOWN_NOTIFICATION = {
  title: 'Nouvelle activité',
  body: 'Vous avez une nouvelle activité sur YeYamo.',
} as const;

/**
 * Les textes de repli, par type — les mêmes que `V16__human_notification_templates.sql`.
 *
 * <p>Seuls les dix-neuf types qui n'avaient pas de modèle figurent ici : ce sont
 * les seuls dont une notification stockée peut porter un code brut. Pour tout le
 * reste, le serveur a toujours envoyé une phrase, et un type absent de cette
 * table retombe sur {@link UNKNOWN_NOTIFICATION}.</p>
 */
const LABELS: Readonly<Record<string, { title: string; body: string }>> = {
  BOOKING_CONFIRMED: {
    title: 'Réservation confirmée',
    body: 'C’est confirmé. Votre réservation est bien enregistrée, bon séjour !',
  },
  BOOKING_CANCELLED: {
    title: 'Réservation annulée',
    body: 'Votre réservation a été annulée. Vous pouvez en choisir une autre quand vous voulez.',
  },
  BOOKING_COMPLETED: {
    title: 'Séjour terminé',
    body: 'Merci d’avoir réservé avec YeYamo. Racontez-nous comment c’était.',
  },
  EVENT_REGISTRATION_RECEIVED: {
    title: 'Nouvelle inscription',
    body: 'Une nouvelle inscription vient d’arriver sur votre événement.',
  },
  EVENT_REGISTRATION_CANCELLED: {
    title: 'Inscription annulée',
    body: 'Une inscription à votre événement a été annulée.',
  },
  EVENT_INVITATION: {
    title: 'Invitation à un événement',
    body: 'Une invitation vous attend. Jetez-y un œil.',
  },
  EVENT_CANCELLED: {
    title: 'Événement annulé',
    body: 'L’organisateur a annulé cet événement. Désolé pour le changement.',
  },
  EVENT_COMPLETED: {
    title: 'Événement terminé',
    body: 'Merci d’y avoir participé. À bientôt pour le prochain.',
  },
  CULTURE_CONTRIBUTION_APPROVED: {
    title: 'Contribution publiée',
    body: 'Votre contribution est en ligne. Merci de faire vivre la culture camerounaise.',
  },
  CULTURE_CONTRIBUTION_REJECTED: {
    title: 'Contribution non retenue',
    body: 'Votre contribution n’a pas été retenue cette fois. N’hésitez pas à en proposer une autre.',
  },
  TRANSLATION_VERIFIED: {
    title: 'Traduction validée',
    body: 'Votre traduction a été vérifiée et publiée. Merci !',
  },
  CHALLENGE_STARTED: {
    title: 'Défi commencé',
    body: 'Votre défi est lancé. Bonne chance !',
  },
  CHALLENGE_RESULT: {
    title: 'Résultat du défi',
    body: 'Votre résultat est disponible. Venez le découvrir.',
  },
  ARTWORK_LIKED: {
    title: 'Une œuvre a plu',
    body: 'Une de vos œuvres vient de recevoir un j’aime.',
  },
  ARTWORK_SOLD: {
    title: 'Œuvre vendue',
    body: 'Félicitations, une de vos œuvres a trouvé preneur.',
  },
  ARTWORK_ORDER_CREATED: {
    title: 'Nouvelle commande',
    body: 'Vous avez reçu une commande. Préparez-la quand vous voulez.',
  },
  ARTWORK_ORDER_UPDATED: {
    title: 'Commande mise à jour',
    body: 'Le suivi de votre commande a changé.',
  },
  ARTISAN_FOLLOWED: {
    title: 'Nouvel abonné',
    body: 'Votre travail a un nouvel abonné.',
  },
  AUTHENTICITY_VERIFIED: {
    title: 'Authenticité vérifiée',
    body: 'Votre authenticité a été vérifiée. Le badge est visible sur votre profil.',
  },
};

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
): { title: string; body: string } {
  const label = (type && LABELS[type]) || UNKNOWN_NOTIFICATION;
  const bodyIsTechnical = looksTechnical(body);
  return {
    title: bodyIsTechnical || looksTechnical(title) ? label.title : (title as string).trim(),
    body: bodyIsTechnical ? label.body : (body as string).trim(),
  };
}
