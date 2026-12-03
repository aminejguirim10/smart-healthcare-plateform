package tn.atlas.sante.gateway.api;

import java.net.URI;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.server.ResponseStatusException;

import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

@Service
public class AdminManagementService {

    private static final Set<String> APPLICATION_ROLES = Set.of("patient", "clinician", "admin");
    private static final ParameterizedTypeReference<List<KeycloakUser>> USERS_TYPE =
            new ParameterizedTypeReference<>() {};
    private static final ParameterizedTypeReference<List<RoleRepresentation>> ROLES_TYPE =
            new ParameterizedTypeReference<>() {};

    private final WebClient.Builder webClientBuilder;
    private final String keycloakUrl;
    private final String realm;
    private final String clientId;
    private final String clientSecret;
    private final List<String> syntheticPatientIds;

    public AdminManagementService(
            WebClient.Builder webClientBuilder,
            @Value("${app.keycloak-admin.url}") String keycloakUrl,
            @Value("${app.keycloak-admin.realm}") String realm,
            @Value("${app.keycloak-admin.client-id}") String clientId,
            @Value("${app.keycloak-admin.client-secret:}") String clientSecret,
            @Value("${app.synthetic-patient-ids}") String patientIds) {
        this.webClientBuilder = webClientBuilder;
        this.keycloakUrl = keycloakUrl;
        this.realm = realm;
        this.clientId = clientId;
        this.clientSecret = clientSecret;
        this.syntheticPatientIds = List.of(patientIds.split(",")).stream()
                .map(String::trim)
                .filter(id -> !id.isEmpty())
                .distinct()
                .toList();
    }

    public List<String> patientIds() {
        return syntheticPatientIds;
    }

    public Mono<List<Account>> users() {
        return accessToken().flatMap(token -> {
            WebClient adminApi = adminApi(token);
            return adminApi.get()
                    .uri("/admin/realms/{realm}/users?first=0&max=500", realm)
                    .retrieve()
                    .onStatus(status -> status.isError(), AdminManagementService::keycloakError)
                    .bodyToMono(USERS_TYPE)
                    .flatMapMany(Flux::fromIterable)
                    .filter(user -> user.username() != null && !user.username().startsWith("service-account-"))
                    .flatMap(user -> account(adminApi, user), 8)
                    .filter(account -> APPLICATION_ROLES.contains(account.role()))
                    .sort(Comparator.comparing(Account::username, String.CASE_INSENSITIVE_ORDER))
                    .collectList();
        });
    }

    public Mono<Account> create(AdminManagementController.CreateAccountRequest request) {
        validateRoleAndScope(request.role(), request.patientIds());
        if (!request.username().matches("[A-Za-z0-9._-]{3,64}")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Username must be 3-64 characters and contain only letters, numbers, '.', '_' or '-'.");
        }
        if (!request.email().matches("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Enter a valid email address.");
        }

        return accessToken().flatMap(token -> {
            WebClient adminApi = adminApi(token);
            Map<String, Object> representation = new LinkedHashMap<>();
            representation.put("username", request.username());
            representation.put("email", request.email());
            representation.put("firstName", request.firstName());
            representation.put("lastName", request.lastName());
            representation.put("emailVerified", false);
            representation.put("enabled", false);
            representation.put("requiredActions", List.of("UPDATE_PASSWORD"));
            representation.put("attributes", scopedAttributes(Map.of(), request.role(), request.patientIds()));

            return adminApi.post()
                    .uri("/admin/realms/{realm}/users", realm)
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(representation)
                    .retrieve()
                    .onStatus(status -> status.isError(), AdminManagementService::keycloakError)
                    .toBodilessEntity()
                    .flatMap(response -> {
                        String id = userId(response.getHeaders().getLocation());
                        if (id == null) {
                            return Mono.error(new IllegalStateException(
                                    "Keycloak created the account without returning its identifier."));
                        }
                        return assignRole(adminApi, id, request.role())
                                .then(setInitialPassword(adminApi, id, request.initialPassword()))
                                .then(updateUser(adminApi, id, representationWithId(id, representation, true)))
                                .then(getAccount(adminApi, id))
                                .onErrorResume(operationError -> deleteUser(adminApi, id)
                                        .onErrorResume(cleanupError -> Mono.error(new IllegalStateException(
                                                "Account setup failed and the incomplete Keycloak account could not be removed.",
                                                cleanupError)))
                                        .then(Mono.error(operationError)));
                    });
        });
    }

    public Mono<Account> update(String id, AdminManagementController.UpdateAccountRequest request) {
        validateRoleAndScope(request.role(), request.patientIds());
        return users().flatMap(accounts -> {
            long activeAdministrators = accounts.stream()
                    .filter(account -> account.role().equals("admin") && account.enabled())
                    .count();
            boolean disablingLastAdministrator = accounts.stream()
                    .anyMatch(account -> account.id().equals(id)
                            && account.role().equals("admin")
                            && account.enabled())
                    && activeAdministrators <= 1
                    && (!request.enabled() || !request.role().equals("admin"));
            if (disablingLastAdministrator) {
                return Mono.error(new ResponseStatusException(HttpStatus.CONFLICT,
                        "The last active administrator cannot be disabled or reassigned."));
            }
            return updateAccount(id, request);
        });
    }

    private Mono<Account> updateAccount(String id, AdminManagementController.UpdateAccountRequest request) {
        return accessToken().flatMap(token -> {
            WebClient adminApi = adminApi(token);
            return getUser(adminApi, id)
                    .flatMap(user -> getRoles(adminApi, id)
                            .flatMap(existingRoles -> updateRoles(adminApi, id, existingRoles, request.role()))
                            .then(Mono.defer(() -> {
                                Map<String, Object> representation = new LinkedHashMap<>();
                                representation.put("id", user.id());
                                representation.put("username", user.username());
                                representation.put("email", user.email());
                                representation.put("firstName", user.firstName());
                                representation.put("lastName", user.lastName());
                                representation.put("enabled", request.enabled());
                                representation.put("emailVerified", user.emailVerified());
                                representation.put("requiredActions",
                                        user.requiredActions() == null ? List.of() : user.requiredActions());
                                representation.put("attributes", scopedAttributes(
                                        user.attributes(), request.role(), request.patientIds()));
                                return updateUser(adminApi, id, representation);
                            }))
                            .then(getAccount(adminApi, id)));
        });
    }

    private Mono<Account> getAccount(WebClient adminApi, String id) {
        return getUser(adminApi, id).flatMap(user -> account(adminApi, user));
    }

    private Mono<KeycloakUser> getUser(WebClient adminApi, String id) {
        return adminApi.get()
                .uri("/admin/realms/{realm}/users/{id}", realm, id)
                .retrieve()
                .onStatus(status -> status.isError(), AdminManagementService::keycloakError)
                .bodyToMono(KeycloakUser.class);
    }

    private Mono<Account> account(WebClient adminApi, KeycloakUser user) {
        return getRoles(adminApi, user.id()).map(roles -> {
            String role = roles.stream()
                    .filter(APPLICATION_ROLES::contains)
                    .findFirst()
                    .orElse("unknown");
            List<String> scopes = user.attributes() == null
                    ? List.of()
                    : role.equals("patient")
                        ? user.attributes().getOrDefault("patient_id", List.of())
                        : user.attributes().getOrDefault("patient_ids", List.of());
            return new Account(
                    user.id(),
                    user.username(),
                    user.email(),
                    user.firstName(),
                    user.lastName(),
                    Boolean.TRUE.equals(user.enabled()),
                    role,
                    scopes);
        });
    }

    private Mono<Set<String>> getRoles(WebClient adminApi, String id) {
        return adminApi.get()
                .uri("/admin/realms/{realm}/users/{id}/role-mappings/realm", realm, id)
                .retrieve()
                .onStatus(status -> status.isError(), AdminManagementService::keycloakError)
                .bodyToMono(ROLES_TYPE)
                .map(roles -> {
                    Set<String> names = new LinkedHashSet<>();
                    roles.forEach(role -> names.add(role.name()));
                    return names;
                });
    }

    private Mono<Void> assignRole(WebClient adminApi, String userId, String roleName) {
        return adminApi.get()
                .uri("/admin/realms/{realm}/roles/{role}", realm, roleName)
                .retrieve()
                .onStatus(status -> status.isError(), AdminManagementService::keycloakError)
                .bodyToMono(RoleRepresentation.class)
                .flatMap(role -> adminApi.post()
                        .uri("/admin/realms/{realm}/users/{id}/role-mappings/realm", realm, userId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .bodyValue(List.of(role))
                        .retrieve()
                        .onStatus(status -> status.isError(), AdminManagementService::keycloakError)
                        .toBodilessEntity())
                .then();
    }

    private Mono<Void> updateRoles(WebClient adminApi, String id, Set<String> existingRoles, String desiredRole) {
        List<String> rolesToRemove = existingRoles.stream()
                .filter(APPLICATION_ROLES::contains)
                .filter(role -> !role.equals(desiredRole))
                .toList();
        return Flux.fromIterable(rolesToRemove)
                .concatMap(roleName -> removeRole(adminApi, id, roleName))
                .then(Mono.defer(() -> existingRoles.contains(desiredRole)
                        ? Mono.empty()
                        : assignRole(adminApi, id, desiredRole)));
    }

    private Mono<Void> removeRole(WebClient adminApi, String id, String roleName) {
        return adminApi.get()
                .uri("/admin/realms/{realm}/roles/{role}", realm, roleName)
                .retrieve()
                .onStatus(status -> status.isError(), AdminManagementService::keycloakError)
                .bodyToMono(RoleRepresentation.class)
                .flatMap(role -> adminApi.method(org.springframework.http.HttpMethod.DELETE)
                        .uri("/admin/realms/{realm}/users/{id}/role-mappings/realm", realm, id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .bodyValue(List.of(role))
                        .retrieve()
                        .onStatus(status -> status.isError(), AdminManagementService::keycloakError)
                        .toBodilessEntity())
                .then();
    }

    private Mono<Void> setInitialPassword(WebClient adminApi, String id, String password) {
        return adminApi.put()
                .uri("/admin/realms/{realm}/users/{id}/reset-password", realm, id)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(Map.of("type", "password", "value", password, "temporary", true))
                .retrieve()
                .onStatus(status -> status.isError(), AdminManagementService::keycloakError)
                .toBodilessEntity()
                .then();
    }

    private Mono<Void> updateUser(WebClient adminApi, String id, Map<String, Object> representation) {
        return adminApi.put()
                .uri("/admin/realms/{realm}/users/{id}", realm, id)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(representation)
                .retrieve()
                .onStatus(status -> status.isError(), AdminManagementService::keycloakError)
                .toBodilessEntity()
                .then();
    }

    private Mono<Void> deleteUser(WebClient adminApi, String id) {
        return adminApi.delete()
                .uri("/admin/realms/{realm}/users/{id}", realm, id)
                .retrieve()
                .onStatus(status -> status.isError(), AdminManagementService::keycloakError)
                .toBodilessEntity()
                .then();
    }

    private Mono<String> accessToken() {
        if (clientSecret.isBlank()) {
            return Mono.error(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Configure KEYCLOAK_ADMIN_API_CLIENT_SECRET to enable account management."));
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "client_credentials");
        return webClientBuilder.clone()
                .baseUrl(keycloakUrl)
                .build()
                .post()
                .uri("/realms/{realm}/protocol/openid-connect/token", realm)
                .headers(headers -> headers.setBasicAuth(clientId, clientSecret))
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(BodyInserters.fromFormData(form))
                .retrieve()
                .onStatus(status -> status.isError(), AdminManagementService::keycloakError)
                .bodyToMono(TokenResponse.class)
                .map(TokenResponse::accessToken);
    }

    private WebClient adminApi(String token) {
        return webClientBuilder.clone()
                .baseUrl(keycloakUrl)
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .build();
    }

    private Map<String, Object> scopedAttributes(
            Map<String, List<String>> original,
            String role,
            List<String> patientIds) {
        Map<String, Object> attributes = new LinkedHashMap<>();
        if (original != null) attributes.putAll(original);
        attributes.remove("patient_id");
        attributes.remove("patient_ids");
        if (role.equals("patient")) {
            attributes.put("patient_id", List.of(patientIds.get(0)));
        } else if (role.equals("clinician")) {
            attributes.put("patient_ids", patientIds);
        }
        return attributes;
    }

    private Map<String, Object> representationWithId(
            String id,
            Map<String, Object> original,
            boolean enabled) {
        Map<String, Object> representation = new LinkedHashMap<>(original);
        representation.put("id", id);
        representation.put("enabled", enabled);
        return representation;
    }

    private void validateRoleAndScope(String role, List<String> patientIds) {
        if (!APPLICATION_ROLES.contains(role)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Role must be patient, clinician or admin.");
        }
        List<String> scopes = patientIds == null ? List.of() : patientIds.stream().distinct().toList();
        if (role.equals("patient") && scopes.size() != 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A patient account must have one patient ID.");
        }
        if (role.equals("clinician") && scopes.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "A clinician account must be assigned at least one patient ID.");
        }
        if (role.equals("admin") && !scopes.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Administrator accounts cannot have patient access scopes.");
        }
        if (!syntheticPatientIds.containsAll(scopes)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Patient scopes must use IDs from the configured synthetic patient list.");
        }
    }

    private static String userId(URI location) {
        if (location == null || location.getPath() == null) return null;
        String path = location.getPath();
        int separator = path.lastIndexOf('/');
        return separator >= 0 && separator < path.length() - 1 ? path.substring(separator + 1) : null;
    }

    private static Mono<? extends Throwable> keycloakError(ClientResponse response) {
        return response.bodyToMono(String.class)
                .defaultIfEmpty("")
                .map(ignored -> new ResponseStatusException(
                        response.statusCode(), "Keycloak administration request failed."));
    }

    public record Account(
            String id,
            String username,
            String email,
            String firstName,
            String lastName,
            boolean enabled,
            String role,
            List<String> patientIds) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record KeycloakUser(
            String id,
            String username,
            String email,
            String firstName,
            String lastName,
            Boolean enabled,
            Boolean emailVerified,
            Map<String, List<String>> attributes,
            List<String> requiredActions) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record RoleRepresentation(String id, String name) {}

    private record TokenResponse(@JsonProperty("access_token") String accessToken) {}

}
