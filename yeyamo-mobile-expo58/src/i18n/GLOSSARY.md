# Glossaire YeYamo — français ⇄ anglais

Ce fichier est la **référence unique** des termes de l'interface. Un mot qui y
figure se traduit toujours de la même façon, dans tous les écrans. Le harnais
`_test_glossary_respected.js` le vérifie sur les dictionnaires.

## Les termes

| Français | English |
|---|---|
| Explorer | Explore |
| Fil | Feed |
| Lieu, lieux | Place, places |
| Établissement | Venue |
| Événement | Event |
| Offre | Offer |
| Réservation | Booking |
| Billet | Ticket |
| Partenaire | Partner |
| Aventure | Adventure |
| Planning | Plan |
| Story | Story |
| à régler sur place | to pay on site |
| Région | Region |
| Arrondissement | Subdivision |
| Tableau de bord | Dashboard |
| Spectateurs uniques | Unique viewers |
| Entrées scannées | Scanned entries |
| Créateur, artisan | Creator, maker |
| Œuvre | Artwork |
| Leçon | Lesson |
| Proverbe | Proverb |
| Défi | Challenge |
| Recette | Recipe |
| Pas à pas | Step by step |
| Favori (action) | Save |
| Transmission | Transmission |

## Ce qui ne se traduit JAMAIS

- **YeYamo** — le nom du produit.
- **FCFA** — le code de la monnaie, dans les deux langues.
- **Les noms propres** : noms de lieux, d'événements, d'utilisateurs.
- **Les noms de ville** : Yaoundé, Douala, Édéa, Ngaoundéré… avec leurs accents.

## Les noms de région : le serveur décide, pas le mobile

Les dix régions du Cameroun portent un nom officiel dans chaque langue, et
`country-config-service` les renvoie déjà : `AdministrativeAreaDto` porte
`localizedNames`, et `V4__seed_cameroon_administrative_structure.sql:14-23` les
sème (`{"fr": "Extrême-Nord", "en": "Far North"}`).

**Aucune clé de dictionnaire pour les régions.** Le mobile lit
`localizedNames[language] ?? name`, par le seul utilitaire
`areaName(area, language)`. Les dupliquer ici figerait dix noms dans deux
fichiers de plus, et ferait diverger le mobile du serveur.

> **Dette connue (T4)** : la base sème `Northwest` et `Southwest`, alors que les
> noms constitutionnels sont `North-West` et `South-West`. Une migration a été
> signalée, elle n'est pas autorisée.

## Les règles d’écriture

1. **Un anglais naturel**, pas du mot à mot. « Bon retour sur YeYamo ! » devient
   « Welcome back to YeYamo! », pas « Good return on YeYamo! ».
2. **Les interpolations sont identiques** dans les deux langues : `{{count}}`,
   `{{name}}`. Une clé qui perd son interpolation en anglais est un défaut, et le
   harnais des dictionnaires le refuse.
3. **Les pluriels passent par `key.one` et `key.other`.** « 1 personne » et
   « 3 personnes », « 1 person » et « 3 people ». Zéro prend la forme `other`.
4. **Les clés sont nommées par DOMAINE**, jamais par leur texte :
   `booking.status.confirmed`, et non `reservationConfirmee`.
5. **Les montants** : « 7 500 FCFA » en français, « 7,500 FCFA » en anglais. Le
   séparateur change, le code de monnaie non.
6. **Les dates** : « sam. 2 janv. 2027 à 10:00 » et « Sat, Jan 2, 2027 at 10:00 »,
   toujours à l'heure de Douala, par `format.ts` et jamais par `Intl`.
