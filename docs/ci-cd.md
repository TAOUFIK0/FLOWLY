# CI/CD — GitHub Actions

La pipeline est définie dans [`.github/workflows/ci.yml`](../.github/workflows/ci.yml). Elle s'exécute :

- à chaque **pull request**, quelle que soit la branche cible ;
- à chaque **push sur `main`**, qui publie en plus les images Docker.

Le résultat apparaît dans l'onglet **Checks** de chaque pull request et dans l'onglet **Actions** du dépôt : <https://github.com/TAOUFIK0/FLOWLY/actions>.

> L'équivalent GitLab ([`.gitlab-ci.yml`](../.gitlab-ci.yml)) est décrit dans [gitlab-ci.md](gitlab-ci.md).

## Vue d'ensemble

```
            ┌──────────────────────────┐
            │ backend                  │
 PR / push ─┤  mvn test → mvn verify   ├──┐
            └──────────────────────────┘  │    ┌──────────────────────────────┐
            ┌──────────────────────────┐  ├───►│ docker (backend, frontend)   │
            │ frontend                 │  │    │  build · push GHCR sur main  │
            │  npm ci → npm run build  ├──┘    └──────────────────────────────┘
            └──────────────────────────┘
```

Les jobs `backend` et `frontend` tournent en parallèle. Le job `docker` ne démarre que si les deux réussissent.

## Jobs

### 1. `backend` : tests unitaires et d'intégration

| Étape | Commande | Ce qui est vérifié |
|---|---|---|
| Tests unitaires | `mvn -B test` | 39 tests `*Test` (JUnit 5, Mockito, AssertJ) |
| Tests d'intégration | `mvn -B verify` | 18 tests `*IT` (`@SpringBootTest`, MockMvc, MongoDB) |
| Rapports | `upload-artifact` | rapports Surefire et Failsafe, téléchargeables même si un test échoue |

- Environnement : Java 17 (Temurin), avec cache Maven.
- Base de données : service `mongo:7`. Deux variables le sélectionnent :

  ```yaml
  SPRING_AUTOCONFIGURE_EXCLUDE: org.springframework.boot.autoconfigure.mongo.embedded.EmbeddedMongoAutoConfiguration
  SPRING_DATA_MONGODB_URI: mongodb://localhost:27017/collab_test
  ```

  La première désactive le MongoDB embarqué, qui ne connaît pas Ubuntu 24.04. La seconde pointe vers le service.

### 2. `frontend` : build de production

`npm ci` puis `npm run build`, sur Node 20 avec cache npm. Le job échoue si le code React ne compile pas.

### 3. `docker` : images

Ce job tourne deux fois en parallèle (matrice `backend` / `frontend`).

| Événement | Action |
|---|---|
| Pull request | build de l'image seulement, pour vérifier que le Dockerfile fonctionne |
| Push sur `main` | build et **publication** sur GitHub Container Registry |

Images publiées :

- `ghcr.io/taoufik0/flowly-backend:<sha>` et `:latest`
- `ghcr.io/taoufik0/flowly-frontend:<sha>` et `:latest`

L'authentification utilise le `GITHUB_TOKEN` fourni automatiquement : aucun secret à configurer. Le cache Docker de GitHub Actions accélère les builds suivants.

## Tests du backend

| Type | Fichiers | Commande locale | Base de données |
|---|---|---|---|
| Unitaires | `backend/src/test/java/**/*Test.java` | `mvn test` | aucune (dépendances simulées avec Mockito) |
| Intégration | `backend/src/test/java/**/integration/*IT.java` | `mvn verify` | MongoDB embarqué, démarré automatiquement |

### Couverture

| Classe testée | Unitaires | Intégration |
|---|---|---|
| `JwtUtil` | génération, validation, token expiré, mauvaise clé, token malformé | — |
| `AuthService` / `/api/auth` | inscription, email ou nom déjà pris, connexion | inscription, mot de passe haché, validation des champs, connexion |
| `ProjectService` / `/api/projects` | création, fusion des projets, rôles, statistiques | invitations (200, 403, 409, 400), acceptation, changement de rôle |
| `TaskService` / `/api/tasks` | création, mise à jour, notifications, commentaires | création, liste, statut, statistiques du tableau de bord, commentaire, suppression |
| `NotificationService` | envoi, WebSocket hors ligne, invitation, lecture | via les parcours ci-dessus |

### Lancer les tests en local

```sh
cd backend
mvn test     # tests unitaires seulement (quelques secondes)
mvn verify   # tests unitaires + tests d'intégration
```

Au premier lancement, `mvn verify` télécharge MongoDB 5.0.5, ce qui prend environ une minute. Les lancements suivants sont rapides.

## Règles de travail

1. Ne pas pousser directement sur `main` : créer une branche (`feature/…`, `fix/…`, `docs/…`) et ouvrir une pull request.
2. Fusionner une PR uniquement si tous les checks sont verts.
3. Pour qu'une PR ne puisse pas être fusionnée sans pipeline verte, activer la protection de `main` : *Settings → Branches → Add rule*, cocher *Require status checks to pass*, puis sélectionner les jobs `Backend`, `Frontend` et `Docker`.

## En cas d'échec

| Job en échec | Où regarder |
|---|---|
| `backend` | logs du job, puis l'artefact `rapports-tests-backend` (détail de chaque test) |
| `frontend` | logs de `npm run build` : erreur d'import ou de syntaxe |
| `docker` | logs de `build-push-action` : Dockerfile ou fichier manquant |

Pour reproduire en local : `mvn verify` dans `backend/`, `npm ci && npm run build` dans `frontend/`.
