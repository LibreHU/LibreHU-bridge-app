# LibreHU (appli téléphone)

Installée, elle s'appelle **LHU Bridge** sur le téléphone (Android et iOS), pour ne pas la confondre avec les
applis de l'autoradio.

Appli **téléphone** de LibreHU : règle l'autoradio, les applis LibreHU et Android depuis le téléphone, montre la
batterie, l'OBD, les températures et le GPS, lance les applis de l'autoradio, le redémarre (normal, recovery,
fastboot), récupère ses journaux, envoie et reçoit des fichiers, et met batterie et OBD dans **Android Auto**
(réglages rapides compris).

**C'est LibreHU-service (sur l'autoradio) qui décrit les pages de réglages** ; cette appli les dessine sans les
connaître : un nouveau réglage arrive sans mise à jour du téléphone. Pages de l'autoradio et de **toutes les applis LibreHU** :
launcher, radio FM, téléphone, widgets, touches, sources, Disc, LibreHU Apps (mises à jour comprises), Helper,
ViPER4Android (chaque effet et chaque paramètre) et CarPlay. Protocole et API :
[LibreHU-service, docs/bridge.md](https://github.com/LibreHU/LibreHU-service/blob/main/docs/bridge.md).

## Captures d'écran

| | | | |
|---|---|---|---|
| ![Accueil d'un autoradio](docs/screenshots/dashboard.png)<br>Accueil | ![Réglages](docs/screenshots/page.png)<br>Une page de réglages | ![Applis](docs/screenshots/apps.png)<br>Applis | ![Fichiers](docs/screenshots/files.png)<br>Fichiers |

Rendus de l'appli avec un autoradio fictif (celui des essais, `app/src/test`) : valeurs d'exemple.

## Télécharger

Dernière version (Android 9 et plus) :
[LibreHU-Bridge-main.apk](https://github.com/LibreHU/LibreHU-bridge-app/releases/download/latest-main/LibreHU-Bridge-main.apk)
— aussi en QR code dans l'assistant de premier démarrage de LibreHU Launcher.

## iPhone (iOS 16 et plus)

Même appli en SwiftUI (`ios/`), mêmes cinq onglets et même protocole (CryptoKit), **écran de l'autoradio ici**
compris (H.264 décodé par le matériel de l'iPhone, AVSampleBufferDisplayLayer). Elle n'est pas sur l'App Store :
la CI publie un **.ipa non signé** à installer soi-même :
[LibreHU-iOS-main.ipa](https://github.com/LibreHU/LibreHU-bridge-app/releases/download/latest-ios/LibreHU-iOS-main.ipa)
(empreinte SHA-256 dans `release-ios.txt` de la [release `latest-ios`](https://github.com/LibreHU/LibreHU-bridge-app/releases/tag/latest-ios)).

- **Installer** avec [AltStore](https://faq.altstore.io/) ou [Sideloadly](https://sideloadly.io/) depuis un PC ou
  un Mac : l'outil signe l'ipa avec votre identifiant Apple. Sur l'iPhone, activer **Mode développeur** (Réglages →
  Confidentialité et sécurité), puis faire confiance au profil (Réglages → Général → VPN et gestion de l'appareil).
- **Identifiant Apple gratuit** : l'appli doit être re-signée **tous les 7 jours** (AltStore le fait seul quand
  AltServer tourne sur le même Wi-Fi) et 3 applis installées ainsi au plus. Un compte développeur payant donne un
  an.
- **Wi-Fi seulement** : iOS ne laisse pas une appli ouvrir une liaison série Bluetooth (RFCOMM) vers un accessoire
  sans le programme MFi d'Apple. Associer par **QR code**, avec le téléphone et l'autoradio sur le même réseau ;
  quand l'iPhone est le point d'accès, l'appli essaie aussi ses adresses (172.20.10.x). Pas d'équivalent
  CarPlay pour l'instant : une appli CarPlay demande une autorisation (*entitlement*) accordée par Apple à un compte
  développeur payant, impossible avec un ipa installé à la main.
- iOS demande l'accès à la **caméra** (QR code) et au **réseau local** (joindre l'autoradio) : accepter les deux.
- Compiler : `cd ios && xcodegen generate && xcodebuild -project LibreHU.xcodeproj -scheme LibreHU -destination 'generic/platform=iOS'
  CODE_SIGNING_ALLOWED=NO build`
  (Xcode 16, [XcodeGen](https://github.com/yonaskolb/XcodeGen)) ; la CI (`.github/workflows/ios.yml`) fait la même
  chose sur macOS et publie `latest-ios`.

## Associer

- **QR code** : sur l'autoradio, dans l'assistant de premier démarrage de LibreHU Launcher (*Afficher le QR code
  d'association*) ou LibreHU-service → Bluetooth → Téléphone → *Appli téléphone LibreHU* → *Associer un
  téléphone* ; dans l'appli, *Associer un autoradio* → *QR code*. Le QR code contient l'empreinte de la clé de l'autoradio, un
  jeton à usage unique (5 minutes), ses adresses Wi-Fi et Bluetooth.
- **Bluetooth** : téléphone déjà appairé en Bluetooth avec l'autoradio → *Bluetooth* → choisir l'autoradio, puis
  *Autoriser* sur l'autoradio (notification, carte de LibreHU-service ou assistant de premier démarrage du
  launcher).

Ensuite l'appli se connecte seule : en **Wi-Fi** si le téléphone et l'autoradio sont sur le même réseau (point
d'accès du téléphone ou de l'autoradio), sinon en **Bluetooth**.

## Sécurité

Liaison chiffrée de bout en bout (`protocol/BridgeChannel.kt`, identique à celui du service) : échange de clés ECDH
P-256, l'autoradio signe l'échange (ECDSA P-256) et le téléphone vérifie sa clé avec l'empreinte du QR code ; clés
HKDF-SHA256, trames AES-256-GCM numérotées. Le téléphone prouve sa clé d'accès (32 octets, donnée à l'association)
par HMAC-SHA256 ; elle est gardée chiffrée par le **keystore Android** du téléphone. L'autoradio liste les téléphones
associés et peut les **oublier**.

## Android Auto

Écran **LibreHU** (Car App Library, catégorie IoT) : batterie de la voiture, vitesse, régime, liquide de
refroidissement, carburant, huile, et **Réglages rapides** (tous les interrupteurs des pages de l'autoradio, en
grille). Seuls les hôtes Android Auto signés par Google sont acceptés.

**Pourquoi elle n'apparaît pas dans Android Auto** : une appli faite avec la Car App Library n'est listée que si elle
vient d'une source de confiance comme Google Play. Le réglage développeur « Sources inconnues » d'Android Auto ne vaut
que pour les applis média, messagerie et « à l'arrêt », pas pour celles de la Car App Library
([developer.android.com, Test Android apps for cars](https://developer.android.com/training/cars/testing)).
Android Auto regarde l'installateur enregistré pour l'appli : installée avec Google Play comme installateur, elle est
listée (méthode communautaire, [aa4mg](https://github.com/sn-00-x/aa4mg) ; non garantie pour toutes les versions
d'Android Auto). L'appli affiche son installateur actuel et propose :

- avec root sur le téléphone : **Réinstaller comme Google Play** (`pm install -r -i com.android.vending`) ;
- sans root, depuis un ordinateur, après avoir désinstallé l'appli :
  `adb install -r -i com.android.vending LibreHU-Bridge-main.apk`.

Puis Android Auto → Personnaliser le lanceur → cocher LibreHU. Désinstaller efface l'association : la refaire.

## Écrans

Interface **Material 3 Expressive** (composants d'`androidx.compose.material3` 1.5) : thème clair ou sombre du téléphone,
couleurs du fond d'écran à partir d'Android 12 (bleu LibreHU avant), police Google Sans Flex. Téléphone tourné : barre de
navigation sur le côté.

- Autoradios associés (oublier), association par QR code ou Bluetooth ; **mises à jour de l'appli** : version
  installée et recherche d'une version plus récente sur GitHub (le `release.txt` de la release de la CI,
  `latest-<branche>` sur Android, `latest-ios` sur iPhone, lu comme un téléchargement : sans la limite de l'API
  GitHub), puis le lien de l'APK (Android) ou de l'ipa (iPhone, à installer avec AltStore ou Sideloadly).
- Une liaison coupée **revient toute seule** ; pendant ce temps, l'écran le dit et garde ce qui était affiché.
- Un autoradio, en cinq onglets (barre du bas) :
  - **Accueil** : batterie de la voiture (anneau de charge ou de tension), **GPS** comme sur le launcher (icône et
    couleurs : recherche en jaune, position en vert ; satellites utilisés / visibles sur un anneau, chaque
    constellation, barre de signal de chaque satellite, précision, vitesse, altitude, temps du premier fix ; le GPS
    n'est écouté sur l'autoradio que pendant l'affichage ; **jamais la position**), **système** (température de
    chaque sonde, la plus chaude en tête — le SoC —, en vert / jaune / rouge ; cœurs et fréquence, charge, durée de
    fonctionnement, mémoire, stockage), valeurs OBD et constructeur, touches média ;
  - **Réglages** : toutes les pages de LibreHU-service et de chaque appli LibreHU, rangées par appli, et une
    **recherche dans tous les réglages** (toutes les pages lues à la première lettre) ;
  - **Applis** : les applis de l'autoradio en grille avec leurs icônes, recherche, applis système en option ; un
    appui l'ouvre sur l'autoradio, ou **ici** ; **Écran de l'autoradio ici** : pour le passager, l'écran de
    l'autoradio sur le téléphone, à toucher d'ici (plusieurs doigts ; Retour, Accueil, applis récentes ; le téléphone
    peut tourner), l'autoradio garde son écran pour le conducteur. Wi-Fi et root sur l'autoradio ; vidéo H.264
    décodée par le téléphone, partage arrêté en quittant l'écran ;
  - **Fichiers** : stockage interne, clés USB / cartes SD (tout le système seulement si l'autoradio l'autorise, avec
    un avertissement), dossiers d'abord ; enregistrer un fichier sur le téléphone (sélecteur d'Android), envoyer un
    fichier du téléphone, renommer, supprimer, nouveau dossier ; transferts par blocs de 512 Kio avec progression,
    annulables, repris après une coupure de moins d'une minute, poursuivis si l'on change d'écran ; un nom déjà pris est
    signalé (**garder les deux** ou **remplacer**), et un envoi interrompu ne laisse rien à moitié sur l'autoradio ;
  - **Outils** : redémarrer (normal, recovery, fastboot, chacun confirmé), **journaux** (LibreHU, logcat complet,
    noyau) écrits sur l'autoradio puis enregistrés sur le téléphone, **réglages Android avancés** (toutes les clés de
    system / secure / global, recherche, modifier, ajouter, supprimer ; les plus courants sont sur la page
    Autoradio), **Internet pour les mises à jour** (interrupteur, plus bas), à propos (empreinte, API, root).
  Un LibreHU-service plus ancien (bridge niveau 1) n'a que les deux premiers onglets, avec un message.
- Une page : interrupteurs, curseurs (valeur écrite comme sur l'autoradio : « +4 dB », « 2.5 s »), choix, champs
  texte, boutons (avec confirmation), informations, envoyés tout de suite ; la page est relue après chaque
  changement (les options qui dépendent d'une autre apparaissent). Le service publie **tous ses réglages** (audio,
  véhicule, recul, vidéo, OBD, Bluetooth, Android Auto avec tous les réglages d'Open Headunit, CarPlay, écran,
  lumières, système, GPS, Tweaks), voir
  [docs/bridge.md](https://github.com/LibreHU/LibreHU-service/blob/main/docs/bridge.md).
- **Mettre à jour l'autoradio par ce téléphone** (bêta ; LibreHU-service et LibreHU Apps récents) : sans Internet sur
  l'autoradio, LibreHU Apps vérifie et télécharge par le téléphone, en Wi-Fi ou en Bluetooth (iPhone : Wi-Fi seulement), sans
  partage de connexion.
  Ouvrir Réglages → LibreHU Apps, puis Vérifier et Tout mettre à jour ; la page suit chaque téléchargement. Le téléphone ne
  joint que les serveurs des mises à jour (GitHub et le site de LibreHU, `protocol/BridgeRelay.kt`) et ne peut ni lire ni
  changer ce qui passe (HTTPS entre l'autoradio et GitHub). Sur le Wi-Fi de l'autoradio, qui n'a pas Internet, il prend ses
  **données mobiles** (environ 100 Mo pour toutes les applis) ; l'interrupteur des Outils l'arrête. Garder l'appli ouverte
  pendant le téléchargement : l'écran reste allumé.
- Android Auto : réglages rapides des pages utiles en roulant (Autoradio, Audio, Écran, Lumières) et des applis
  LibreHU.

## Compiler

`./gradlew :app:assembleRelease` (JDK 17+, Android SDK). Essais : `./gradlew :app:testDebugUnitTest :app:lintDebug` (l'appli
entière contre un autoradio fictif, `FakeUnit.kt`, qui parle le vrai protocole chiffré ; sans appareil ni émulateur) ; la
CI les passe avant de publier. La CI publie `latest-<branche>` à chaque push ; la CI signe
avec la clé des applis LibreHU 2026 (la même pour toutes les applis LibreHU, `tools/ci/sign_apps_key_2026.sh`). Les versions publiées avant étaient signées avec une clé de debug qui
changeait à chaque build : désinstaller une fois l'appli avant d'installer celle-ci (l'association est à refaire).

Bibliothèques : Jetpack Compose, Car App Library, kotlinx.serialization, zxing-android-embedded (Apache 2.0).
L'écran partagé reprend sur l'autoradio la méthode de [scrcpy](https://github.com/Genymobile/scrcpy) (Apache 2.0).

## Langues

Anglais et français, plus 18 langues traduites par IA (Claude), sans relecture par des natifs pour l'instant :
espagnol, italien, portugais (Portugal et Brésil), néerlandais, tchèque, roumain, russe, ukrainien, turc, coréen,
chinois (simplifié et traditionnel), vietnamien, thaï, hindi, indonésien et géorgien, dans l'appli Android
(`app/src/main/res/values-<langue>/strings.xml`) comme dans l'appli iPhone
(`ios/LibreHU/Resources/<langue>.lproj/Localizable.strings`). Les applis suivent la langue du téléphone. Corrections
bienvenues.

## Optimisation (R8)

L'APK publié par la CI (`assembleRelease`) est **optimisé par R8** : code et ressources réduits et optimisés, ce qui
rend Jetpack Compose nettement plus fluide ([Compose performance](https://developer.android.com/develop/ui/compose/performance)),
**sans renommage** (`-dontobfuscate` dans `app/proguard-rules.pro`) : les traces des journaux restent lisibles. Les
règles gardent aussi ce qui n'est appelé que par son nom (méthodes natives, helpers root lancés par `app_process`). Si
une fonction plante avec « class / method not found », regarder `usage.txt` dans l'artefact *R8 reports* de la CI (ce
que R8 a retiré) et ajouter une règle `-keep`.

## Soutenir le projet

LibreHU est développé bénévolement, sur le temps libre, et toutes ses applis restent gratuites. Si le projet vous est
utile, vous pouvez le soutenir par un don sur [Liberapay](https://liberapay.com/DokT/donate) (association française à
but non lucratif, dons récurrents) :

[![Faire un don avec Liberapay](https://liberapay.com/assets/widgets/donate.svg)](https://liberapay.com/DokT/donate)
[![Donateurs sur Liberapay](https://img.shields.io/liberapay/patrons/DokT.svg?logo=liberapay)](https://liberapay.com/DokT/)

## Licence

Copyright (C) 2026 les contributeurs de LibreHU.

Le code de ce dépôt est sous **GNU AGPL v3 ou ultérieure** (`AGPL-3.0-or-later`, fichier [`LICENSE`](LICENSE)), avec les
[termes additionnels](LICENSE-ADDITIONAL-TERMS.md) de son article 7 : garder la mention « Basé sur LibreHU –
https://github.com/LibreHU » et marquer une version modifiée comme telle. Qui distribue une version modifiée, ou la
fait utiliser à distance, doit en donner le code source complet sous la même licence.

L'appli affiche ces mentions sur la page **Infos** de l'écran d'accueil : version, « Basé sur LibreHU », licence et termes additionnels, adresse du code source, contact, projets repris et texte de leurs licences.

### Code, ressources et données d'autres projets

Ils gardent leur licence.

| Quoi | Où | Auteur | Licence |
|---|---|---|---|
| Car App Library (Android Auto) | bibliothèque | Google | Apache-2.0 |
| [zxing-android-embedded](https://github.com/journeyapps/zxing-android-embedded) et ZXing core | bibliothèques (lecture du code QR) | JourneyApps, les auteurs de ZXing | Apache-2.0 |
| kotlinx.serialization | bibliothèque | JetBrains | Apache-2.0 |
| Jetpack Compose, Material 3 et ses icônes, AndroidX (Activity, Core, Lifecycle) | bibliothèques | Google, The Android Open Source Project | Apache-2.0 |
| Kotlin, kotlinx.coroutines | bibliothèques | JetBrains | Apache-2.0 |
| [Google Sans Flex](https://github.com/googlefonts/googlesans-flex) (police, réduite à l'axe de graisse) | `app/src/main/res/font/`, licence dans `third_party/` | Google | SIL OFL 1.1 |
| Enveloppe Gradle | `gradlew`, `gradlew.bat`, `gradle/wrapper/` | Gradle | Apache-2.0 |

L'appli iPhone (`ios/`) n'utilise que les bibliothèques d'Apple (SwiftUI, UIKit, AVFoundation, CryptoKit, Network…).

## Contact

[librehu@proton.me](mailto:librehu@proton.me)
