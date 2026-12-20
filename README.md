# DAWRI POSTE — Application de file d'attente virtuelle et disponibilité de services

**Projet universitaire — 100 % gratuit, sans carte bancaire**  
Android **Java + XML + ViewBinding** (Material 3, MVVM) · **Firebase Spark** (Auth, Firestore, FCM, App Check) · **Vercel Hobby Serverless** (Node.js — 6 fonctions) · **OSMDroid / OpenStreetMap** · **CameraX + ML Kit QR**.

> [!IMPORTANT]
> Les bureaux préchargés sont clairement étiquetés **`[DEMO]`** (données fictives du Grand Tunis). Aucun logo officiel de La Poste Tunisienne n'est utilisé.

---

## 1. Architecture générale

```text
Android Client (Java, XML, ViewBinding, Single Activity)
  Fragment ──► ViewModel (LiveData) ──► Repository
                                          ├──► Room SQLite (source unique de vérité UI)
                                          ├──► WorkManager (sync hors ligne sûre uniquement)
                                          ├──► Firestore SDK (MemoryCacheSettings)
                                          └──► OkHttp HTTPS (Bearer ID + X-Firebase-AppCheck + Idempotency-Key)
                                                    │
                                                    ▼
                                   Vercel Hobby (6 Serverless Functions)
                                     ├── api/queue/[action].js    (join, checkin, call-next, start, complete, absent, extend, cancel, tick)
                                     ├── api/branch/[action].js   (status, incident)
                                     ├── api/admin/[action].js    (roles, users, branches, services, branch-qr, ticket-cancel, config)
                                     ├── api/records/verify.js    (GET public HMAC-SHA256)
                                     ├── api/postal/lookup.js     (GET admin proxy)
                                     └── api/cron/expire.js       (CRON_SECRET sweep)
                                                    │
                                                    ▼
                                Firebase Admin SDK (transactions, custom claims, FCM)
```

### Pourquoi Vercel au lieu de Firebase Cloud Functions ?
Les **Cloud Functions** exigent le passage au plan payant **Blaze** (carte bancaire). Les **Vercel Serverless Functions (plan Hobby)** offrent un runtime Node.js **100 % gratuit sans carte**, avec la même frontière de sécurité (`firebase-admin` côté serveur).

### Respect de la limite Hobby (12 fonctions max)
Toutes les routes backend sont regroupées en **6 fichiers** grâce aux handlers dynamiques `[action].js` et aux rewrites dans `backend/vercel.json`.

---

## 2. Prérequis et installation (100 % gratuit)

### A. Projet Firebase (Plan Spark)
1. Créer le projet `dawri-poste` sur [Firebase Console](https://console.firebase.google.com/).
2. Ajouter l'application Android **`tn.dawri.poste`** et placer `google-services.json` dans `app/` *(non versionné)*.
3. Activer :
   - **Authentication → Email/Password**
   - **Firestore Database** (Standard, région Europe, mode production)
   - **Cloud Messaging API (V1)**
   - **App Check** *(voir section 3 ci-dessous)*
   - **NE PAS activer Firebase Storage** (les avatars sont compressés en JPEG Base64 `128×128`, `≤ 25 Ko`).
4. Déployer les règles et index :
   ```cmd
   firebase deploy --only firestore:rules,firestore:indexes
   ```

### B. Backend Vercel (`backend/`)
1. Installer les dépendances et exécuter les tests unitaires :
   ```cmd
   cd backend
   npm install
   node --test test/*.test.js
   ```
2. Créer les 3 comptes de démo dans **Firebase Console → Authentication → Users** :
   - `admin@dawri.tn` (copier l'UID → `SEED_ADMIN_UID`)
   - `agent@dawri.tn` (copier l'UID → `SEED_AGENT_UID`)
   - `customer@dawri.tn` (rôle `customer` par défaut)
3. Copier `backend/.env.example` → `backend/.env` (ignoré par Git), renseigner la clé privée Service Account Firebase (téléchargée **hors du dépôt Git**), et lancer le seed sécurisé :
   ```cmd
   node --env-file=.env scripts/seed.js --confirm-prod
   ```
   Puis remettre `ALLOW_SEED=false` dans `backend/.env`.
4. Déployer sur Vercel (Hobby gratuit) :
   ```cmd
   npx vercel --prod
   ```
5. Configurer les **Environment Variables** dans Vercel Dashboard (`Production`) :
   - `FIREBASE_PROJECT_ID` (`Config`)
   - `FIREBASE_CLIENT_EMAIL` (`Config`)
   - `RECORD_SIGNING_KEY_ID` = `k1` (`Config`)
   - `FIREBASE_PRIVATE_KEY` (`Secret`)
   - `RECORD_SIGNING_SECRET` (`Secret`, 64 hex)
   - `CRON_SECRET` (`Secret`)
   - `NOMINATIM_CONTACT_EMAIL` *(optionnel)*
   - **Ne jamais ajouter `ALLOW_SEED` sur Vercel.**

### C. Configuration locale Android (`local.properties`, ignoré par Git)
```properties
VERCEL_API_BASE_URL=https://dawri-poste-backend.vercel.app
OSM_USER_AGENT=DawriPoste/1.0 (university-project)
```
Puis **Sync Project with Gradle Files** dans Android Studio.

---

## 3. Guide App Check gratuit (démo vs release)

Aucun compte Google Play Developer (25 \$) n'est requis pour la soutenance :

- **Build `debug` (`app/src/debug/.../AppCheckInstaller.java`)** : installe `DebugAppCheckProviderFactory` *(jamais inclus dans le build `release`)*.
  1. Lancer l'application debug sur l'émulateur ou le téléphone.
  2. Filtrer Logcat par **`DebugAppCheckProvider`** pour copier le secret UUID.
  3. L'ajouter dans **Firebase Console → App Check → `tn.dawri.poste` → ⋮ → Manage debug tokens**.
- **Build `release` (`app/src/release/.../AppCheckInstaller.java`)** : installe `PlayIntegrityAppCheckProviderFactory` pour la sécurité en production.
- **Côté serveur (`backend/lib/authMiddleware.js`)** : `verifyToken()` est appelé **sans** `consume: true` afin de ne pas casser les tentatives automatiques OkHttp après un timeout réseau. La protection anti-rejeu repose sur `Idempotency-Key`.

---

## 4. Stratégie d'expiration gratuite (rappel GitHub Actions cron)

1. **Lazy sweep** au début de chaque appel `/api/queue/*`.
2. **Heartbeat** `POST /api/queue/tick` toutes les 30 secondes tant qu'un écran client ou agent est actif.
3. **Cron quotidien Vercel Hobby** (`0 3 * * *` UTC) sur `/api/cron/expire` protégé par `CRON_SECRET`.
4. **Rappel optionnel — Cron externe gratuit toutes les 5 min (GitHub Actions)** :  
   Le workflow [`.github/workflows/cron-expire.yml`](.github/workflows/cron-expire.yml) est déjà prêt ! Une fois le projet poussé sur GitHub, ajoutez deux secrets dans **GitHub Repo → Settings → Secrets and variables → Actions** :
   - `VERCEL_API_BASE_URL` = `https://dawri-poste-backend.vercel.app`
   - `CRON_SECRET` = *(la même valeur que sur Vercel)*

---

## 5. Couverture des 10 tests d'acceptation

| # | Test | Où il est vérifié |
| --- | --- | --- |
| 1 | Deux clients rejoignent ensemble dans la bonne fenêtre de 10 s | `backend/test/queueEngine.test.js` + transaction `joinTicket` |
| 2 | Un agent ne peut ni écrire un ticket/file ni lire `ownerUid`/coordonnées | `firestore.rules` + `sanitizeQueueEntry` |
| 3 | Un utilisateur ne peut pas s'attribuer un rôle | `firestore.rules` (`users/{uid}` allowlist + custom claims serveur) |
| 4 | Client non enregistré passé puis marqué `NO_SHOW` après délai | `evaluateSweep` + `markAbsent` (rappel 2 min) |
| 5 | QR invalide/mauvais bureau, GPS mock, mauvaise précision (> 75 m) ou hors rayon (120 m) refusés | `QrScannerFragment.java` + `validateCheckInGps` |
| 6 | Deuxième prolongation refusée | `extendTicket` (`extensionUsed == true` → HTTP 409) |
| 7 | Service vert → rouge : notification, incident, `interruptionCount30d++`, priorité préservée + nouveau délai | `backend/lib/branchService.js` + `branchService.test.js` |
| 8 | Statut périmé (> 30 min) passe gris immédiatement et bloque les tickets | `DateTimeUtils.computeEffectiveStatus` + `timeUtils.js` |
| 9 | Données visibles hors ligne + favori basculé hors ligne fusionné & resynchronisé | `PendingActionEntity` (unique `targetKey`) + `SyncPendingActionsWorker` |
| 10 | Service terminé → preuve signée HMAC-SHA256 vérifiable via `/api/records/verify` | `signingService.js` + `ServiceRecordFragment.java` |

---

## 6. Commandes utiles

```cmd
# Tests backend (Node.js)
node --test backend/test/*.test.js

# Build & tests unitaires Android
.\gradlew.bat assembleDebug testDebugUnitTest --no-daemon

# Vérification R8 / ProGuard (release non signé)
.\gradlew.bat assembleRelease --no-daemon
```

## 7. Confidentialité et limites
- La preuve de service signée HMAC-SHA256 est une **trace vérifiable** pour réclamation, **pas une preuve juridique automatique**.
- Les statuts sont affichés comme **« Prévu disponible »**, jamais « Garanti ».
- Aucune donnée de localisation n'est historisée. Les coordonnées issues de `tunisia-postal-codes.json` sont marquées comme **approximatives**.
