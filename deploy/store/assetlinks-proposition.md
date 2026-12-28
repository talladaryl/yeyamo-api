# Liens d'application Android — proposition (W.5, à ne pas implémenter)

**Ce que cela apporterait.** Aujourd'hui, `https://yeyamo.com/evenements/...`
s'ouvre dans le navigateur, même quand YeYamo est installé. Avec les *App Links*,
Android ouvrirait l'application directement. Trois usages concrets :

1. le bouton des e-mails, laissé vide en phase 4 faute de destination — un lien
   `https://` qui ouvre l'application est la bonne réponse, là où `yeyamo://` est
   bloqué par la plupart des webmails ;
2. le partage d'un lieu ou d'un événement entre deux personnes qui ont l'application ;
3. le retour depuis une page web vers l'écran correspondant.

**Pourquoi je ne l'implémente pas.** Il faut l'empreinte du certificat de
signature, qui est dans le compte EAS de Daryl, et une mauvaise empreinte casse
l'ouverture **sans message d'erreur** : Android retombe silencieusement sur le
navigateur. Cela se vérifie sur un appareil, pas dans un dépôt.

## Ce qu'il faudrait, dans l'ordre

### 1. L'empreinte SHA-256 du certificat de signature

```bash
cd yeyamo-mobile-expo58
eas credentials --platform android
# Choisir : production > Keystore > « Show keystore credentials »
# Relever « SHA256 Fingerprint », au format AA:BB:CC:...
```

C'est l'empreinte du keystore que **EAS utilise pour signer**. Si tu passes un
jour par *Play App Signing* — ce que Google fait par défaut pour les nouvelles
applications — c'est l'empreinte de **Google** qu'il faut, et non celle d'EAS :
elle se lit dans la Play Console, *Configuration > Intégrité de l'application >
Signature d'application*. **Dans le doute, mets les DEUX** : le fichier accepte
plusieurs entrées, et c'est le cas le plus fréquent.

### 2. Le fichier, servi sur `https://yeyamo.com/.well-known/assetlinks.json`

```json
[
  {
    "relation": ["delegate_permission/common.handle_all_urls"],
    "target": {
      "namespace": "android_app",
      "package_name": "com.yeyamo.mobile",
      "sha256_cert_fingerprints": [
        "<empreinte EAS>",
        "<empreinte Play App Signing, si elle existe>"
      ]
    }
  }
]
```

`package_name` est vérifié : `com.yeyamo.mobile` (`app.json:30`).

**Où le servir.** Dans `yeyamo-admin`, en fichier statique :
`public/.well-known/assetlinks.json`. Next.js sert `public/` tel quel, aucun code
n'est nécessaire. Trois exigences de Google, toutes trois faciles à rater :

- servi en **`application/json`**, sans `charset` ;
- en **HTTPS**, sans aucune redirection — pas même `yeyamo.com` →
  `www.yeyamo.com` ;
- accessible **sans authentification**. Le middleware actuel laisse passer tout ce
  qui ne commence pas par `/admin`, donc ce chemin passe déjà ; mais il faudra
  **vérifier** que la politique de sécurité du contenu des pages légales ne le
  gêne pas — elle ne le gêne pas, un fichier statique n'est pas une page.

### 3. Les filtres d'intention dans `app.json`

```json
"android": {
  "package": "com.yeyamo.mobile",
  "intentFilters": [
    {
      "action": "VIEW",
      "autoVerify": true,
      "data": [{ "scheme": "https", "host": "yeyamo.com", "pathPrefix": "/evenements" }],
      "category": ["BROWSABLE", "DEFAULT"]
    }
  ]
}
```

`autoVerify: true` est ce qui déclenche la vérification automatique au moment de
l'installation.

**Choisis les `pathPrefix` avec soin.** Sans préfixe, l'application capte
**toutes** les adresses de `yeyamo.com` — y compris
`/suppression-compte` et `/confidentialite`. Ce serait une faute : la page de
suppression existe précisément pour les gens qui **n'ont pas** l'application, et
un examinateur du Play Store qui clique sur l'URL déclarée doit voir la page web,
pas une application. **Les trois pages légales doivent rester hors des préfixes
captés.**

### 4. Vérifier, sur un appareil

```bash
# Le fichier est lisible et bien type
curl -sI https://yeyamo.com/.well-known/assetlinks.json | grep -i "content-type\|HTTP/"

# L'outil de Google
# https://developers.google.com/digital-asset-links/tools/generator

# Sur l'appareil, apres installation
adb shell pm get-app-links com.yeyamo.mobile
# Attendu : « verified » pour yeyamo.com. « legacy_failure » signifie que le
# fichier n'a pas ete lu, ou que l'empreinte ne correspond pas.
```

**La vérification a lieu à l'installation**, pas au clic. Un fichier corrigé après
coup n'a pas d'effet tant que l'application n'est pas réinstallée, ou tant que
`adb shell pm verify-app-links --re-verify com.yeyamo.mobile` n'a pas été lancé.
C'est ce qui fait perdre le plus de temps sur ce sujet.

### 5. iOS, tant qu'on y est

L'équivalent est `https://yeyamo.com/.well-known/apple-app-site-association`
(sans extension), plus `associatedDomains` dans `app.json`. Il demande l'identifiant
d'équipe Apple. Même famille de pièges : pas de redirection, type `application/json`,
vérification à l'installation. À traiter en même temps, ou pas du tout — une
application dont les liens s'ouvrent sur Android mais pas sur iPhone est plus
déroutante que deux applications qui se comportent pareil.

## Ce que cela ne résout pas

Le bouton des e-mails aurait toujours besoin d'une **page web de repli** pour qui
n'a pas l'application : un lien `https://` ouvre l'application si elle est là, et
la page sinon. Il faut donc que la page existe de toute façon. Les App Links
améliorent le trajet ; ils ne dispensent pas de la destination.
