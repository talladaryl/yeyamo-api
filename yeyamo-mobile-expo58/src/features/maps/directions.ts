import { Alert, Linking, Platform } from 'react-native';

/**
 * Ouvrir un itineraire dans l'application de cartes du telephone.
 *
 * <p>Remplace le calcul d'itineraire cote serveur, qui passait par une API
 * payante (`GET /places/directions` et `POST /maps/route`). Deleguer au
 * telephone coute zero appel facture, rend le trafic en temps reel, la voix,
 * les modes de transport et le recalcul en route — tout ce qu'une polyligne
 * tracee sur une carte immobile ne donnait pas.</p>
 *
 * <p>Apple Maps sur iOS, Google Maps sur Android, conformement a la decision
 * de X6. Chaque plateforme a un schema natif et un repli web, parce qu'un
 * schema natif echoue si l'application de cartes a ete desinstallee.</p>
 */

export type DirectionsTarget = {
  latitude: number;
  longitude: number;
  /** Le nom du lieu, affiche comme libelle de la destination. */
  label?: string;
};

/** Vrai quand la coordonnee est utilisable comme destination. */
function isUsable({ latitude, longitude }: DirectionsTarget): boolean {
  return Number.isFinite(latitude) && Number.isFinite(longitude)
    && Math.abs(latitude) <= 90 && Math.abs(longitude) <= 180;
}

/**
 * Les deux adresses a essayer, dans l'ordre : le schema natif, puis le web.
 *
 * <p>Le libelle est encode : un nom comme « Chez Mado, Douala » casserait
 * l'adresse sans cela.</p>
 */
function candidates(target: DirectionsTarget): string[] {
  const { latitude, longitude, label } = target;
  const point = `${latitude},${longitude}`;
  const name = label?.trim() ? encodeURIComponent(label.trim()) : '';

  if (Platform.OS === 'ios') {
    return [
      `maps://?daddr=${point}${name ? `&q=${name}` : ''}`,
      `https://maps.apple.com/?daddr=${point}${name ? `&q=${name}` : ''}`,
    ];
  }
  return [
    `google.navigation:q=${point}`,
    `https://www.google.com/maps/dir/?api=1&destination=${point}`,
  ];
}

/**
 * Ouvre l'itineraire, ou explique pourquoi ce n'est pas possible.
 *
 * @returns vrai si une application de cartes a bien ete ouverte
 */
export async function openDirections(target: DirectionsTarget): Promise<boolean> {
  if (!isUsable(target)) {
    Alert.alert('Itinéraire indisponible', "La position de ce lieu n'est pas connue.");
    return false;
  }

  for (const url of candidates(target)) {
    try {
      // `canOpenURL` repond faux pour un schema non declare dans
      // `LSApplicationQueriesSchemes` sur iOS : l'ouverture est donc tentee
      // directement, et c'est son echec qui fait passer au repli.
      await Linking.openURL(url);
      return true;
    } catch {
      // Adresse suivante.
    }
  }

  Alert.alert('Itinéraire indisponible', "Impossible d'ouvrir l'application de cartes.");
  return false;
}
