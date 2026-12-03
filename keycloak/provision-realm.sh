#!/usr/bin/env bash
set -euo pipefail

KC="/opt/keycloak/bin/kcadm.sh"
SERVER="http://keycloak:8080"
REALM="chu-atlas-demo"
WEB_ORIGIN="${WEB_ORIGIN:-http://localhost:3000}"
DEV_ORIGIN="${DEV_ORIGIN:-http://localhost:5173}"
CLINICIAN_USERNAME="${CLINICIAN_USERNAME:-dr-salma-ben-youssef}"
PATIENT_USERNAME="${PATIENT_USERNAME:-amina-ben-salem}"
ADMIN_USERNAME="${ADMIN_USERNAME:-admin-atlas}"

patient_ids_json="["
IFS=',' read -r -a patient_ids <<< "$DEMO_PATIENT_IDS"
for patient_id in "${patient_ids[@]}"; do
  if [[ ! "$patient_id" =~ ^[0-9]+$ ]]; then
    echo "Invalid synthetic patient ID in DEMO_PATIENT_IDS" >&2
    exit 1
  fi
  patient_ids_json+="\"$patient_id\","
done
patient_ids_json="${patient_ids_json%,}]"
if [[ "$patient_ids_json" == "[]" ]]; then
  echo "At least one synthetic patient ID is required" >&2
  exit 1
fi

"$KC" config credentials \
  --server "$SERVER" \
  --realm master \
  --user "$KEYCLOAK_ADMIN_USERNAME" \
  --password "$KEYCLOAK_ADMIN_PASSWORD"

if ! "$KC" get "realms/$REALM" >/dev/null 2>&1; then
  "$KC" create realms -s "realm=$REALM" -s enabled=true
fi

find_id() {
  sed -n '/"id" *: *"/{s/.*"id" *: *"\([^"]*\)".*/\1/p;q;}'
}

find_named_id() {
  local name="$1"
  sed -n \
    -e '/"id" *: *"/{h;}' \
    -e "/\"name\" *: *\"$name\"/{x;s/.*\"id\" *: *\"\([^\"]*\)\".*/\1/p;q;}"
}

ensure_client() {
  local client_id="$1"
  shift
  local id
  id=$("$KC" get clients -r "$REALM" -q "clientId=$client_id" | find_id)
  if [[ -z "$id" ]]; then
    "$KC" create clients -r "$REALM" -s "clientId=$client_id" "$@"
    id=$("$KC" get clients -r "$REALM" -q "clientId=$client_id" | find_id)
  else
    "$KC" update "clients/$id" -r "$REALM" "$@"
  fi
  if [[ -z "$id" ]]; then
    echo "Could not provision Keycloak client $client_id" >&2
    exit 1
  fi
  printf '%s' "$id"
}

ensure_mapper() {
  local client_id="$1"
  local mapper_name="$2"
  shift 2
  local mapper_id
  mapper_id=$("$KC" get "clients/$client_id/protocol-mappers/models" -r "$REALM" |
    find_named_id "$mapper_name" || true)
  if [[ -n "$mapper_id" ]]; then
    "$KC" update "clients/$client_id/protocol-mappers/models/$mapper_id" -r "$REALM" "$@"
  else
    "$KC" create "clients/$client_id/protocol-mappers/models" -r "$REALM" \
      -s "name=$mapper_name" -s protocol=openid-connect "$@"
  fi
}

ensure_user() {
  local username="$1"
  local password="$2"
  local email="$3"
  local first_name="$4"
  local last_name="$5"
  shift 5
  local user_id
  user_id=$("$KC" get users -r "$REALM" -q "username=$username" -q exact=true | find_id)
  if [[ -z "$user_id" ]]; then
    "$KC" create users -r "$REALM" \
      -s "username=$username" \
      -s "email=$email" \
      -s "firstName=$first_name" \
      -s "lastName=$last_name" \
      -s emailVerified=true \
      -s enabled=true "$@"
    user_id=$("$KC" get users -r "$REALM" -q "username=$username" -q exact=true | find_id)
  else
    "$KC" update "users/$user_id" -r "$REALM" \
      -s "email=$email" \
      -s "firstName=$first_name" \
      -s "lastName=$last_name" \
      -s emailVerified=true \
      -s enabled=true "$@"
  fi
  if [[ -z "$user_id" ]]; then
    echo "Could not provision Keycloak user $username" >&2
    exit 1
  fi
  "$KC" update "users/$user_id" -r "$REALM" -s 'requiredActions=[]'
  "$KC" set-password -r "$REALM" --username "$username" --new-password "$password"
  printf '%s' "$user_id"
}

if ! "$KC" get "roles/clinician" -r "$REALM" >/dev/null 2>&1; then
  "$KC" create roles -r "$REALM" -s name=clinician
fi
if ! "$KC" get "roles/patient" -r "$REALM" >/dev/null 2>&1; then
  "$KC" create roles -r "$REALM" -s name=patient
fi
if ! "$KC" get "roles/admin" -r "$REALM" >/dev/null 2>&1; then
  "$KC" create roles -r "$REALM" -s name=admin
fi

web_client_id=$(ensure_client chu-atlas-web \
  -s enabled=true \
  -s publicClient=true \
  -s standardFlowEnabled=true \
  -s directAccessGrantsEnabled=false \
  -s "redirectUris=[\"$WEB_ORIGIN/*\",\"$DEV_ORIGIN/*\"]" \
  -s "webOrigins=[\"$WEB_ORIGIN\",\"$DEV_ORIGIN\"]")

api_client_id=$(ensure_client chu-atlas-api \
  -s enabled=true \
  -s publicClient=false \
  -s standardFlowEnabled=false \
  -s directAccessGrantsEnabled=false)

service_client_id=$(ensure_client orchestrator-workflow \
  -s enabled=true \
  -s publicClient=false \
  -s standardFlowEnabled=false \
  -s directAccessGrantsEnabled=false \
  -s serviceAccountsEnabled=true \
  -s "secret=$KEYCLOAK_SERVICE_CLIENT_SECRET")

"$KC" update users/profile -r "$REALM" -s unmanagedAttributePolicy=ADMIN_EDIT

audience_scope_id=$("$KC" get client-scopes -r "$REALM" | find_named_id chu-atlas-api-scope)
if [[ -z "$audience_scope_id" ]]; then
  "$KC" create client-scopes -r "$REALM" -s name=chu-atlas-api-scope -s protocol=openid-connect
  audience_scope_id=$("$KC" get client-scopes -r "$REALM" | find_named_id chu-atlas-api-scope)
fi
if [[ -z "$audience_scope_id" ]]; then
  echo "Could not provision the API audience client scope" >&2
  exit 1
fi

scope_mapper_id=$("$KC" get "client-scopes/$audience_scope_id/protocol-mappers/models" -r "$REALM" |
  find_named_id chu-atlas-api-audience || true)
if [[ -z "$scope_mapper_id" ]]; then
  "$KC" create "client-scopes/$audience_scope_id/protocol-mappers/models" -r "$REALM" \
    -s name=chu-atlas-api-audience \
    -s protocol=openid-connect \
    -s protocolMapper=oidc-audience-mapper \
    -s 'config."included.client.audience"=chu-atlas-api' \
    -s 'config."id.token.claim"=false' \
    -s 'config."access.token.claim"=true' \
    -s 'config."userinfo.token.claim"=false'
fi

for client_id in "$web_client_id" "$service_client_id"; do
  if ! "$KC" get "clients/$client_id/default-client-scopes" -r "$REALM" |
      grep -q "\"id\" *: *\"$audience_scope_id\""; then
    "$KC" update "clients/$client_id/default-client-scopes/$audience_scope_id" -r "$REALM"
  fi
done

clinician_user_id=$(ensure_user "$CLINICIAN_USERNAME" "$DEMO_CLINICIAN_PASSWORD" \
  salma.benyoussef@example.invalid Salma "Ben Youssef" \
  -s "attributes.patient_ids=$patient_ids_json")
patient_user_id=$(ensure_user "$PATIENT_USERNAME" "$DEMO_PATIENT_PASSWORD" \
  amina.bensalem@example.invalid Amina "Ben Salem" \
  -s "attributes.patient_id=${patient_ids[0]}")

for mapping in "$clinician_user_id:clinician" "$patient_user_id:patient"; do
  user_id="${mapping%%:*}"
  role="${mapping#*:}"
  if ! "$KC" get "users/$user_id/role-mappings/realm" -r "$REALM" | grep -q "\"name\" *: *\"$role\""; then
    "$KC" add-roles -r "$REALM" --uid "$user_id" --rolename "$role"
  fi
done

if [[ -n "${DEMO_ADMIN_PASSWORD:-}" ]]; then
  admin_user_id=$(ensure_user "$ADMIN_USERNAME" "$DEMO_ADMIN_PASSWORD" \
    admin@example.invalid Administrateur Atlas)
  if ! "$KC" get "users/$admin_user_id/role-mappings/realm" -r "$REALM" |
      grep -q '"name" *: *"admin"'; then
    "$KC" add-roles -r "$REALM" --uid "$admin_user_id" --rolename admin
  fi
else
  echo "DEMO_ADMIN_PASSWORD is empty; role admin is available but the administrator account was not provisioned."
fi

if [[ -n "${KEYCLOAK_ADMIN_API_CLIENT_SECRET:-}" ]]; then
  admin_api_client_id=$(ensure_client chu-atlas-admin-api \
    -s enabled=true \
    -s publicClient=false \
    -s standardFlowEnabled=false \
    -s directAccessGrantsEnabled=false \
    -s serviceAccountsEnabled=true \
    -s "secret=$KEYCLOAK_ADMIN_API_CLIENT_SECRET")
  admin_api_service_account_id=$("$KC" get "clients/$admin_api_client_id/service-account-user" -r "$REALM" | find_id)
  management_client_id=$("$KC" get clients -r "$REALM" -q "clientId=realm-management" | find_id)
  if [[ -z "$admin_api_service_account_id" || -z "$management_client_id" ]]; then
    echo "Could not provision the admin API service account or realm-management client" >&2
    exit 1
  fi
  for management_role in query-users view-users manage-users view-realm; do
    if ! "$KC" get "users/$admin_api_service_account_id/role-mappings/clients/$management_client_id" -r "$REALM" |
        grep -q "\"name\" *: *\"$management_role\""; then
      "$KC" add-roles -r "$REALM" \
        --uid "$admin_api_service_account_id" \
        --cclientid realm-management \
        --rolename "$management_role"
    fi
  done
else
  echo "KEYCLOAK_ADMIN_API_CLIENT_SECRET is empty; admin account management API is not provisioned."
fi

service_account_id=$("$KC" get "clients/$service_client_id/service-account-user" -r "$REALM" | find_id)
if [[ -z "$service_account_id" ]]; then
  echo "Could not find the orchestrator service-account user" >&2
  exit 1
fi
"$KC" update "users/$service_account_id" -r "$REALM" \
  -s "attributes.patient_ids=$patient_ids_json"
if ! "$KC" get "users/$service_account_id/role-mappings/realm" -r "$REALM" |
    grep -q '"name" *: *"clinician"'; then
  "$KC" add-roles -r "$REALM" --uid "$service_account_id" --rolename clinician
fi

for client_id in "$web_client_id" "$service_client_id"; do
  ensure_mapper "$client_id" patient_id \
    -s protocolMapper=oidc-usermodel-attribute-mapper \
    -s 'config."user.attribute"=patient_id' \
    -s 'config."claim.name"=patient_id' \
    -s 'config."jsonType.label"=String' \
    -s 'config."access.token.claim"=true' \
    -s 'config."id.token.claim"=false' \
    -s 'config."userinfo.token.claim"=false'
  ensure_mapper "$client_id" patient_ids \
    -s protocolMapper=oidc-usermodel-attribute-mapper \
    -s 'config."user.attribute"=patient_ids' \
    -s 'config."claim.name"=patient_ids' \
    -s 'config."jsonType.label"=String' \
    -s 'config."multivalued"=true' \
    -s 'config."access.token.claim"=true' \
    -s 'config."id.token.claim"=false' \
    -s 'config."userinfo.token.claim"=false'
done

echo "Keycloak realm $REALM and local clients/users provisioned."
