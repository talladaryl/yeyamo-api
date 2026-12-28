# Aperçus des e-mails YeYamo

Ces fichiers sont **générés**, jamais écrits à la main.

Chaque e-mail est produit par `YeyamoEmail`
(`security-hardening-starter/src/main/java/com/yeyamo/security/hardening/mail/YeyamoEmail.java`),
le gabarit unique utilisé par `auth-service` (codes à usage unique) et par
`notification-service` (tout le reste). Un aperçu recopié à la main mentirait dès
le premier changement du gabarit, et il mentirait en silence — personne ne rouvre
un fichier d'aperçu.

`EmailPreviewsAreUpToDateTest` échoue donc si un fichier de ce dossier ne
correspond plus à ce que le gabarit produit. Ce qui est ici est exactement ce que
la production envoie.

## Régénérer après un changement volontaire du gabarit

```bash
mvn -pl security-hardening-starter test \
    -Dtest=EmailPreviewsAreUpToDateTest -Dyeyamo.email.previews=write
```

## Contenu

| fichier | ce qu'il montre |
|---|---|
| `otp-verification.html` / `.txt` | un code à usage unique : en grand, espacé, sa durée de validité, et la phrase d'avertissement |
| `booking-confirmed.html` / `.txt` | un e-mail transactionnel court — le cas le plus fréquent |
| `weekly-digest.html` / `.txt` | le résumé hebdomadaire, avec sa ligne de pied de page propre |

Les `.txt` sont la partie `text/plain` du `multipart/alternative`. Ce n'est pas le
HTML dépouillé de ses balises : c'est une version écrite pour être lue telle
quelle, et c'est elle que voit un client qui refuse le HTML — fréquent, justement,
pour un courriel contenant un code.

## Données

Toutes fictives. Aucune adresse, aucun nom, aucun code réel : un aperçu d'e-mail
est exactement le genre de fichier où une vraie adresse finit par se glisser,
parce qu'on l'a copiée d'un message de test. Un test le vérifie aussi.

## Pour regarder le rendu

Ouvrir un `.html` dans un navigateur donne une bonne idée, mais pas la vérité :
les clients de messagerie rendent le HTML autrement. Outlook, en particulier,
utilise encore le moteur de Word — ni flexbox, ni grille, ni feuille de style.
C'est pour cela que tout est en `<table role="presentation">` avec le CSS en
ligne, attribut par attribut.
