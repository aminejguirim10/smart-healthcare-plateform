# CHU Atlas — Plateforme hospitalière connectée

CHU Atlas est un projet pédagogique de **Service-Oriented Computing (GINF, 2026–2027)**. Il met en œuvre une architecture de services pour un scénario de suivi à domicile : portail patient, télémétrie, dossier médical, assurance et orchestration d'une prise en charge.

> **Avertissement** — Cette application est une démonstration. Les personnes, identifiants, mesures et dossiers sont synthétiques. Les tarifs et le score NEWS2 sont indicatifs : le projet ne constitue ni un dispositif médical, ni un calcul officiel de la CNAM, ni un outil de décision clinique.

## Fonctionnalités principales

- Portail patient : consultation du dossier, gestion des rendez-vous et mise à jour des coordonnées.
- Dossier médical à la demande via GraphQL, avec historique, alertes et fiche d'intervention.
- Télémétrie gRPC pour les constantes vitales simulées et la détection d'événements critiques.
- Services REST et SOAP pour le portail et les opérations d'assurance.
- Orchestration d'une prise en charge : coordination des services, suivi persistant et traitement des répétitions avec une clé d'idempotence.
- Authentification centralisée avec Keycloak et supervision avec Prometheus et Grafana.

## Architecture

```mermaid
flowchart TB
    Patient[Patient ou professionnel] --> Web[Client web React]
    Web -->|OIDC| Keycloak[Keycloak]
    Web --> Gateway[API Gateway]
    Gateway --> REST[Portail REST]
    Gateway --> SOAP[Assurance SOAP]
    Gateway --> GraphQL[Dossier GraphQL]
    Gateway --> Workflow[Orchestrateur]
    IoT[Simulateur IoT] -->|gRPC| Telemetry[Télémétrie]
    Workflow --> REST
    Workflow --> SOAP
    Workflow --> GraphQL
    Workflow --> Telemetry
    REST --> DB1[(PostgreSQL portail)]
    SOAP --> DB2[(PostgreSQL assurance)]
    GraphQL --> DB3[(PostgreSQL dossier)]
    Workflow --> DB4[(PostgreSQL workflows)]
    Prometheus[Prometheus] -->|Actuator / métriques| Services[Services applicatifs]
    Grafana[Grafana] --> Prometheus
```

Les services métier et les bases de données communiquent sur les réseaux Docker Compose. Les bases ont des volumes et des réseaux de persistance distincts. Les ports des bases et des services métier ne sont pas publiés sur l'hôte.

| Service Compose | Protocole / port interne | Rôle |
|---|---|---|
| `web` | HTTP `80` dans le conteneur | Interface React servie par Nginx |
| `keycloak` | HTTP `8080` dans le conteneur | Authentification et realm de démonstration |
| `gateway` | HTTP `8080` dans Compose | Point d'entrée des API |
| `rest-portail` | REST `8082` | Profil patient, rendez-vous et opérations du portail |
| `soap-assurance` | SOAP `8081` | Droits et feuilles de soins simulés |
| `graphql-dashboard` | GraphQL `8083` | Accès ciblé au dossier médical et à la fiche d'intervention |
| `grpc-telemetrie` | HTTP `8084`, gRPC `9090` | API de télémétrie et flux gRPC des mesures |
| `orchestrator` | HTTP `8085` | Coordination du workflow de prise en charge |
| Services applicatifs | Actuator `9091` | Santé et métriques Prometheus, réseau interne uniquement |

Le port hôte `9090` est celui de l'interface Prometheus. Le port gRPC `9090` de `grpc-telemetrie` appartient à un autre conteneur et reste interne au réseau Docker : il n'y a pas de conflit.

## Prérequis

- Docker Desktop avec Docker Compose v2.
- Git pour récupérer le projet.

Pour le développement sans Docker, utiliser Java 17 ou supérieur avec Maven, ainsi que Node.js 22 pour le client web. Le mode local nécessite également les services de dépendance, notamment PostgreSQL et Keycloak ; Docker Compose reste le démarrage recommandé.

## Démarrage rapide

1. Créer le fichier local `.env` à partir du modèle :

   ```powershell
   Copy-Item .env.example .env
   ```

   Avec Bash ou Git Bash, utiliser `cp .env.example .env`.

2. Ouvrir `.env` et remplacer les valeurs de démonstration par des secrets locaux uniques. En particulier, Compose exige les paramètres d'administration Keycloak, les mots de passe des comptes de démonstration, les mots de passe PostgreSQL et `GRAFANA_ADMIN_PASSWORD`. Ne partagez pas ces valeurs et ne les ajoutez pas au dépôt.

3. Vérifier la configuration puis démarrer la stack :

   ```sh
   docker compose --env-file .env config --quiet
   docker compose --env-file .env up -d --build --wait --wait-timeout 900
   ```

4. Vérifier l'état des conteneurs :

   ```sh
   docker compose ps
   ```

Le premier démarrage peut prendre quelques minutes : les bases de données démarrent, Keycloak est initialisé et les services appliquent leurs migrations.

### Adresses locales

| Interface | Adresse par défaut | Remarque |
|---|---|---|
| Client web | <http://localhost:3000> | Interface de démonstration |
| Keycloak | <http://localhost:8180> | Serveur d'identité |
| API Gateway | <http://localhost:8000> | Point d'entrée des API |
| Swagger REST | <http://localhost:8000/swagger-ui.html> | Documentation interactive du portail |
| GraphiQL | <http://localhost:8000/graphiql> | Explorateur GraphQL |
| WSDL | <http://localhost:8000/ws/dossier-patient?wsdl> | Contrat SOAP exposé par la gateway |
| Grafana | <http://localhost:9001> | Port lié à l'interface locale uniquement |
| Prometheus | <http://localhost:9090> | Port lié à l'interface locale uniquement |

Les ports hôtes sont configurables dans `.env` avec `WEB_PORT`, `KEYCLOAK_PORT`, `GATEWAY_PORT`, `GRAFANA_PORT` et `PROMETHEUS_PORT`. Les valeurs par défaut évitent notamment d'exposer la gateway sur le port `8080` de l'hôte. Les ports `8081` à `8085` et `9091` restent internes à Compose.

L'utilisateur d'administration Grafana est défini par `GRAFANA_ADMIN_USER` (valeur par défaut : `admin`) et son mot de passe par `GRAFANA_ADMIN_PASSWORD`. Après une première initialisation, Grafana conserve son compte dans le volume `grafana-data` ; modifier `.env` seul ne réinitialise donc pas un mot de passe déjà enregistré.

## Scénario de prise en charge

Lorsqu'une mesure simulée déclenche une alerte, l'orchestrateur coordonne les services concernés :

1. La télémétrie reçoit les constantes ou l'événement de chute via gRPC.
2. Le service d'assurance vérifie les droits et peut émettre une feuille de soins de démonstration.
3. Le portail REST enregistre la mission d'ambulance et le rendez-vous d'urgence.
4. GraphQL consolide les informations dans une fiche d'intervention.

Les opérations répétées sont protégées par une clé `Idempotency-Key`. En cas d'échec en cours de workflow, l'orchestrateur conserve l'état d'exécution et tente les compensations prévues par le scénario.

## Données de démonstration et limites

Les données patients et les dossiers sont synthétiques. Les identifiants de démonstration sont provisionnés par Keycloak ; les noms d'utilisateur et mots de passe configurés localement ne doivent être utilisés qu'avec cette stack.

Les montants affichés sont des **hypothèses de démonstration en dinars tunisiens (DT)** : 50 DT pour une consultation générale, 70 DT pour une consultation spécialisée et 180 DT pour une nuitée. Le plafond simulé de 450 DT est une référence indicative pour un assuré sans personne à charge, et non un calcul officiel CNAM. Les prix et règles réels dépendent des conditions applicables et doivent être vérifiés auprès des organismes concernés.

Le score NEWS2 est calculé à des fins pédagogiques. Les mesures manquantes peuvent rendre le score incomplet ; aucune alerte du projet ne doit être utilisée pour une décision médicale réelle.

## Développement et tests

### Client web

```sh
cd web
npm ci
npm run dev
```

Le serveur Vite utilise la gateway locale sur `http://localhost:8000` pour les appels API. La stack backend doit donc être démarrée séparément, par exemple avec Docker Compose.

### Tests Java

Chaque service possède son propre projet Maven. Pour tester un module :

```sh
cd services/rest-portail
mvn --batch-mode test
```

Remplacer `rest-portail` par le nom du module voulu : `gateway`, `graphql-dashboard`, `grpc-telemetrie`, `orchestrator` ou `soap-assurance`. Certains tests de persistance nécessitent PostgreSQL et les variables `PORTAL_TEST_DB_URL`, `PORTAL_TEST_DB_USERNAME` et `PORTAL_TEST_DB_PASSWORD`.

### Test de bout en bout Compose

Le workflow CI exécute les tests des six services Java, construit le client web, valide Compose et lance un scénario d'intégration. Pour exécuter ce dernier localement, installer Bash et `jq`, puis démarrer la stack comme indiqué plus haut et lancer :

```sh
bash ./scripts/compose-e2e.sh
```

### Journalisation et arrêt

```sh
docker compose logs -f gateway
docker compose down
```

`docker compose down` arrête les conteneurs sans supprimer les données persistées. Pour supprimer également les volumes locaux — bases, Keycloak et supervision — utiliser `docker compose down -v`. **Cette dernière commande efface les données de démonstration de manière irréversible.**

## Contrats d'API

- REST / OpenAPI : [`docs/openapi-portail.yaml`](docs/openapi-portail.yaml)
- SOAP / WSDL : [`docs/dossier-patient.wsdl`](docs/dossier-patient.wsdl)
- GraphQL SDL : [`docs/schema.graphqls`](docs/schema.graphqls)
- gRPC / Protocol Buffers : [`docs/telemetrie.proto`](docs/telemetrie.proto)

## Technologies

Java 17, Spring Boot 3.4, Apache CXF, Spring GraphQL, gRPC Java, Spring Cloud Gateway, PostgreSQL, Flyway, Keycloak, React 19, Vite, Tailwind CSS, Fluent UI, Docker Compose, Prometheus et Grafana.

## Contributeurs

- Mohamed Amine Jguirim
- Fares Tekaya
