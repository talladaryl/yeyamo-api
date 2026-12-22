import { Redirect } from 'expo-router';

/**
 * CP 4.2. L'ancienne maquette de création d'offre, devenue une redirection.
 *
 * <p>Cet écran n'appelait aucune API : il n'écrivait que dans `usePartnerStore`,
 * et refusait de publier hors mode démonstration — « La publication d'offres
 * n'est pas disponible dans cette version de l'application ». C'est ce message
 * que Daryl a rencontré.</p>
 *
 * <p>Le vrai écran existait déjà, `(partner-dashboard)/offers/create`, branché sur
 * `useCreateOffer`. « Créer un événement » avait été migré vers l'espace
 * partenaire, « Créer une offre » avait été oublié en chemin.</p>
 *
 * <p>Une redirection plutôt qu'une suppression : un lien profond vers
 * `/(partner)/offer` existe peut-être encore, dans une notification ou un
 * raccourci, et il doit mener à l'écran qui fonctionne.</p>
 */
export default function PartnerOfferScreen() {
  return <Redirect href="/(partner-dashboard)/offers/create" />;
}
