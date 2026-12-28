# Ludi

App Android native (Kotlin) pour une petite pharmacie : ventes, stock, péremptions, liste de commande. Elle marche à partir d'Android 9 (Galaxy J4+), sans bibliothèque externe. Tout fonctionne hors ligne : Internet sert uniquement à chercher une mise à jour, quand on touche le bouton dans Paramètres.

## Fonctionnalités

Alertes de stock par SMS : l'app peut désormais prévenir en cas de rupture.

## Installer sur le téléphone

1. Copier `Ludi.apk` sur le téléphone (câble USB, Bluetooth ou carte SD).
2. L'ouvrir depuis « Mes fichiers » et autoriser l'installation quand Android le demande.

## Règles

- Un produit est à commander quand son stock vendable descend au seuil d'alerte ou en dessous.
- Une boîte est signalée 3 mois avant son mois de péremption (`ALERT_MONTHS` dans `Ui.kt`). Elle est périmée à la fin du mois imprimé.
- Une vente prend d'abord les boîtes qui périment en premier. Les boîtes périmées ne sont ni comptées dans le stock, ni vendues.

## Catalogue

`app/src/main/assets/catalogue.txt` contient 455 produits, un par ligne : `nom | dosage et forme | molécule`. Les prix n'y sont pas.

- Médicaments génériques : [liste nationale des médicaments essentiels du Cameroun, 2022](https://extranet.who.int/uhcpartnershiplivemonitoring/system/files/doc_attachments/LNME_2022_Cameroun.pdf).
- Marques : sélection dans le registre des AMM du MINSANTE arrêté au 30 novembre 2017. Ces marques ont été enregistrées au Cameroun, elles n'y sont pas forcément encore vendues. Vérifier le dosage sur la boîte.

## Publier une mise à jour

À régler une seule fois, avant d'installer l'app sur le téléphone de Ludivine, dans `gradle.properties` :

```
updateRepo=COMPTE/DEPOT
updateUrl=https://github.com/COMPTE/DEPOT/releases/latest/download/version.json
```

Le dépôt GitHub doit être public. Ensuite, pour chaque version, augmenter `versionCode` et `versionName` dans `app/build.gradle.kts`, puis :

```bash
./publier.sh "Ce qui change dans cette version"
```

L'app vérifie l'empreinte du fichier reçu, et Android refuse tout APK signé avec une autre clé.

## Recompiler

```bash
JAVA_HOME=/snap/android-studio/current/jbr ./gradlew assembleRelease
```

L'APK sort dans `app/build/outputs/apk/release/`.

L'APK est signé avec `~/.android/debug.keystore`. Garder une copie de ce fichier : sans lui, une mise à jour ne peut pas s'installer par-dessus l'ancienne, et il faut désinstaller l'app, ce qui efface ses données. Faire une sauvegarde depuis l'app avant.

## Nom et logo

L'app s'appelait Officine au départ. L'identifiant `com.officine.app`, la base `officine.db` et le dépôt `louisFankam/officine` gardent ce nom : les changer couperait les mises à jour et l'accès aux données. Les fichiers du logo sont dans `logo/`.

## Code

- `Db.kt` : base SQLite (produits, lots, ventes)
- `Screens.kt` : les quatre écrans
- `Sheets.kt` : les panneaux (panier, fiche produit, réception)
- `Ui.kt` : couleurs, boutons, champs, dates
- `Backup.kt` : sauvegarde et restauration en un fichier JSON
- `Catalog.kt` : choix d'un produit dans le catalogue
- `Settings.kt` : sauvegarde, mise à jour, à propos
- `Updater.kt` : téléchargement et installation d'une mise à jour
