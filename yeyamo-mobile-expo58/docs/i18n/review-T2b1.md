# Relecture des traductions anglaises — T2B1

Généré par `scripts/tools/export-translation-review.js`, depuis la référence `94ea91b`.

**477 clés ajoutées**, **0 réécrites**, sur 978 au total.

Un astérisque marque un choix qui s’est joué entre deux tournures défendables :
la raison est donnée sous le tableau de son domaine. Les autres suivent le
glossaire sans arbitrage.

> Les noms propres, YeYamo, FCFA et les noms de ville ne figurent pas ici :
> ils ne se traduisent pas, et ils n’ont donc pas de clé.

## Les catégories de lieu, par leur code

Ces six slugs sont ceux que sème `place-service/V9__seed_core_place_categories.sql`.
**La liste de production reste à confirmer** par le `SELECT` donné au rapport :
un administrateur a pu en créer d'autres depuis. Tout code absent de ce tableau
s'affiche avec le **nom que le serveur en donne**, dans les deux langues, et non
avec du vide.

| Slug (clé de traduction) | Français | English | Icône |
|---|---|---|---|
| `hotel` | Hôtel | Hotel | `bed` |
| `restaurant` | Restaurant | Restaurant | `restaurant` |
| `culture` | Culture | Culture | `color-palette` |
| `loisir` | Loisir | Leisure | `sparkles` |
| `commerce` | Commerce | Shopping | `storefront` |
| `nature` | Nature | Nature | `leaf` |

Trois valeurs sont identiques des deux côtés — « Restaurant », « Culture »,
« Nature » s'écrivent pareil — et chacune porte sa raison dans la liste
d'exemptions de `_test_translation_dictionaries_complete.js`.

**Un changement d'affichage en français, que je signale.** Les cartes de lieu
disaient « Lieu culturel », « Lieu de loisir », « Site naturel », là où le rail
et le sélecteur disaient « Culture », « Loisir », « Nature ». Deux noms pour une
même catégorie, selon la surface. J'ai retenu le nom COURT, celui du serveur :
une carte de lieu lira désormais « Culture · Yaoundé ». Si vous préférez garder
les libellés longs, il faudra deux jeux de clés, et je les sépare.

## adventure

| Clé | Français | English |
|---|---|---|
| `adventure.actionFailedTitle` | Action impossible | Action failed |
| `adventure.activitiesLoading` | Chargement des activités… | Loading activities… |
| `adventure.activitiesUnavailable` | Les activités sont indisponibles. Réessayez plus tard. | Activities are unavailable. Try again later. |
| `adventure.afterStart` | Après le début | After the start |
| `adventure.allInterests` | Tous les intérêts | All interests |
| `adventure.amountPositive` | Saisissez un montant positif. | Enter a positive amount. |
| `adventure.availabilityConfirmed` | Disponibilité confirmée | Availability confirmed |
| `adventure.availabilityPending` | Disponibilité à confirmer | Availability to confirm |
| `adventure.budgetCap` | Définir votre plafond | Set your cap |
| `adventure.budgetCustom` | Montant personnalisé | Custom amount |
| `adventure.budgetExample` | Ex. 35000 | e.g. 35000 |
| `adventure.budgetFrom` | À partir de {{amount}} | From {{amount}} |
| `adventure.budgetHighest` | 50 000 et plus | 50,000 and up |
| `adventure.budgetLabel` | Budget * | Budget * |
| `adventure.budgetMax` | Maximum {{amount}} | Up to {{amount}} |
| `adventure.budgetMedium` | Intermédiaire | Mid-range |
| `adventure.budgetMediumRange` | 20 000 – 50 000 | 20,000 – 50,000 |
| `adventure.budgetPremium` | Premium | Premium |
| `adventure.budgetRange` | {{min}} – {{max}} | {{min}} – {{max}} |
| `adventure.budgetStandard` | Standard | Standard |
| `adventure.budgetStandardRange` | 5 000 – 20 000 | 5,000 – 20,000 |
| `adventure.budgetUnset` | Budget non précisé | No budget set |
| `adventure.cancelled` | Annulée | Cancelled |
| `adventure.country` | Pays | Country |
| `adventure.countryChoose` | Choisir un pays | Choose a country |
| `adventure.countryHint` | Ce choix ne modifie pas votre pays principal dans Explorer. | This choice does not change your main country in Explore. |
| `adventure.countryLoading` | Chargement des pays… | Loading countries… |
| `adventure.countryQuestion` | Dans quel pays partez-vous ? | Which country are you heading to? |
| `adventure.countryUnavailable` | Les pays ne sont pas disponibles. Réessayez plus tard. | Countries are unavailable. Try again later. |
| `adventure.create` | Créer une aventure | Create an adventure |
| `adventure.dailyPlan` | Planning quotidien | Daily plan |
| `adventure.dayByDay` | Préparez vos activités jour par jour | Plan your activities day by day |
| `adventure.dayNumber` | Jour {{n}} | Day {{n}} |
| `adventure.daysCount.one` | {{count}} jour | {{count}} day |
| `adventure.daysCount.other` | {{count}} jours | {{count}} days |
| `adventure.editInterests` | Modifier les centres d’intérêt | Edit interests |
| `adventure.end` | Fin | End |
| `adventure.endBeforeStart` | La fin doit être le même jour ou après le début. | The end must be on or after the start. |
| `adventure.endDate` | Date de fin | End date |
| `adventure.freeTime` | Heure libre | Any time |
| `adventure.freeTimeLower` | heure libre | any time |
| `adventure.interests` | Centres d’intérêt * | Interests * |
| `adventure.maxBudget` | Budget maximum | Maximum budget |
| `adventure.maxBudgetWithCurrency` | Budget maximum ({{currency}}) | Maximum budget ({{currency}}) |
| `adventure.myAdventure` | Mon aventure | My adventure |
| `adventure.newAdventure` | Nouvelle aventure | New adventure |
| `adventure.noAlternative` | Aucune autre proposition compatible n’est disponible pour le moment. | No other compatible suggestion is available right now. |
| `adventure.noAlternativeTitle` | Aucune alternative | No alternative |
| `adventure.noCompatibleActivity` | Aucune activité compatible n’a été trouvée avec cette configuration. | No compatible activity was found with this setup. |
| `adventure.noProposalToday` | Aucune proposition pour ce jour | No suggestion for this day |
| `adventure.notFound` | Aventure introuvable | Adventure not found |
| `adventure.noteworthy` | À noter | Worth knowing |
| `adventure.openRecommendation` | Ouvrir {title} | Open {title} |
| `adventure.paceHint` | Cette plage horaire servira à sélectionner les activités de chaque journée. | This time range will be used to pick each day’s activities. |
| `adventure.paceQuestion` | À quel rythme et avec qui ? | At what pace, and with whom? |
| `adventure.participantsLabel` | Participants * | Participants * |
| `adventure.partyAlone` | Pour vous seul(e) | Just you |
| `adventure.partyCouple` | À deux | As a couple |
| `adventure.partyCoupleLabel` | En couple | As a couple |
| `adventure.partyFamily` | Avec vos proches | With your family |
| `adventure.partyFamilyLabel` | En famille | With family |
| `adventure.partyFriendsLabel` | Entre amis | With friends |
| `adventure.partyGroup` | À plusieurs | As a group |
| `adventure.partySolo` | Solo | Solo |
| `adventure.period` | {{start}} au {{end}} | {{start}} to {{end}} |
| `adventure.planGone` | Ce planning est introuvable ou vous n’y avez plus accès. | This plan cannot be found, or you no longer have access to it. |
| `adventure.planLoading` | Chargement du planning… | Loading the plan… |
| `adventure.planSaved` | Planning enregistré | Plan saved |
| `adventure.previewFailed` | La prévisualisation n’a pas pu être générée. Réessayez. | The preview could not be generated. Try again. |
| `adventure.previewTitle` | Aperçu de mon aventure | My adventure preview |
| `adventure.priceUnknown` | Prix non communiqué | Price not provided |
| `adventure.saveFailed` | Le planning n’a pas pu être enregistré. Réessayez. | The plan could not be saved. Try again. |
| `adventure.saveFailedTitle` | Enregistrement impossible | Could not save |
| `adventure.savePlan` | Enregistrer le planning | Save the plan |
| `adventure.seeMyPlan` | Voir mon planning | See my plan |
| `adventure.seeMyPlans` | Consulter mes plannings | See my plans |
| `adventure.skipFailed` | La proposition n’a pas pu être ignorée. Réessayez. | The suggestion could not be skipped. Try again. |
| `adventure.skipHint` | Nous chercherons une alternative compatible. Il est possible qu’aucune alternative ne soit disponible. | We will look for a compatible alternative. There may not be one. |
| `adventure.skipProposal` | Ignorer cette proposition | Skip this suggestion |
| `adventure.skipQuestion` | Ignorer cette proposition ? | Skip this suggestion? |
| `adventure.start` | Début | Start |
| `adventure.startDate` | Date de début | Start date |
| `adventure.startNew` | Commencez une nouvelle aventure pour créer votre planning. | Start a new adventure to create your plan. |
| `adventure.title` | Aventures | Adventures |
| `adventure.titleWithCountry` | Aventure au {{country}}, {{period}} | {{country}} adventure, {{period}} |
| `adventure.titleWithoutCountry` | Aventure du {{period}} | Adventure, {{period}} |
| `adventure.unavailable` | Aventures indisponibles | Adventures unavailable |
| `adventure.unavailableMessage` | La préparation d’aventures n’est pas encore ouverte. Revenez bientôt. | Adventure planning is not open yet. Come back soon. |
| `adventure.unavailableStatus` | Indisponible | Unavailable |
| `adventure.whenHint` | Les deux dates sont incluses. Pour une aventure d’un jour, choisissez la même date. | Both dates are included. For a one-day adventure, pick the same date. |
| `adventure.whenQuestion` | Quand partez-vous ? | When are you going? |
| `adventure.widenBudget` | Élargir le budget | Widen the budget |
| `adventure.wishHint` | Choisissez les types d’activité et votre enveloppe de budget. | Choose the activity types and your budget range. |
| `adventure.wishQuestion` | Qu’avez-vous envie de faire ? | What would you like to do? |

## explore

| Clé | Français | English |
|---|---|---|
| `explore.catalog.allCategories` | Tous | All |
| `explore.catalog.challengeLabel` | Défi {title} | Challenge {title} |
| `explore.catalog.changeSpeed` | Changer la vitesse de lecture | Change the playback speed |
| `explore.catalog.contentsLoadFailed` | Ces contenus ne peuvent pas être chargés pour le moment. | This content cannot be loaded right now. |
| `explore.catalog.discoverLanguage` | Découvrir la langue {name} | Discover the {name} language |
| `explore.catalog.noContent` | Aucun contenu publié pour le moment. | Nothing published yet. |
| `explore.catalog.noResultInSelection` | Aucun résultat dans cette sélection. | No result in this selection. |
| `explore.catalog.participate` | Participer | Take part |
| `explore.catalog.pauseAudio` | Mettre l’audio en pause | Pause the audio |
| `explore.catalog.playAudio` | Lire l’audio | Play the audio |
| `explore.catalog.searchPlaceholder` | Rechercher… | Search… |
| `explore.culture.artisansSubtitle` | Art, artisanat et talents | Art, crafts and talent |
| `explore.culture.artisansTitle` | Artistes & Créateurs | Artists & Creators |
| `explore.culture.artworksSubtitle` | Créations, histoires et savoir-faire | Creations, stories and craftsmanship |
| `explore.culture.artworksTitle` | Œuvres | Artworks |
| `explore.culture.cuisineTitle` | Cuisine | Food |
| `explore.culture.discoverItem` | Découvrir {title} | Discover {title} |
| `explore.culture.headerSubtitle` | Choisissez un univers à découvrir. | Choose a world to explore. |
| `explore.culture.headerTitle` | Culture & Créateurs | Culture & Creators |
| `explore.culture.heritageSubtitle` | Langues, traditions et patrimoine | Languages, traditions and heritage |
| `explore.culture.heritageTitle` | Langues & Culture | Languages & Culture |
| `explore.culture.proverbsSubtitle` | Paroles, langues et sagesses | Sayings, languages and wisdom |
| `explore.culture.proverbsTitle` | Proverbes | Proverbs |
| `explore.culture.recipesSubtitle` | Recettes et savoir-faire culinaires | Recipes and culinary know-how |
| `explore.detail.addComment` | Ajouter un commentaire... | Add a comment... |
| `explore.detail.allFeminine` | Toutes | All |
| `explore.detail.alsoDiscover` | À découvrir aussi | Worth discovering too |
| `explore.detail.answerChallenge` | Répondre au défi | Take the challenge |
| `explore.detail.answerVisibleByRules` | Réponse visible selon les règles du défi. | Answer shown according to the challenge rules. |
| `explore.detail.artCategoryFallback` | Catégorie artistique | Art category |
| `explore.detail.artistUnavailable` | Artiste indisponible. | Artist unavailable. |
| `explore.detail.artworkUnavailable` | Cette œuvre est indisponible. | This artwork is unavailable. |
| `explore.detail.artworksCount.one` | {{count}} œuvre | {{count}} artwork |
| `explore.detail.artworksCount.other` | {{count}} œuvres | {{count}} artworks |
| `explore.detail.audioCommentTitle` | Le commentaire audio de l’artiste | The artist's audio note |
| `explore.detail.audioTranscript` | L’artiste raconte la signification, les matières et les gestes de création. | The artist tells the meaning, the materials and the gestures behind the work. |
| `explore.detail.buyArtwork` | Acheter cette œuvre | Buy this artwork |
| `explore.detail.challengeUnavailable` | Défi indisponible. | Challenge unavailable. |
| `explore.detail.commentsCount` | Commentaires ({count}) | Comments ({count}) |
| `explore.detail.contactArtist` | Contacter l’artiste | Message the artist |
| `explore.detail.contactFailed` | Impossible de contacter cet artisan pour le moment, réessayez plus tard. | This maker cannot be reached right now, try again later. |
| `explore.detail.contactFailedTitle` | Contact impossible | Cannot reach them |
| `explore.detail.contentNotAccessible` | Ce contenu n’est pas accessible. | This content is not accessible. |
| `explore.detail.craftArtwork` | Œuvre artisanale | Craft artwork |
| `explore.detail.creations` | Ses créations | Their creations |
| `explore.detail.creatorsFallback` | Créateurs | Creators |
| `explore.detail.creatorsUnavailable` | Les créateurs sont indisponibles. | Creators are unavailable. |
| `explore.detail.culturalContent` | Contenu culturel | Cultural content |
| `explore.detail.customOrdersAccepted` | Commandes personnalisées acceptées | Custom orders accepted |
| `explore.detail.demoAccount` | Compte démo | Demo account |
| `explore.detail.dimensionsLabel` | Dimensions | Dimensions |
| `explore.detail.disciplineSubtitle` | Artistes et artisans de cette discipline. | Artists and makers in this discipline. |
| `explore.detail.discoverArtwork` | Découvrir l’œuvre {title} | Discover the artwork {title} |
| `explore.detail.findArtistLabel` | Retrouver l’artiste | Find the artist |
| `explore.detail.howToFindArtist` | Comment retrouver l’artiste | How to find the artist |
| `explore.detail.joinFailed` | Impossible de rejoindre ce défi. Réessayez. | This challenge cannot be joined. Try again. |
| `explore.detail.joining` | Inscription… | Joining… |
| `explore.detail.languagesLabel` | Langues : {languages} | Languages: {languages} |
| `explore.detail.listenStory` | Écouter le récit de l’œuvre | Listen to the story of the work |
| `explore.detail.materialsLabel` | Matières | Materials |
| `explore.detail.moderatedAnswer` | La réponse sera modérée avant publication. | Your answer will be reviewed before it is published. |
| `explore.detail.noArtworkInCategory` | Aucune œuvre dans cette catégorie. | No artwork in this category. |
| `explore.detail.noCreationInCategory` | Aucune création dans cette catégorie. | No creation in this category. |
| `explore.detail.noCreatorInDiscipline` | Aucun créateur dans cette discipline. | No creator in this discipline. |
| `explore.detail.notProvided` | Non renseigné | Not provided |
| `explore.detail.notProvidedFeminine` | Non renseignées | Not provided |
| `explore.detail.onRequest` | Sur demande | On request |
| `explore.detail.ordersClosed` | Commandes fermées | Orders closed |
| `explore.detail.originLabel` | Origine | Origin |
| `explore.detail.otherCategory` | Autres | Other |
| `explore.detail.priceLabel` | Prix | Price |
| `explore.detail.productionTimeLabel` | Temps de création | Time to make |
| `explore.detail.respectBody` | Les règles et restrictions publiées par la communauté s’appliquent. | The rules and restrictions published by the community apply. |
| `explore.detail.respectTitle` | Contenu à consulter avec respect | Content to be viewed with respect |
| `explore.detail.seeArtistProfile` | Voir le profil de l’artiste | See the artist's profile |
| `explore.detail.seeArtistProfileHint` | Consultez le profil de l’artiste. | See the artist's profile. |
| `explore.detail.seeProfileOf` | Voir le profil de {name} | See {name}'s profile |
| `explore.detail.shareFailed` | Le menu de partage du téléphone n’a pas pu être ouvert. | The phone's share menu could not be opened. |
| `explore.detail.shareFailedTitle` | Partage impossible | Cannot share |
| `explore.detail.sold` | Vendue | Sold |
| `explore.detail.sourceAndVerification` | Source : {source} · Vérification : {status} | Source: {source} · Verification: {status} |
| `explore.detail.toDiscover` | À découvrir | Worth discovering |
| `explore.detail.translationPending` | La traduction détaillée sera disponible dès sa publication. | The full translation will be available once it is published. |
| `explore.detail.workshopAndCraft` | Atelier et savoir-faire | Workshop and craft |
| `explore.detail.workshopContactTitle` | Coordonnées de l’atelier | Workshop address |
| `explore.detail.yearsOfExperience.one` | {{count}} an d’expérience | {{count}} year of experience |
| `explore.detail.yearsOfExperience.other` | {{count}} ans d’expérience | {{count}} years of experience |
| `explore.feedback.interested` | Intéressé | Interested |
| `explore.feedback.interestedIn` | Intéressé par {title} | Interested in {title} |
| `explore.feedback.markInterested` | Ça m’intéresse | I’m interested |
| `explore.feedback.notInterested` | Pas intéressé | Not interested |
| `explore.feedback.notInterestedIn` | Pas intéressé par {title} | Not interested in {title} |
| `explore.filterSheet.allCategories` | Toutes les catégories | All categories |
| `explore.filterSheet.allRatings` | Toutes | All |
| `explore.filterSheet.allRegions` | Toutes les régions | All regions |
| `explore.filterSheet.category` | Catégorie | Category |
| `explore.filterSheet.chooseDate` | Choisir une date | Choose a date |
| `explore.filterSheet.date` | Date | Date |
| `explore.filterSheet.distance` | Distance | Distance |
| `explore.filterSheet.max` | Max | Max |
| `explore.filterSheet.maxDistance` | Max : {km} km | Max: {km} km |
| `explore.filterSheet.min` | Min | Min |
| `explore.filterSheet.minimumRating` | Note minimale | Minimum rating |
| `explore.filterSheet.price` | Prix | Price |
| `explore.filterSheet.region` | Région | Region |
| `explore.filterSheet.relevance` | Pertinence | Relevance |
| `explore.filterSheet.seeResults` | Voir les résultats | See the results |
| `explore.filterSheet.sortResults` | Trier les résultats | Sort the results |
| `explore.filterSheet.title` | Filtres | Filters |
| `explore.home.actionsHint` | Préparez une aventure ou contribuez avec un nouveau lieu. | Plan an adventure or contribute a new place. |
| `explore.home.actionsHintPlaceOnly` | Contribuez avec un nouveau lieu. | Contribute a new place. |
| `explore.home.basedOnPreferences` | Selon vos préférences et vos découvertes | Based on your preferences and what you have seen |
| `explore.home.bookableTables` | Tables et activités à réserver | Tables and activities to book |
| `explore.home.categories` | Catégories | Categories |
| `explore.home.categoriesUnavailable` | Catégories indisponibles | Categories unavailable |
| `explore.home.changeArea` | Changer de zone de découverte. Zone actuelle : {{area}} | Change the discovery area. Current area: {{area}} |
| `explore.home.chooseRegion` | Choisir une région | Choose a region |
| `explore.home.closeActions` | Fermer les actions Explorer | Close Explore actions |
| `explore.home.closeRegionPicker` | Fermer le choix de région | Close the region picker |
| `explore.home.createAdventure` | Créer une nouvelle aventure | Create a new adventure |
| `explore.home.createAdventureHint` | Choisissez vos dates, votre budget et vos centres d’intérêt. | Choose your dates, your budget and your interests. |
| `explore.home.createInExplore` | Créer dans Explorer | Create in Explore |
| `explore.home.createPlace` | Créer un lieu | Create a place |
| `explore.home.createPlaceHint` | Suggérez un lieu pour enrichir YeYamo. | Suggest a place to enrich YeYamo. |
| `explore.home.cultureAndCreators` | Culture et créateurs | Culture and creators |
| `explore.home.cultureSubtitle` | Histoires, œuvres et savoir-faire à transmettre | Stories, artworks and crafts worth passing on |
| `explore.home.discover` | Découvrir | Discover |
| `explore.home.discoverInCountry` | À découvrir dans votre pays | To discover in your country |
| `explore.home.discoverInRegion` | À découvrir dans {{region}} | To discover in {{region}} |
| `explore.home.discoverRegionNamed` | Découvrir la région {{region}} | Discover the {{region}} region |
| `explore.home.discoverThisRegion` | Découvrir cette région | Discover this region |
| `explore.home.doNotLimitToRegion` | Ne pas limiter Explorer à une région | Do not limit Explore to one region |
| `explore.home.experiences` | Expériences | Experiences |
| `explore.home.featured` | À la une | Featured |
| `explore.home.forYou` | Pour vous | For you |
| `explore.home.guidedActivities` | Activités guidées et ateliers | Guided activities and workshops |
| `explore.home.nearYou` | Près de vous | Near you |
| `explore.home.noCategory` | Aucune catégorie disponible | No category available |
| `explore.home.noContent` | Aucun contenu disponible pour le moment | No content available yet |
| `explore.home.noDetailScreen` | Ce type de découverte ne possède pas encore d’écran de détail dans l’application. | This kind of find does not have a detail screen in the app yet. |
| `explore.home.noOffer` | Aucune offre publiée pour le moment | No offer published yet |
| `explore.home.noPlace` | Aucun lieu publié pour le moment | No place published yet |
| `explore.home.noRegion` | Aucune région disponible pour le moment. | No region available right now. |
| `explore.home.offers` | Offres | Offers |
| `explore.home.openEvent` | Voir l’événement {{title}} | See the event {{title}} |
| `explore.home.openFilters` | Ouvrir les filtres | Open the filters |
| `explore.home.openLocationSettings` | Ouvrir les réglages de localisation | Open location settings |
| `explore.home.openMap` | Explorer sur la carte | Explore on the map |
| `explore.home.openOffer` | Ouvrir l’offre {title} | Open the {title} offer |
| `explore.home.openPlace` | Ouvrir le lieu {{name}} | Open the place {{name}} |
| `explore.home.personalizeNearby` | Personnalisez les découvertes près de vous | Tailor what you find near you |
| `explore.home.placeToConfirm` | Lieu à préciser | Place to confirm |
| `explore.home.placeToDiscover` | Lieu à découvrir | Place to discover |
| `explore.home.placesInCity` | Les lieux publiés à {{city}} | Places published in {{city}} |
| `explore.home.placesInRegion` | Les lieux à découvrir dans {{region}} | Places to discover in {{region}} |
| `explore.home.placesToDiscover` | Les lieux à découvrir dans votre pays | Places to discover in your country |
| `explore.home.regionSubtitle` | Découvrez ses lieux, ses événements et les histoires de sa communauté. | Discover its places, its events and the stories of its community. |
| `explore.home.regionsUnavailable` | Les régions sont indisponibles. Explorer reste disponible pour tout le pays. | Regions are unavailable. Explore still works for the whole country. |
| `explore.home.retry` | Réessayer | Try again |
| `explore.home.searchHint` | Lieux, culture, événements… | Places, culture, events… |
| `explore.home.searchInExplore` | Rechercher dans Explorer | Search in Explore |
| `explore.home.sectionUnavailable` | Cette section est momentanément indisponible. | This section is briefly unavailable. |
| `explore.home.seeAllOffers` | Voir toutes les offres | See all offers |
| `explore.home.seeAllPlaces` | Voir tous les lieux | See all places |
| `explore.home.seeExperiences` | Voir les expériences | See experiences |
| `explore.home.seeOnMap` | Voir sur la carte | See on the map |
| `explore.home.selectionFailed` | Impossible de charger cette sélection | This selection could not be loaded |
| `explore.home.settings` | Réglages | Settings |
| `explore.home.suggestionHidden` | Suggestion masquée | Suggestion hidden |
| `explore.home.title` | Explorer | Explore |
| `explore.home.trendingNow` | Les découvertes du moment | Trending now |
| `explore.home.trendingWhileWaiting` | Les découvertes du moment, en attendant vos recommandations | Trending now, while we build your recommendations |
| `explore.home.undoFailed` | Le feedback n’a pas pu être annulé. | The feedback could not be undone. |
| `explore.home.undoFailedTitle` | Annulation impossible | Cannot undo |
| `explore.home.undoHiding` | Annuler le masquage | Undo hiding |
| `explore.home.upcomingEvents` | Événements à venir | Upcoming events |
| `explore.home.upcomingEventsSubtitle` | Les prochains rendez-vous à ne pas manquer | The next dates not to miss |
| `explore.home.useMyPosition` | Utiliser ma position pour les lieux proches | Use my location for nearby places |
| `explore.home.useMyPositionHint` | Utilisez votre position pour voir les lieux les plus proches. | Use your location to see the closest places. |
| `explore.home.wholeCountry` | Tout le pays | The whole country |
| `explore.home.withinRadius` | Dans un rayon de {{km}} km autour de vous | Within {{km}} km of you |
| `explore.lessons.advanced` | Avancé | Advanced |
| `explore.lessons.beginner` | Débutant | Beginner |
| `explore.lessons.countryLanguagesSubtitle` | Langues et patrimoine du pays. | Languages and heritage of the country. |
| `explore.lessons.customizeQuiz` | Personnaliser le quiz | Set up the quiz |
| `explore.lessons.customizeQuizHint` | Choisissez votre niveau et le nombre de questions. | Pick your level and how many questions. |
| `explore.lessons.expectedAnswer` | Réponse attendue : {answer} | Expected answer: {answer} |
| `explore.lessons.goToQuiz` | Passer au quiz | Start the quiz |
| `explore.lessons.intermediate` | Intermédiaire | Intermediate |
| `explore.lessons.languageFallbackDescription` | Une langue vivante à découvrir avec ses locuteurs et ses contextes. | A living language to discover with its speakers and its settings. |
| `explore.lessons.languageHeader` | Langue | Language |
| `explore.lessons.languageUnavailable` | Cette langue est indisponible. | This language is unavailable. |
| `explore.lessons.languagesUnavailable` | Les langues sont indisponibles. | Languages are unavailable. |
| `explore.lessons.lessonDone` | Leçon terminée | Lesson complete |
| `explore.lessons.lessonMinutesLevel` | {minutes} min · Niveau {level} | {minutes} min · Level {level} |
| `explore.lessons.lessonUnavailable` | Leçon indisponible. | Lesson unavailable. |
| `explore.lessons.lessonsTitle` | Leçons | Lessons |
| `explore.lessons.levelLabel` | Niveau | Level |
| `explore.lessons.levelQuestionUpper` | NIVEAU {level} · QUESTION {number} | LEVEL {level} · QUESTION {number} |
| `explore.lessons.listenPronunciation` | Écouter la prononciation | Listen to the pronunciation |
| `explore.lessons.minutesLevelUpper` | {minutes} MIN · NIVEAU {level} | {minutes} MIN · LEVEL {level} |
| `explore.lessons.noLanguageForCountry` | Aucune langue publiée pour ce pays. | No language published for this country. |
| `explore.lessons.noLesson` | Aucune leçon disponible. | No lesson available. |
| `explore.lessons.noQuestion` | Aucune question disponible. | No question available. |
| `explore.lessons.phraseNumber` | PHRASE {number} | PHRASE {number} |
| `explore.lessons.progressSaved` | Votre progression officielle est enregistrée par YeYamo. | Your official progress is saved by YeYamo. |
| `explore.lessons.publishedLessonsCount.one` | {{count}} leçon publiée | {{count}} lesson published |
| `explore.lessons.publishedLessonsCount.other` | {{count}} leçons publiées | {{count}} lessons published |
| `explore.lessons.questionsLabel` | Questions | Questions |
| `explore.lessons.rightAnswer` | Bonne réponse ! | Correct! |
| `explore.lessons.seeLessons` | Voir les leçons | See the lessons |
| `explore.lessons.seeMyProgress` | Voir ma progression | See my progress |
| `explore.lessons.shortLessons` | Leçons courtes | Short lessons |
| `explore.lessons.traditionsSubtitle` | Rituels, fêtes, danses, chants et récits. | Rituals, festivals, dances, songs and stories. |
| `explore.lessons.traditionsTitle` | Traditions & patrimoine | Traditions & heritage |
| `explore.lists.activitiesLoadFailed` | Les activités ne peuvent pas être chargées pour le moment. | Activities cannot be loaded right now. |
| `explore.lists.africanCuisineTitle` | Cuisine africaine | African food |
| `explore.lists.artsLoadFailed` | Les arts ne peuvent pas être chargés pour le moment. | Arts cannot be loaded right now. |
| `explore.lists.artsTitle` | Arts | Arts |
| `explore.lists.artworksLoadFailed` | Les œuvres ne peuvent pas être chargées. | Artworks cannot be loaded. |
| `explore.lists.artworksSubtitle` | Créations, histoires et savoir-faire. | Creations, stories and craftsmanship. |
| `explore.lists.challengesLoadFailed` | Les défis ne peuvent pas être chargés pour le moment. | Challenges cannot be loaded right now. |
| `explore.lists.challengesTitle` | Défis culturels | Cultural challenges |
| `explore.lists.chooseCountry` | Choisissez un pays. | Choose a country. |
| `explore.lists.chooseCountryForCuisine` | Choisissez un pays pour découvrir sa cuisine. | Choose a country to discover its food. |
| `explore.lists.chooseDiscipline` | Choisissez une discipline artistique. | Choose an artistic discipline. |
| `explore.lists.chooseLanguage` | Choisissez une langue disponible. | Choose an available language. |
| `explore.lists.chooseTheme` | Choisissez un thème. | Choose a theme. |
| `explore.lists.contentUnavailableTitle` | Contenu indisponible | Content unavailable |
| `explore.lists.countriesUnavailable` | Les pays sont indisponibles. | Countries are unavailable. |
| `explore.lists.disciplinesUnavailable` | Les disciplines sont indisponibles. | Disciplines are unavailable. |
| `explore.lists.discoverCreators` | Découvrir les créateurs | Discover creators |
| `explore.lists.eventsLoadFailed` | Les événements ne peuvent pas être chargés pour le moment. | Events cannot be loaded right now. |
| `explore.lists.eventsNotInSearch` | Les événements ne figurent pas dans la recherche. | Events do not appear in search. |
| `explore.lists.eventsTitle` | Événements | Events |
| `explore.lists.experiencesTitle` | Expériences | Experiences |
| `explore.lists.inRegion` | dans {region} | in {region} |
| `explore.lists.nearMe` | Près de moi | Near me |
| `explore.lists.noArtCategory` | Aucune catégorie d'art publiée pour le moment. | No art category published yet. |
| `explore.lists.noArtwork` | Aucune œuvre disponible dans cette sélection. | No artwork available in this selection. |
| `explore.lists.noBookableActivity` | Aucune activité réservable pour le moment. | No bookable activity yet. |
| `explore.lists.noChallenge` | Aucun défi publié pour le moment. | No challenge published yet. |
| `explore.lists.noCountry` | Aucun pays disponible. | No country available. |
| `explore.lists.noCountryMatch` | Aucun pays ne correspond à cette recherche. | No country matches this search. |
| `explore.lists.noDetailPage` | La page de détail de ce type de contenu n’est pas encore disponible dans l’application. | The detail page for this kind of content is not available in the app yet. |
| `explore.lists.noDiscipline` | Aucune discipline publiée. | No discipline published. |
| `explore.lists.noEvent` | Aucun événement publié pour le moment. | No event published yet. |
| `explore.lists.noPlace` | Aucun lieu publié pour le moment. | No place published yet. |
| `explore.lists.noProverb` | Aucun proverbe publié pour le moment. | No proverb published yet. |
| `explore.lists.noPublishedCategory` | Aucun {category} publié pour le moment. | No {category} published yet. |
| `explore.lists.openSettings` | Ouvrir les Réglages | Open Settings |
| `explore.lists.placeToDiscover` | Lieu à découvrir | Place to discover |
| `explore.lists.placesCount.one` | {{count}} lieu | {{count}} place |
| `explore.lists.placesCount.other` | {{count}} lieux | {{count}} places |
| `explore.lists.placesLoadFailed` | Les lieux ne peuvent pas être chargés pour le moment. | Places cannot be loaded right now. |
| `explore.lists.placesLocationHint` | Autorisez la localisation pour afficher les lieux proches. | Allow location to show nearby places. |
| `explore.lists.placesTitle` | Lieux | Places |
| `explore.lists.proverbsLoadFailed` | Les proverbes ne peuvent pas être chargés pour le moment. | Proverbs cannot be loaded right now. |
| `explore.lists.searchCountry` | Rechercher un pays ou un code… | Search a country or a code… |
| `explore.lists.searchLocationHint` | Autorisez la localisation pour rechercher près de vous. | Allow location to search near you. |
| `explore.lists.seeUpcomingEvents` | Voir les événements à venir | See upcoming events |
| `explore.lists.storiesTitle` | Contes et récits | Tales and stories |
| `explore.lists.verified` | Vérifié | Verified |
| `explore.mapScreen.changeRadius` | Changer le rayon, {km} kilomètres | Change radius, {km} kilometres |
| `explore.mapScreen.initializing` | Initialisation du fond de carte. | Initialising the map background. |
| `explore.mapScreen.loadFailed` | Les lieux n’ont pas pu être chargés. Réessayez dans quelques instants. | Places could not be loaded. Try again in a moment. |
| `explore.mapScreen.loading` | Chargement de la carte… | Loading the map… |
| `explore.mapScreen.loadingAround` | Les lieux autour de vous sont en cours de chargement. | Places around you are loading. |
| `explore.mapScreen.locating` | Recherche de votre position… | Finding your location… |
| `explore.mapScreen.locationHint` | Autorisez la localisation pour afficher les lieux réels autour de vous. | Allow location to show the real places around you. |
| `explore.mapScreen.locationUnavailable` | Localisation non disponible | Location unavailable |
| `explore.mapScreen.nativeFailed` | La carte native ne s’est pas initialisée. Vérifiez la configuration Google Maps Android et utilisez une build native reconstruite après tout changement de clé. | The native map did not initialise. Check the Google Maps Android setup and use a native build rebuilt after any key change. |
| `explore.mapScreen.noPlaceInRadius` | Aucun lieu dans ce rayon | No place within this radius |
| `explore.mapScreen.noPlaceInRadiusHint` | Aucun lieu avec des coordonnées n’est disponible pour ce rayon. Essayez un rayon plus large. | No place with coordinates is available for this radius. Try a wider one. |
| `explore.mapScreen.openPlace` | Ouvrir {name} | Open {name} |
| `explore.mapScreen.openSettings` | Ouvrir les Réglages | Open Settings |
| `explore.mapScreen.recenter` | Recentrer sur ma position | Recentre on my location |
| `explore.mapScreen.retry` | Réessayer | Try again |
| `explore.mapScreen.routeTo` | Voir le trajet vers {name} | See the route to {name} |
| `explore.mapScreen.searchingPlaces` | Recherche des lieux… | Searching for places… |
| `explore.mapScreen.seeRoute` | Voir le trajet | See the route |
| `explore.preferences.allCities` | Toutes les villes | All cities |
| `explore.preferences.changeCountry` | Changer de pays | Change country |
| `explore.preferences.changeCountryLabel` | Changer le pays de votre compte | Change your account country |
| `explore.preferences.chooseCountryFirst` | Choisissez d’abord un pays. | Choose a country first. |
| `explore.preferences.city` | Ville | City |
| `explore.preferences.citySaveFailed` | Votre ville n’a pas pu être enregistrée. Réessayez plus tard. | Your city could not be saved. Try again later. |
| `explore.preferences.countriesUnavailable` | Les pays sont indisponibles. Réessayez plus tard. | Countries are unavailable. Try again later. |
| `explore.preferences.countryAndArea` | Pays et zone | Country and area |
| `explore.preferences.countryChangeWarning` | Votre compte passera sur {country}. Ce que YeYamo vous propose — publication, billetterie, boutique — dépend du pays, et votre ville sera à choisir de nouveau. | Your account will move to {country}. What YeYamo offers you — publishing, ticketing, shop — depends on the country, and you will need to pick your city again. |
| `explore.preferences.countryRefused` | Ce pays ne peut pas être sélectionné pour le moment. Réessayez plus tard. | This country cannot be selected right now. Try again later. |
| `explore.preferences.exploreRegion` | Région Explorer | Explore region |
| `explore.preferences.listFromBackend` | La liste provient du serveur. Le Cameroun est affiché en premier pour faciliter sa sélection. | The list comes from the server. Cameroon is shown first to make it easy to pick. |
| `explore.preferences.listSourceNote` | La liste provient du backend. Le Cameroun est affiché en premier pour faciliter sa sélection. | The list comes from the backend. Cameroon is shown first to make it easier to pick. |
| `explore.preferences.mainCountry` | Pays principal | Main country |
| `explore.preferences.regionsUnavailable` | Les régions sont indisponibles. Explorer reste ouvert à tout le pays. | Regions are unavailable. Explore stays open to the whole country. |
| `explore.preferences.whereToSearch` | Choisissez où Explorer doit chercher | Choose where Explore should look |
| `explore.preferences.wholeCountry` | Tout le pays | The whole country |
| `explore.proverb.literalTranslation` | TRADUCTION LITTÉRALE | LITERAL TRANSLATION |
| `explore.proverb.meaning` | Sens | Meaning |
| `explore.proverb.notFound` | Proverbe introuvable. | Proverb not found. |
| `explore.proverb.published` | Proverbes publiés | Published proverbs |
| `explore.recipe.alternative` | Alternative : {substitution} | Alternative: {substitution} |
| `explore.recipe.beforeYouStart` | Avant de commencer | Before you start |
| `explore.recipe.closeGuided` | Fermer le mode guidé | Leave step-by-step mode |
| `explore.recipe.cookTime` | Cuisson {minutes} min | Cook {minutes} min |
| `explore.recipe.countryRecipesLoadFailed` | Impossible de charger les recettes publiées. | Published recipes cannot be loaded. |
| `explore.recipe.cuisineOfCode` | Cuisine · {code} | Food · {code} |
| `explore.recipe.demoCatalog` | Catalogue fictif de démonstration | Sample demo catalogue |
| `explore.recipe.demoNotice` | Contenu fictif local — mode démonstration | Local sample content — demo mode |
| `explore.recipe.difficulty.AVANCE` | Avancée | Advanced |
| `explore.recipe.difficulty.INTERMEDIAIRE` | Intermédiaire | Intermediate |
| `explore.recipe.difficulty.SIMPLE` | Facile | Easy |
| `explore.recipe.equipment` | Matériel nécessaire | What you need |
| `explore.recipe.expectedResult` | Résultat attendu | What you should see |
| `explore.recipe.favorite` | Favori | Save |
| `explore.recipe.favoriteLocal` | Favori local | Saved locally |
| `explore.recipe.finish` | Terminer | Finish |
| `explore.recipe.finished` | Terminé | Done |
| `explore.recipe.historyAndContext` | Histoire et contexte | History and context |
| `explore.recipe.ingredients` | Ingrédients | Ingredients |
| `explore.recipe.loadFailed` | Impossible de charger cette recette. | This recipe cannot be loaded. |
| `explore.recipe.markStepDone` | Marquer cette étape comme terminée | Mark this step as done |
| `explore.recipe.nextStep` | Suivant | Next |
| `explore.recipe.noPhoto` | Aucune photo disponible | No photo available |
| `explore.recipe.notFound` | Recette introuvable. | Recipe not found. |
| `explore.recipe.optional` | Facultatif | Optional |
| `explore.recipe.pause` | Pause | Pause |
| `explore.recipe.plating` | Dressage | Plating |
| `explore.recipe.prepTime` | Préparation {minutes} min | Prep {minutes} min |
| `explore.recipe.preparation` | Préparation | Method |
| `explore.recipe.previous` | Précédent | Previous |
| `explore.recipe.reallyPublished` | Recettes réellement publiées | Recipes actually published |
| `explore.recipe.recipeCategory` | Recette | Recipe |
| `explore.recipe.recipesLoadFailed` | Les recettes ne peuvent pas être chargées pour le moment. | Recipes cannot be loaded right now. |
| `explore.recipe.reset` | Réinitialiser | Reset |
| `explore.recipe.restTime` | Repos {minutes} min | Rest {minutes} min |
| `explore.recipe.safety` | Précautions | Safety |
| `explore.recipe.safetyNote` | Précaution | Safety note |
| `explore.recipe.servings.one` | {{count}} portion | {{count}} serving |
| `explore.recipe.servings.other` | {{count}} portions | {{count}} servings |
| `explore.recipe.shareMessage` | Découvrez {title} sur YeYamo. | Discover {title} on YeYamo. |
| `explore.recipe.start` | Démarrer | Start |
| `explore.recipe.startCooking` | Commencer la préparation | Start cooking |
| `explore.recipe.stepByStep` | Pas à pas | Step by step |
| `explore.recipe.stepNumber` | Étape {number} | Step {number} |
| `explore.recipe.stepOf` | Étape {number} sur {total} | Step {number} of {total} |
| `explore.recipe.stepTimer` | Minuteur de l’étape | Step timer |
| `explore.recipe.storage` | Conservation | Keeping it |
| `explore.recipe.temperature` | Température : {value} | Temperature: {value} |
| `explore.recipe.tip` | Conseil | Tip |
| `explore.recipe.tips` | Conseils | Tips |
| `explore.recipe.totalTime` | Total {minutes} min | Total {minutes} min |
| `explore.transmission.artsBadge` | 8 catégories | 8 categories |
| `explore.transmission.artsSubtitle` | Œuvres, artistes, techniques et récits audio. | Artworks, artists, techniques and audio accounts. |
| `explore.transmission.artsTitle` | Arts et savoir-faire | Arts and crafts |
| `explore.transmission.challengesBadge` | Activités pratiques | Hands-on activities |
| `explore.transmission.challengesSubtitle` | Documenter, apprendre et contribuer. | Document, learn and contribute. |
| `explore.transmission.challengesTitle` | Défis de transmission | Passing-on challenges |
| `explore.transmission.headerSubtitle` | Un accès clair aux savoirs, sans sections répétées. | Clear access to knowledge, with no repeated sections. |
| `explore.transmission.headerTitle` | À transmettre | To pass on |
| `explore.transmission.languagesBadge` | 10 langues | 10 languages |
| `explore.transmission.languagesSubtitle` | Leçons, prononciation et quiz personnalisables. | Lessons, pronunciation and quizzes you can tailor. |
| `explore.transmission.languagesTitle` | Langues | Languages |
| `explore.transmission.proverbsBadge` | 100 paroles | 100 sayings |
| `explore.transmission.proverbsSubtitle` | Sagesse, contexte et usage par région. | Wisdom, context and usage by region. |
| `explore.transmission.proverbsTitle` | Proverbes | Proverbs |
| `explore.transmission.recipesBadge` | 100 recettes | 100 recipes |
| `explore.transmission.recipesSubtitle` | Menus camerounais classés et détaillés. | Cameroonian menus, sorted and detailed. |
| `explore.transmission.recipesTitle` | Recettes | Recipes |
| `explore.transmission.storiesBadge` | Récits vérifiés | Verified accounts |
| `explore.transmission.storiesSubtitle` | Histoires orales et mémoire communautaire. | Oral histories and community memory. |
| `explore.transmission.storiesTitle` | Contes et mémoires | Tales and memories |

## places

| Clé | Français | English |
|---|---|---|
| `places.categories.commerce` | Commerce | Shopping |
| `places.categories.culture` | Culture | Culture |
| `places.categories.hotel` | Hôtel | Hotel |
| `places.categories.loisir` | Loisir | Leisure |
| `places.categories.nature` | Nature | Nature |
| `places.categories.restaurant` | Restaurant | Restaurant |
| `places.placeWithoutPhoto` | Lieu, sans photo | Place, no photo |
| `places.reviewsCount.one` | {{count}} avis | {{count}} review |
| `places.reviewsCount.other` | {{count}} avis | {{count}} reviews |
| `places.withoutPhoto` | {category}, sans photo | {category}, no photo |


## Reprise du 1er janvier 2027

Les six entrées de V9__seed_core_place_categories.sql:4–10 correspondent au tableau ci-dessus. Aucun ajout spéculatif. Merci de fournir la sortie de `SELECT slug, name, active FROM place_categories ORDER BY slug;` pour confirmer la production. Aucune requête distante exécutée.

- Cartes courtes conservées, voir src/features/places/place-cover.ts:131–136, src/components/explore/TrendingPlaceCard.tsx:82 et PlaceListItem.tsx:103. La fiche reprend désormais le même choix. Exemple bilingue « Culture · Yaoundé ». Les codes inconnus dépendent du nom disponible dans la réponse.
- Explorer, src/app/(tabs)/explore.tsx:184–194,794–846. Le SVG MapPinPlus de Lucide remplace le substitut Material. Licence ISC dans src/components/explore/MapPinPlus.tsx. Libellés FR « Créer une aventure ou un lieu » et EN « Create an adventure or a place ». Translation native 180 ms tenant compte de la barre, seuil 24 points, zone haute 80, retour à la pause, nettoyage et exclusion tactile et accessible. Les actions restent celles du menu. Rendu à vérifier sur appareil.
- Suggestion, src/app/(create)/suggest-place-step1.tsx:28–42 et suggest-place-review.tsx:40,103,158. Option identifiée dans le formulaire par le nom reçu, libellé réactif indépendant. Contrat exact et dette T4 dans review-T2c.md. Le nom serveur peut différer du français. Aucun ID ni slug imposé à la création.
- Tests sous scripts/tests, _test_category_label_by_code.js et _test_explore_fab_distinct_and_hides_on_scroll.js. Le premier couvre aussi la valeur de soumission. Le second exécute la décision pure et inspecte le branchement React, sans monter un appareil.
