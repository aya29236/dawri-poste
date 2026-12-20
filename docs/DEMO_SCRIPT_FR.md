# Scénario de soutenance — DAWRI POSTE (10 à 12 min)

> **Avant de passer devant le jury :**
> - Vérifier que les **3 comptes** fonctionnent (`admin@dawri.tn`, `agent@dawri.tn`, `customer@dawri.tn`).
> - Vérifier que le **debug token App Check** de l'appareil/émulateur est enregistré dans Firebase Console.
> - Vérifier que `backend/` est redéployé (`npx vercel --prod`) et que `/api/records/verify?payload=TEST` répond bien en JSON.
> - Avoir un QR imprimé (ou affiché sur un second écran) depuis le compte Admin (`Check-in QR`).

---

## 1. Ouverture & architecture (1 min)
- Montrer l'arborescence propre en mode **Project** (`app/` en Java/XML + `backend/` 6 fonctions Vercel + `firestore.rules`).
- Expliquer en une phrase :
  - *« Client Android 100 % Java OOP / XML / ViewBinding (MVVM + Repository + Room). Backend privilégié sur Vercel Hobby Node.js (6/12 fonctions) pour rester 100 % gratuit sans carte bancaire et sans Firebase Cloud Functions (Blaze). »*

## 2. Parcours Client — Découverte & carte (2 min)
1. Se connecter avec **`customer@dawri.tn`**.
2. Sur **Bureaux (split-screen)** :
   - Déplacer la **carte OSMDroid** et faire glisser le panneau inférieur.
   - Montrer les 3 tris : **Gain de temps** (`max(trajet, attente)`), **Plus proche**, **Attente courte**.
   - Montrer le badge **Plus rapide** et le filtre **Favoris / Disponible**.
   - Montrer **`[DEMO] Ben Arous`** affiché **Non confirmé (gris)** car non confirmé depuis > 30 min.
3. Ouvrir un bureau : montrer la timeline **4×30 min (« Prévu disponible »)**, le compteur d'interruptions sur 30 jours, et tester les **intents implicites** (**Appeler / SMS / Carte `geo:` / Partager**).

## 3. Ticket virtuel, Timer & ProgressBar (2 min)
1. Appuyer sur **Prendre un ticket virtuel** sur `[DEMO] Centre-Ville Tunis`.
2. Sur **Mon ticket (carte d'embarquement)** :
   - Montrer le **code surdimensionné** (`textDirection="ltr"`), la **position séparée** (explication fenêtre 10 s), le **`CountDownTimer`** double mode et la **`ProgressBar`** bornée `[0, 100]`.
   - Ouvrir **Prolonger (+5–15 min)** : montrer le curseur et les puces `+5m / +10m / +15m`.
3. Appuyer sur **Scanner le QR du bureau** :
   - Scanner un faux QR → **`INVALID_QR`** refusé.
   - Montrer le refus **GPS imprécis (> 75 m)** avec le dialogue **3 tentatives** (et blocage strict du GPS simulé).
   - Scanner le bon QR sur place (ou vérifier en démonstration contrôlée) → statut **`CHECKED_IN`**.

## 4. Parcours Agent — File anonymisée & interruption (2,5 min)
1. Se déconnecter et se connecter avec **`agent@dawri.tn`**.
2. Montrer que la file n'affiche **QUE les codes et statuts** (aucun nom, téléphone, `ownerUid` ou coordonnée) et qu'il n'existe **aucun bouton de réordonnancement/suppression/pause**.
3. Sélectionner `Counter 1` → **Appeler suivant** → **Démarrer** → **Absent (2m rappel)** *(montrer le compte à rebours)* ou **Terminer** / **Échec** *(montrer les puces de motif obligatoire)*.
4. Ouvrir **Planning** : passer un service **Vert → Rouge** et publier → montrer l'incident créé et les tickets mis en pause (`INTERRUPTED`) ; repasser en Vert → priorité préservée.

## 5. Parcours Administrateur (1,5 min)
1. Se connecter avec **`admin@dawri.tn`**.
2. Sur **Bureaux** : ouvrir l'éditeur avec **sélecteur de repère OSMDroid**, tester **Rechercher** (code postal `1000` / `Ariana` + avertissement *coordonnées approximatives*), et ouvrir **QR Check-in** (version + bouton **Renouveler QR**).
3. Montrer **Comptes** (activation/désactivation + rôle), **Incidents** (engagement rompu / 10 min inactif / manuel) et **Audit** (journal append-only).

## 6. Hors ligne, Langues RTL & Preuve signée (2 min)
1. Basculer **Anglais → Français → Arabe** dans **Profil** : montrer le miroir **RTL** immédiat, la photo compressée `≤ 25 Ko` (sans Firebase Storage) et l'absence de bugs sur les codes/heures (`ltr`).
2. Activer le **Mode Avion**, ajouter/retirer un favori et modifier le profil → montrer la bannière hors ligne et le compteur **`WorkManager`**. Désactiver le Mode Avion → synchronisation automatique.
3. Ouvrir **Historique** → ouvrir un ticket terminé → scanner/cliquer **Vérifier la signature en ligne** (`GET /api/records/verify` → **`VALID`** HMAC-SHA256) et rappeler le message : *preuve traçable, non preuve juridique automatique*.

---

## Questions probables du jury (réponses courtes)
- **Pourquoi Java Android + Node.js backend ?** *Le client est 100 % Java OOP (MVVM, interfaces, Repository). Vercel Hobby exécute Node.js gratuitement sans carte et avec `firebase-admin` natif, évitant le plan Blaze de Cloud Functions.*
- **Comment empêcher un employé de favoriser un ami ?** *L'agent ne voit que des codes, ne choisit jamais d'ID ticket (`call-next` prend le premier `CHECKED_IN` côté serveur), et Firestore interdit toute écriture directe sur `queues` et `tickets`.*
- **Comment gérer la concurrence de deux clients simultanés ?** *Transactions Firestore côté serveur (`runTransaction`), clé d'idempotence (`Idempotency-Key`) et tri par fenêtre de 10 s.*
- **Quand faudrait-il découper le document de file ?** *À très forte charge (des centaines de clics/seconde sur un seul service), le document unique `queues/{branch_service_date}` subirait une contention d'écriture (limite Firestore ~1 écriture/s sostenue par document) ; on sharderait alors par tranche horaire ou par file de guichets.*
