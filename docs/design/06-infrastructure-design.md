# Infrastructure Design

**Status: Approved and complete.** Phase 1 prepares a local infrastructure stack. The reviewer application deployment adds the backend and SPA services after implementation.

## Compose and ports

Use the root `compose.yaml` and the Compose project network. Use service DNS internally and publish host ports on loopback. Default host ports are PostgreSQL 5433, Spring Boot 8080, Keycloak 8081, Redis 6379, RabbitMQ 5672, RabbitMQ management 15672, and React 5173. Phase 1 starts PostgreSQL, Keycloak, Redis, and RabbitMQ. Spring Boot and React ports are reserved for their respective application phases.

Use named PostgreSQL and RabbitMQ volumes. Keep Redis disposable. Reuse neither the legacy Compose volume nor an unknown local schema automatically. On a fresh volume, the PostgreSQL initialization script creates both databases and owners before Keycloak is ready to start. Existing volumes skip initialization. To adopt an existing database, inspect permissions and schema, preserve existing data, and review how it will enter Flyway before making changes.

Keycloak waits for PostgreSQL's authenticated queries to succeed for both databases. Keycloak checks management readiness, Redis uses PING, and RabbitMQ checks listener connectivity. The application deployment will check API readiness after migrations without making Redis or RabbitMQ availability a prerequisite for booking correctness.

Health probes use the images' bundled tools: PostgreSQL `psql`, Keycloak `/bin/bash` with a TCP redirect, Redis `redis-cli`, and `rabbitmq-diagnostics`. Keycloak explicitly enables health on its internal HTTP management interface at port 9000. The probe checks `/health/ready` without assuming curl or wget is installed.

Image tags in `.env.example` are candidate pins until pulls and startup succeed. The eventual reviewer stack uses a Maven Wrapper and Java 21 multi-stage backend image and a pinned Node 24 build that serves the built React SPA from a pinned static server. Keep the assessment deployment single-instance and reproducible on one local machine.

## Local configuration

Copy `.env.example` to an ignored `.env` if one has not been created. Fill each password with a distinct random value. Never paste a rendered Compose configuration into logs or commit the local file. Changes to credentials in `.env` do not rotate credentials already stored in a PostgreSQL or RabbitMQ volume or an imported realm. Do not recreate volumes to apply configuration changes without explicit approval.

The old nested Compose definition has been replaced by the root definition. This does not stop or remove an existing stack. If Docker Desktop already publishes 5433, inspect it with `docker ps --filter publish=5433`. Override the new stack's `POSTGRES_HOST_PORT` to a free port such as 5434 without stopping or removing the old stack. Keep the new Compose project name and volume names distinct from existing data.

Run Compose from the repository root, or use `docker compose --project-directory D:\tixora -f D:\tixora\compose.yaml` from another directory in this workspace. Compose reads `.env` for interpolation. A JVM started directly on the host does not load that file automatically.

| Backend execution | Datasource | HTTP listener |
|---|---|---|
| Host JVM | Default host `localhost`. Export `TIXORA_DB_PASSWORD` and the published `POSTGRES_HOST_PORT`, or set `TIXORA_DB_URL` explicitly. | `BACKEND_HOST_PORT` or 8080 |
| Application container, when added | Set `TIXORA_DB_URL=jdbc:postgresql://postgres:5432/tixora_app` and inject `TIXORA_DB_PASSWORD`. Alternatively set `TIXORA_DB_HOST=postgres` and `TIXORA_DB_PORT=5432`. | Set `TIXORA_SERVER_PORT=8080` independently of the host port mapping. |

## Phase 1 verification on PowerShell

From the repository root, use these commands after confirming the configured host ports are available:

```powershell
docker version
docker compose config --quiet
docker compose config --images
docker compose pull
docker compose up -d --wait --wait-timeout 300
docker compose ps
docker compose exec -T redis redis-cli ping
docker compose exec -T keycloak /bin/bash -c 'command -v bash'
docker compose exec -T postgres psql --version
docker compose exec -T rabbitmq rabbitmq-diagnostics -q check_running
docker compose exec -T rabbitmq rabbitmq-diagnostics -q check_port_connectivity
docker compose exec -T rabbitmq rabbitmqctl list_vhosts name
```

Check both database logins, verify the catalog permissions, and confirm cross-database attempts fail specifically with a database permission error:

```powershell
@'
psql_check() {
  PGPASSWORD="$1" psql -XAtw -h 127.0.0.1 -U "$2" -d "$3" -v ON_ERROR_STOP=1 -c "$4"
}
psql_check "$TIXORA_DB_PASSWORD" tixora_app tixora_app 'SELECT current_user, current_database()'
psql_check "$KEYCLOAK_DB_PASSWORD" keycloak_app keycloak 'SELECT current_user, current_database()'
psql_check "$TIXORA_DB_PASSWORD" tixora_app tixora_app "SELECT has_database_privilege('tixora_app', 'keycloak', 'CONNECT'), has_database_privilege('keycloak_app', 'tixora_app', 'CONNECT')"
expect_denied() {
  if output=$(psql_check "$1" "$2" "$3" 'SELECT 1' 2>&1); then
    echo "Unexpected cross-database access" >&2
    exit 1
  fi
  printf '%s\n' "$output"
  printf '%s\n' "$output" | grep -q 'permission denied for database'
}
expect_denied "$TIXORA_DB_PASSWORD" tixora_app keycloak
expect_denied "$KEYCLOAK_DB_PASSWORD" keycloak_app tixora_app
'@ -replace "`r", '' | docker compose exec -T postgres bash -se
```

Inspect the imported realm and effective roles without enabling password grants for the SPA:

```powershell
$keycloakPort = docker compose port keycloak 8080
$issuer = "http://localhost:$($keycloakPort -replace '^.*:', '')/realms/tixora"
$discovery = Invoke-RestMethod "$issuer/.well-known/openid-configuration"
if ($discovery.issuer -cne $issuer) { throw 'Unexpected public issuer' }
(Invoke-RestMethod $discovery.jwks_uri).keys | Select-Object kid, kty
```

Use the following command inside the Keycloak container. The administration URL uses container port 8080, regardless of the published host port:

```powershell
@'
admin=/opt/keycloak/bin/kcadm.sh
config=$(mktemp)
trap 'rm -f "$config"' EXIT
"$admin" config credentials --config "$config" --server http://127.0.0.1:8080 --realm master --user "$KC_BOOTSTRAP_ADMIN_USERNAME" --password "$KC_BOOTSTRAP_ADMIN_PASSWORD"
"$admin" get realms/tixora --config "$config" --fields realm,registrationAllowed,defaultRole
"$admin" get roles/default-roles-tixora/composites -r tixora --config "$config" --fields name
for user in tixora-admin tixora-user-one tixora-user-two; do
  printf '\n%s\n' "$user"
  "$admin" get-roles -r tixora --uusername "$user" --effective --config "$config"
done
"$admin" get clients -r tixora -q clientId=tixora-web --config "$config" --fields clientId,publicClient,standardFlowEnabled,implicitFlowEnabled,directAccessGrantsEnabled,serviceAccountsEnabled,redirectUris,webOrigins,attributes,protocolMappers
'@ -replace "`r", '' | docker compose exec -T keycloak bash -se
.\tixora-backend\mvnw.cmd -B -f tixora-backend/pom.xml dependency:resolve
```

Expect only ADMIN among application roles for `tixora-admin` and only USER for both test users. Expect USER in the default role composite, S256 on the public client, and the access-token audience mapper. Configuration inspection does not exercise browser sign-in or backend JWT validation. If the Maven Wrapper cannot download its distribution, try an installed Maven with Java 21 using the same goal and POM, and record the actual failure if dependency resolution still fails.
