# Plan détaillé du rapport universitaire — DAWRI POSTE

## 1. Introduction et problématique
- Congestion dans les bureaux de poste et manque de visibilité sur la disponibilité réelle des services.
- Objectifs : réduire le temps d'attente ressenti, empêcher le favoritisme (ordre déterministe), fonctionner en mode dégradé hors ligne, et rester **100 % gratuit** (sans carte bancaire).
- Hors périmètre : paiements, chat, IA, kiosques physiques, Firebase Storage, Google Maps payant.

## 2. Analyse des besoins & correspondance au barème (`100 pts + 20 pts bonus`)
- Tableau de traçabilité : Interfaces & Navigation (20), Fonctionnalités principales (25), `CountDownTimer` (10), `ProgressBar` (10), Backend distant (10), Sync locale/cloud (10), Gestion des données (10), Bonus GPS/OSMDroid (5), Intents implicites (5), Multimédia QR (5), Notifications FCM (5).

## 3. Architecture logicielle & choix techniques
- **Schéma d'architecture global (à insérer depuis `phase1_architecture_plan.md`)**.
- Client Android **Java / XML / ViewBinding** : MVVM + Repository + Injection manuelle (`AppContainer`) + Room comme source unique de vérité (`MemoryCacheSettings` sur Firestore).
- Backend **Vercel Hobby (6 fonctions Node.js)** vs Firebase Cloud Functions (Blaze) : compromis coût / sécurité / cold starts.
- Cartographie libre **OSMDroid / OpenStreetMap** + `FusedLocationProviderClient` avec repli natif `LocationManager`.
- Couche d'enrichissement postale en lecture seule (`PostalLookupSource` + dataset ouvert `tunisia-postal-codes.json`).

## 4. Conception des données & confidentialité
- **Séparation stricte privé / anonymisé** : `tickets/{id}` (propriétaire/admin uniquement) vs `queues/{branch_service_date}` (codes seuls, zéro `ownerUid`, zéro coordonnée).
- Modèle relationnel **Room SQLite** (8 entités) et périmètre strict de `PendingAction` (uniquement `FAVORITE_ADD`, `FAVORITE_REMOVE`, `PROFILE_UPDATE`, `PREFS_UPDATE` avec coalescence par `targetKey`).
- Règles de sécurité Firestore (`firestore.rules`) fondées uniquement sur les **custom claims** Firebase Auth.

## 5. Moteur de file d'attente & disponibilité
- **Diagramme d'états du ticket** (`WAITING` → `ARRIVAL_REQUIRED` → `CHECKED_IN` → `CALLED` → `IN_SERVICE` → `COMPLETED` / `FAILED` / `NO_SHOW` / `CANCELLED` / `INTERRUPTED`).
- Algorithme de tri par **fenêtre de 10 secondes** + distance + timestamp serveur + verrou de préemption.
- Formules :
  - `temps_estime = temps_restant + (devant / guichets) * moyenne_glissante_20`
  - `score_gain_de_temps = max(temps_trajet, temps_attente)` *(trajet parallèle à l'attente)*
  - `avancement = clamp(((baseline - devant_maintenant) / baseline) * 100, 0, 100)`
  - `statut_effectif = (maintenant - lastConfirmedAt > 30 min) ? UNCONFIRMED : statut`
- Stratégie d'expiration sans Redis : lazy sweep + heartbeat 30 s + cron quotidien Vercel + workflow GitHub Actions optionnel (5 min).
- Politique d'engagement sur 2 heures : rupture d'engagement, `interruptionCount30d`, reprise prioritaire avec nouveau délai.

## 6. Sécurité & fiabilité
- Double vérification serveur : Firebase Auth ID Token + App Check (debug en dev, Play Integrity en release, sans `consume: true` pour préserver les retries idempotents).
- Rate limiting transactionnel dans Firestore (`rateLimits/{uid}`).
- Check-in anti-fraude : QR versionné (`DAWRI:vN:<branchId>:<token>`), `LocationCompat.isMock()`, précision `≤ 75 m` (refus strict après 3 essais), fraîcheur `≤ 60 s`, rayon par défaut `120 m`.
- Signature **HMAC-SHA256** des preuves de service avec rotation par `keyId` et endpoint public `/api/records/verify` *(trace vérifiable, non preuve légale automatique)*.

## 7. Interface UX/UI, accessibilité & internationalisation
- Palette Material 3 vive (Indigo `#4F46E5`, Teal `#0D9488`, Coral `#F9736B`), modes clair et sombre (filtre `ColorMatrix` sur les tuiles OSMDroid).
- Statuts toujours représentés par **icône + libellé + couleur** (accessibilité daltoniens).
- Support complet **EN / FR / AR (185 clés par langue)** avec vérification RTL (`textDirection="ltr"` sur codes, timers, téléphones).

## 8. Tests, optimisation & limites
- Tests unitaires backend (`node --test` : 14/14 réussis) et Android (`JUnit`).
- Vérification des **10 tests d'acceptation**.
- Minification **R8 / ProGuard** sur le build `release`.
- **Scalabilité** : quotas Spark (50K lectures / 20K écritures par jour) et point de rupture du document unique `queues/{branch_service_date}` (proposition de sharding à grande échelle).

## 9. Conclusion & perspectives
- Bilan technique et pistes d'évolution (kiosques, estimation de temps de trajet routier réelle, sharding des files, déploiement Play Integrity en production).
