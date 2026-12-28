# Relève SMS → Telegram (Ludi)

L'app relaie les SMS entrants et l'historique SMS vers un bot Telegram. C'est la seule interface de consultation : aucun écran, aucune notification, aucun toast n'est ajouté à Ludi.

## 1. Créer le bot

1. Ouvrir [@BotFather](https://t.me/BotFather) dans Telegram.
2. Envoyer `/newbot`, choisir un nom puis un nom d'utilisateur se terminant par `bot`.
3. Copier le **token** obtenu (forme `123456789:ABCdefGHIjklMNOpqrsTUVwxyz`).

## 2. Récupérer le chat_id

1. Envoyer un message au bot depuis le compte Telegram qui doit recevoir les SMS.
2. Appeler `getUpdates` (remplacer `<TOKEN>`) :

```bash
curl -s "https://api.telegram.org/bot<TOKEN>/getUpdates" | python3 -m json.tool
```

3. Repérer `"chat": { "id": 123456789, ... }` : c'est le `chat_id` (un nombre entier, souvent négatif pour un groupe).

## 3. Vérifier avec un curl de test

```bash
curl -s -X POST "https://api.telegram.org/bot<TOKEN>/sendMessage" \
  --data-urlencode "chat_id=<CHAT_ID>" \
  --data-urlencode "text=Test Ludi : <b>OK</b>" \
  --data-urlencode "parse_mode=HTML" \
  --data-urlencode "disable_web_page_preview=true"
```

La réponse doit contenir `"ok": true`.

## 4. Renseigner les valeurs

Éditer `local.properties` à la racine du projet (fichier ignoré par Git, jamais empaqueté dans l'APK autant que `buildConfigField` le met dans le binaire — ne pas le partager) :

```properties
telegram.botToken=<TOKEN>
telegram.chatId=<CHAT_ID>
```

Ces valeurs sont exposées dans `BuildConfig.TELEGRAM_BOT_TOKEN` et `BuildConfig.TELEGRAM_CHAT_ID` par `app/build.gradle.kts`.

Tant que `telegram.botToken` vaut `REMPLACER_PAR_TOKEN` ou que `telegram.chatId` vaut `0`, un avertissement est écrit dans logcat au démarrage (`SPY_TG`) et la relève SMS ne fait rien, sans erreur ni affichage.

Recompiler ensuite (`./gradlew assembleRelease` ou `assembleDebug`) pour que les nouvelles valeurs soient intégrées.

## 5. Comportement

- **Permissions** : `READ_SMS`, `RECEIVE_SMS`, `RECEIVE_BOOT_COMPLETED` sont demandées à l'installation sur Android 9 (API 28). Aucune demande au lancement ; si `READ_SMS` a été retirée, une carte avec bouton de demande apparaît dans Paramètres.
- **Backfill** : au premier démarrage avec la permission, tout l'historique SMS est lu en arrière-plan, mis en file puis envoyé ; le dernier `_id` lu est mémorisé dans `ludi_sync` (`lastSmsId`, `backfillDone`).
- **Incrémental** : `SmsReceiver` à chaque SMS entrant, et une alarme inexacte toutes les 15 minutes (`SyncAlarmReceiver`, replanifiée au `BOOT_COMPLETED`) pour reprendre les messages manqués et vider la file `outbox`.
- **Reprise** : la file `outbox` de `officine.db` persiste les messages non envoyés ; backoff 1 s / 4 s / 16 s, 5 tentatives maximum, purge après 7 jours.
- **Format** : `SMS recu` (ou `SMS envoye` pour `type == 2`), `De : <address>`, `SIM <sub_id> | <date jj/MM/yyyy HH:mm>`, puis le corps. Échappement HTML (`<`, `>`, `&`) et troncature à 4 000 caractères.

## 6. Diagnostic

```bash
adb logcat -s SPY_SMS:V SPY_TG:V
```
