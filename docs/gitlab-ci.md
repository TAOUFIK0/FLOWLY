# Pipeline GitLab CI/CD

La pipeline est définie dans [`.gitlab-ci.yml`](../.gitlab-ci.yml).

> **Attention :** le dépôt est hébergé sur **GitHub** (`origin` → `github.com/TAOUFIK0/FLOWLY.git`), qui ignore ce fichier. La pipeline ne s'exécute que si le code est poussé sur un projet GitLab, ou si GitLab est configuré pour copier automatiquement le dépôt GitHub (*mirroring*).
>
> Sur GitHub, c'est l'équivalent **GitHub Actions** [`.github/workflows/ci.yml`](../.github/workflows/ci.yml) qui s'exécute à chaque pull request et à chaque push sur `main`.

## Vue d'ensemble

```
validate  ──►  build  ──►  deploy (manuel)
```

| Étape | Jobs | Branches |
|---|---|---|
| `validate` | `backend_validate`, `frontend_validate` | toutes |
| `build` | `build_backend_image`, `build_frontend_image` | toutes (images poussées sur `main` uniquement) |
| `deploy` | `deploy_staging` | `main` uniquement, déclenchement manuel |

## 1. Étape `validate` : vérifier que le code compile

| Job | Image | Commandes |
|---|---|---|
| `backend_validate` | `maven:3.9-eclipse-temurin-17` + service `mongo:7` | `cd backend` puis `mvn --batch-mode verify` (tests unitaires et d'intégration) |
| `frontend_validate` | `node:20-alpine` | `cd frontend`, `npm ci`, puis `npm run build` |

- Backend : Java 17, Spring Boot 2.7.18.
- Les résultats des tests sont publiés comme rapports JUnit, visibles dans l'onglet *Tests* de la pipeline.

### Tests du backend

| Type | Convention | Lancement | Outils |
|---|---|---|---|
| Unitaires | `*Test.java` | `mvn test` (Surefire) | JUnit 5, Mockito, AssertJ |
| Intégration | `*IT.java` | `mvn verify` (Failsafe) | `@SpringBootTest`, MockMvc, MongoDB |

- En local, les tests d'intégration démarrent un **MongoDB embarqué** (flapdoodle) : aucun serveur à lancer.
- En CI, le MongoDB embarqué ne connaît pas Ubuntu 24.04. La CI utilise donc un service `mongo:7`, sélectionné par deux variables : `SPRING_AUTOCONFIGURE_EXCLUDE` (désactive le MongoDB embarqué) et `SPRING_DATA_MONGODB_URI`.
- Frontend : React et Vite.

## 2. Étape `build` : construire les images Docker

| Job | Contexte | Tag de l'image |
|---|---|---|
| `build_backend_image` | `./backend` | `$CI_REGISTRY_IMAGE/backend:$CI_COMMIT_SHORT_SHA` |
| `build_frontend_image` | `./frontend` | `$CI_REGISTRY_IMAGE/frontend:$CI_COMMIT_SHORT_SHA` |

- Les jobs utilisent **Docker-in-Docker** (`docker:27.5.1-cli` et le service `docker:27.5.1-dind`, TLS désactivé, `DOCKER_HOST=tcp://docker:2375`).
- Les images sont **poussées sur le GitLab Container Registry** uniquement sur la branche par défaut (`$CI_DEFAULT_BRANCH`). Sur les autres branches, elles sont seulement construites, pour vérifier que les Dockerfiles fonctionnent.

### Dockerfiles (multi-étapes)

| Service | Étape de build | Image finale |
|---|---|---|
| Backend | `maven:3.9-eclipse-temurin-17` → `mvn package -DskipTests` | `eclipse-temurin:17-jre-alpine`, `java -jar app.jar`, port 8080 |
| Frontend | `node:20-alpine` → `npm run build` (`VITE_API_URL=/api`, `VITE_WS_URL=/ws`) | `nginx:1.25-alpine`, port 3001 |

## 3. Étape `deploy` : `deploy_staging`

- Disponible **uniquement sur `main`**, lancée **manuellement** (bouton ▶ dans GitLab).
- Se connecte en SSH au serveur de staging, puis exécute :

  ```sh
  cd $STAGING_APP_PATH && docker compose up -d --build
  ```

- Apparaît dans GitLab sous **Operate → Environments → `staging`**.

### Variables à définir

À ajouter dans *Settings → CI/CD → Variables* :

| Variable | Rôle | Recommandation |
|---|---|---|
| `STAGING_HOST` | adresse du serveur de staging | |
| `STAGING_USER` | utilisateur SSH | |
| `STAGING_SSH_PRIVATE_KEY` | clé privée SSH (ed25519) | *Masked* + *Protected* |
| `STAGING_APP_PATH` | dossier du projet sur le serveur | |
| `STAGING_URL` | URL affichée dans l'environnement GitLab | |

GitLab fournit automatiquement `CI_REGISTRY`, `CI_REGISTRY_IMAGE`, `CI_REGISTRY_USER`, `CI_REGISTRY_PASSWORD`, `CI_COMMIT_SHORT_SHA`, `CI_COMMIT_BRANCH` et `CI_DEFAULT_BRANCH`.

## Cache

Clé du cache : `$CI_COMMIT_REF_SLUG`, soit un cache séparé pour chaque branche.

| Dossier | Contenu |
|---|---|
| `.m2/repository/` | dépendances Maven (grâce à `MAVEN_OPTS=-Dmaven.repo.local=.m2/repository`) |
| `frontend/node_modules/` | dépendances npm |

## Limites connues

1. **La pipeline ne s'exécute pas** tant que le dépôt est seulement sur GitHub.
2. **Le déploiement n'utilise pas les images du registry.** `docker compose up --build` reconstruit tout sur le serveur, à partir des fichiers déjà présents. Il n'y a pas de `git pull` : si le code du serveur n'est pas mis à jour à la main, l'ancienne version est redéployée.
3. **`STAGING_APP_PATH` et `STAGING_URL` ne sont pas vérifiées.** Si `STAGING_APP_PATH` est vide, `cd` se place dans le dossier personnel de l'utilisateur SSH.
4. **`ssh-keyscan` accepte la clé du serveur sans la vérifier**, ce qui expose à une attaque de type « man-in-the-middle ». Il vaut mieux enregistrer l'empreinte connue du serveur dans une variable `SSH_KNOWN_HOSTS`.
