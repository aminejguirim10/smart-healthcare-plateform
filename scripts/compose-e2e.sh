#!/usr/bin/env bash
set -euo pipefail

if ! command -v jq >/dev/null 2>&1; then
  echo "jq is required to run this Compose E2E script." >&2
  exit 127
fi

compose_env_file="${COMPOSE_ENV_FILE:-.env}"
if [ ! -f "$compose_env_file" ]; then
  compose_env_file=".env.example"
fi

compose_config=$(docker compose --env-file "$compose_env_file" config --format json)
compose_value() {
  printf '%s' "$compose_config" | jq -er "$1"
}

retry_curl() {
  local response
  for attempt in $(seq 1 30); do
    if response=$(curl --fail --silent "$@"); then
      printf '%s' "$response"
      return 0
    fi
    sleep 2
  done
  echo "Service endpoint did not respond successfully after restart." >&2
  return 1
}

wait_for_healthy() {
  local service="$1"
  local status
  for attempt in $(seq 1 60); do
    status=$(docker compose --env-file "$compose_env_file" ps --format json "$service" |
      jq -r 'select(.Health == "healthy") | .Health' | head -n 1)
    if [ "$status" = "healthy" ]; then
      return 0
    fi
    if [ "$attempt" -eq 60 ]; then
      echo "Service $service did not become healthy" >&2
      docker compose --env-file "$compose_env_file" logs --tail=80 "$service" >&2
      return 1
    fi
    sleep 2
  done
}

gateway="http://localhost:$(compose_value '.services.gateway.ports[0].published')"
keycloak="http://localhost:$(compose_value '.services.keycloak.ports[0].published')"
grafana="http://localhost:$(compose_value '.services.grafana.ports[0].published')"
prometheus="http://localhost:$(compose_value '.services.prometheus.ports[0].published')"
patient_ins="$(compose_value '.services["keycloak-provision"].environment.DEMO_PATIENT_IDS' | cut -d, -f1)"
service_secret="$(compose_value '.services["keycloak-provision"].environment.KEYCLOAK_SERVICE_CLIENT_SECRET')"

for service in rest-portail graphql-dashboard soap-assurance grpc-telemetrie orchestrator; do
  wait_for_healthy "$service"
done
docker compose --env-file "$compose_env_file" restart gateway
wait_for_healthy gateway

token_response=$(curl --fail --silent --show-error \
  -X POST "${keycloak}/realms/chu-atlas-demo/protocol/openid-connect/token" \
  -H 'Content-Type: application/x-www-form-urlencoded' \
  --data-urlencode 'grant_type=client_credentials' \
  --data-urlencode 'client_id=orchestrator-workflow' \
  --data-urlencode "client_secret=${service_secret}")
token=$(printf '%s' "$token_response" | jq -er '.access_token')

anonymous_status=$(curl --silent --output /dev/null --write-out '%{http_code}' \
  "${gateway}/api/patients")
test "$anonymous_status" = "401"

patients=$(retry_curl \
  -H "Authorization: Bearer ${token}" "${gateway}/api/patients")
test "$(printf '%s' "$patients" | jq 'length')" -eq 5

graphql=$(retry_curl \
  -H "Authorization: Bearer ${token}" \
  -H 'Content-Type: application/json' \
  --data '{"query":"query { patients { ins } }"}' \
  "${gateway}/graphql")
test "$(printf '%s' "$graphql" | jq '.data.patients | length')" -eq 5

alert_id="CI-$(date +%s)-${RANDOM}"
payload=$(jq -cn --arg id "$alert_id" '{
  id: $id,
  type: "TEST_E2E",
  severity: "CRITIQUE",
  message: "Synthetic CI workflow validation",
  vitals: {heartRate: 142, spo2: 86, systolic: 188, diastolic: 110,
    temperature: 37.8, respiratoryRate: 28}
}')
headers=$(mktemp)
trap 'rm -f "$headers"' EXIT
first=$(retry_curl -D "$headers" \
  -H "Authorization: Bearer ${token}" \
  -H 'X-Correlation-ID: ci-e2e-validated' \
  -H 'Content-Type: application/json' \
  --data "$payload" \
  "${gateway}/api/orchestrateur/prise-en-charge/${patient_ins}")
grep -qi '^X-Correlation-ID: ci-e2e-validated' "$headers"
test "$(printf '%s' "$first" | jq -r '.executionStatus')" = "TERMINE"
mission_id=$(printf '%s' "$first" | jq -er '.ambulance.id // .ambulance.missionId')
sheet_id=$(printf '%s' "$first" | jq -er '.feuilleSoins.numeroFeuille')

second=$(retry_curl \
  -H "Authorization: Bearer ${token}" \
  -H 'Content-Type: application/json' \
  --data "$payload" \
  "${gateway}/api/orchestrateur/prise-en-charge/${patient_ins}")
test "$(printf '%s' "$second" | jq -r '.ambulance.id // .ambulance.missionId')" = "$mission_id"

docker compose --env-file "$compose_env_file" restart rest-portail graphql-dashboard soap-assurance orchestrator
for service in rest-portail graphql-dashboard soap-assurance orchestrator; do
  wait_for_healthy "$service"
done
docker compose --env-file "$compose_env_file" restart gateway
wait_for_healthy gateway

recovered=$(retry_curl \
  -H "Authorization: Bearer ${token}" \
  -H 'Content-Type: application/json' \
  --data "$payload" \
  "${gateway}/api/orchestrateur/prise-en-charge/${patient_ins}")
test "$(printf '%s' "$recovered" | jq -r '.executionStatus')" = "TERMINE"
test "$(printf '%s' "$recovered" | jq -r '.ambulance.id // .ambulance.missionId')" = "$mission_id"

persisted_alert=$(retry_curl \
  -H "Authorization: Bearer ${token}" \
  -H 'Content-Type: application/json' \
  --data "$(jq -cn --arg ins "$patient_ins" \
    '{query:"query($ins: ID!) { patient(ins: $ins) { ins alertes { id } } }", variables:{ins:$ins}}')" \
  "${gateway}/graphql")
printf '%s' "$persisted_alert" | jq -e --arg alert "$alert_id" \
  '.data.patient.alertes | any(.id == $alert)' >/dev/null

persisted_missions=$(retry_curl \
  -H "Authorization: Bearer ${token}" "${gateway}/api/urgences/ambulance")
printf '%s' "$persisted_missions" | jq -e --arg id "$mission_id" \
  'any(.[]; .id == $id)' >/dev/null

persisted_sheets=$(retry_curl \
  -H "Authorization: Bearer ${token}" \
  "${gateway}/api/orchestrateur/soap/historique/${patient_ins}")
printf '%s' "$persisted_sheets" | jq -e --arg id "$sheet_id" \
  '.feuilles | any(.numeroFeuille == $id)' >/dev/null

for attempt in $(seq 1 30); do
  targets=$(curl --fail --silent --show-error "${prometheus}/api/v1/targets")
  if [ "$(printf '%s' "$targets" | jq '[.data.activeTargets[] | select(.health == "up")] | length')" -eq 6 ]; then
    break
  fi
  if [ "$attempt" -eq 30 ]; then
    echo "Prometheus did not report all six application targets as healthy" >&2
    exit 1
  fi
  sleep 2
done

curl --fail --silent --show-error "${grafana}/api/health" >/dev/null
echo "Compose E2E passed: auth, workflow, idempotency, persisted GraphQL/SOAP/REST/workflow data, restart recovery, correlation ID, and metrics."
