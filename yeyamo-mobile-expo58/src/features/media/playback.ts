/**
 * CP 1.2 — la regle unique de lecture video de YeYamo.
 *
 * <p>Constat qui a motive ce fichier : une video du fil continuait de rendre son
 * SON, en boucle, apres qu'on avait defile jusqu'a une publication image, change
 * d'onglet ou ouvert un profil. Chaque lecteur decidait seul s'il devait jouer,
 * et certains ne decidaient jamais de s'arreter.</p>
 *
 * <p>Ce module ne depend ni de React ni de react-native : c'est de la logique
 * pure, donc verifiable par le harnais. Les branchements React vivent dans
 * {@link ../media/usePlayback}.</p>
 */

/**
 * Ce qu'un lecteur doit savoir faire pour etre gere ici.
 *
 * <p>`VideoPlayer` d'expo-video satisfait cette forme, mais le controleur
 * n'importe pas expo-video : un double de test suffit.</p>
 */
export type PlaybackTarget = {
  play: () => void;
  pause: () => void;
};

/**
 * Le seuil de visibilite a partir duquel une publication du fil joue.
 *
 * <p>60 % et non 50 : a 50 %, deux publications a demi visibles satisfont toutes
 * les deux le seuil pendant un defilement lent, et deux lecteurs demarrent tour
 * a tour.</p>
 */
export const FEED_VISIBILITY_THRESHOLD_PERCENT = 60;

/** Vrai quand la part visible atteint le seuil du fil. */
export function isVisibleEnough(percentVisible: number): boolean {
  if (!Number.isFinite(percentVisible)) return false;
  return percentVisible >= FEED_VISIBILITY_THRESHOLD_PERCENT;
}

/** Tout ce qui entre dans la decision de jouer. Aucune autre entree. */
export type PlaybackConditions = {
  /** Il y a bien une video attachee a cet emplacement. */
  hasSource: boolean;
  /** La carte est visible a {@link FEED_VISIBILITY_THRESHOLD_PERCENT} au moins,
   *  ou la page est celle que le carrousel montre. */
  isVisible: boolean;
  /** L'ecran qui porte le lecteur a le focus de la navigation. */
  isScreenFocused: boolean;
  /** L'application est au premier plan (AppState === 'active'). */
  appIsActive: boolean;
  /** Une feuille, une modale ou une visionneuse recouvre le lecteur. */
  isCovered?: boolean;
  /** L'utilisateur a mis cette carte en pause d'un appui. */
  manuallyPaused?: boolean;
};

/**
 * La decision, et la seule.
 *
 * <p>Chaque condition est bloquante : il suffit qu'une seule soit fausse pour
 * que la lecture s'arrete. L'ordre n'a pas d'importance pour le resultat, il est
 * choisi pour se lire de la cause la plus generale a la plus locale.</p>
 */
export function shouldVideoPlay(conditions: PlaybackConditions): boolean {
  if (!conditions.hasSource) return false;
  if (!conditions.appIsActive) return false;
  if (!conditions.isScreenFocused) return false;
  if (conditions.isCovered === true) return false;
  if (!conditions.isVisible) return false;
  if (conditions.manuallyPaused === true) return false;
  return true;
}

/**
 * Un lecteur libere leve a la moindre commande. Ca arrive legitimement : le
 * demontage libere l'objet natif, et une mise en pause peut arriver juste apres.
 * Le controleur ne doit jamais faire tomber l'ecran pour autant.
 */
function quietly(action: () => void): void {
  try {
    action();
  } catch {
    // Lecteur deja libere : il ne joue plus, l'intention est satisfaite.
  }
}

/**
 * Le registre des lecteurs, et la garantie qu'un seul joue.
 *
 * <p>La classe est exportee pour que le harnais puisse en instancier une par
 * scenario ; l'application n'utilise que {@link videoPlayback}.</p>
 */
export class VideoPlaybackController {
  private readonly targets = new Map<string, PlaybackTarget>();

  private active: string | null = null;

  /** Declare un lecteur. Un meme identifiant remplace l'inscription precedente. */
  register(key: string, target: PlaybackTarget): void {
    this.targets.set(key, target);
  }

  /**
   * Oublie un lecteur, APRES l'avoir mis en pause.
   *
   * <p>C'est le point qui manquait : au demontage, expo-video libere l'objet
   * natif, mais rien ne garantissait que la lecture etait arretee avant. Un
   * lecteur en boucle pouvait survivre a l'ecran qui le portait.</p>
   */
  unregister(key: string): void {
    const target = this.targets.get(key);
    this.targets.delete(key);
    if (this.active === key) this.active = null;
    if (target) quietly(() => target.pause());
  }

  /**
   * Reclame la lecture pour ce lecteur : tous les autres s'arretent d'abord.
   *
   * <p>On met en pause AVANT de jouer, et non l'inverse : deux pistes audio ne
   * se superposent alors jamais, meme le temps d'une image.</p>
   */
  claim(key: string): void {
    this.targets.forEach((target, registered) => {
      if (registered !== key) quietly(() => target.pause());
    });
    this.active = key;
    const target = this.targets.get(key);
    if (target) quietly(() => target.play());
  }

  /** Met ce lecteur en pause sans toucher aux autres. */
  release(key: string): void {
    if (this.active === key) this.active = null;
    const target = this.targets.get(key);
    if (target) quietly(() => target.pause());
  }

  /** Arrete tout. Sert au passage en arriere-plan de l'application. */
  pauseAll(): void {
    this.targets.forEach((target) => quietly(() => target.pause()));
    this.active = null;
  }

  /** L'identifiant du lecteur qui joue, ou null. Pour les tests et les traces. */
  activeKey(): string | null {
    return this.active;
  }

  /** Le nombre de lecteurs inscrits. Pour prouver l'absence de fuite. */
  registeredCount(): number {
    return this.targets.size;
  }
}

/** Le controleur de l'application. Un seul, pour tous les ecrans. */
export const videoPlayback = new VideoPlaybackController();
