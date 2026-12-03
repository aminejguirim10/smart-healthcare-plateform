package tn.atlas.sante.gateway.config;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.AutoConfigureWebTestClient;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.reactive.server.WebTestClient;
import reactor.core.publisher.Mono;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@AutoConfigureWebTestClient
class GatewayAuthorizationTest {

    private static final HttpServer SOAP_SERVER = startSoapServer();
    private static final HttpServer PROMETHEUS_SERVER = startPrometheusServer();
    private static final HttpServer KEYCLOAK_ADMIN_SERVER = startKeycloakAdminServer();

    @Autowired
    private WebTestClient webTestClient;

    @LocalManagementPort
    private int managementPort;

    @MockitoBean
    private ReactiveJwtDecoder jwtDecoder;

    @DynamicPropertySource
    static void gatewayRoutes(DynamicPropertyRegistry registry) {
        registry.add("SOAP_URI", () -> "http://127.0.0.1:" + SOAP_SERVER.getAddress().getPort());
        registry.add("PROMETHEUS_URI", () -> "http://127.0.0.1:" + PROMETHEUS_SERVER.getAddress().getPort());
        registry.add("app.keycloak-admin.url",
                () -> "http://127.0.0.1:" + KEYCLOAK_ADMIN_SERVER.getAddress().getPort());
        registry.add("app.keycloak-admin.client-secret", () -> "test-only-secret");
    }

    @AfterAll
    static void stopSoapServer() {
        SOAP_SERVER.stop(0);
        PROMETHEUS_SERVER.stop(0);
        KEYCLOAK_ADMIN_SERVER.stop(0);
    }

    @Test
    void keepsHealthCheckPublic() {
        WebTestClient managementClient = WebTestClient.bindToServer()
                .baseUrl("http://localhost:" + managementPort)
                .build();
        managementClient.get().uri("/actuator/health")
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void rejectsUnauthenticatedProtectedApiRequests() {
        webTestClient.get().uri("/api/patients")
                .header(CorrelationIdFilter.HEADER, "gateway-test-correlation")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().valueEquals(CorrelationIdFilter.HEADER, "gateway-test-correlation");
    }

    @Test
    void replacesInvalidCorrelationIdsWithGeneratedUuids() {
        var response = webTestClient.get().uri("/api/patients")
                .header(CorrelationIdFilter.HEADER, "invalid correlation id")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectHeader().exists(CorrelationIdFilter.HEADER)
                .returnResult(Void.class);

        assertDoesNotThrow(() ->
                UUID.fromString(response.getResponseHeaders().getFirst(CorrelationIdFilter.HEADER)));
    }

    @Test
    void allowsPublicWsdlRequestsThroughTheGateway() {
        webTestClient.get().uri("/ws/dossier-patient?wsdl")
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void mapsKeycloakRealmRolesAndRejectsOtherRoles() {
        Jwt patientToken = Jwt.withTokenValue("fixture").header("alg", "none")
                .claim("realm_access", Map.of("roles", List.of("patient")))
                .claim("patient_id", "90000001").build();
        when(jwtDecoder.decode("fixture")).thenReturn(Mono.just(patientToken));

        webTestClient.get().uri("/api/not-routed")
                .header(HttpHeaders.AUTHORIZATION, "Bearer fixture")
                .exchange()
                .expectStatus().isNotFound();

        Jwt unrelatedToken = Jwt.withTokenValue("fixture-other").header("alg", "none")
                .claim("realm_access", Map.of("roles", List.of("unrelated"))).build();
        when(jwtDecoder.decode("fixture-other")).thenReturn(Mono.just(unrelatedToken));

        webTestClient.get().uri("/api/not-routed")
                .header(HttpHeaders.AUTHORIZATION, "Bearer fixture-other")
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void rejectsPatientResourceOutsideTokenScopeAtGateway() {
        Jwt patientToken = Jwt.withTokenValue("scoped").header("alg", "none")
                .claim("realm_access", Map.of("roles", List.of("patient")))
                .claim("patient_id", "90000001").build();
        when(jwtDecoder.decode("scoped")).thenReturn(Mono.just(patientToken));

        webTestClient.get().uri("/api/patients/90000002")
                .header(HttpHeaders.AUTHORIZATION, "Bearer scoped")
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void rejectsRoleTokenWithoutPatientOrFolderScopeAtGateway() {
        Jwt unscopedToken = Jwt.withTokenValue("unscoped").header("alg", "none")
                .claim("realm_access", Map.of("roles", List.of("clinician"))).build();
        when(jwtDecoder.decode("unscoped")).thenReturn(Mono.just(unscopedToken));

        webTestClient.get().uri("/api/not-routed")
                .header(HttpHeaders.AUTHORIZATION, "Bearer unscoped")
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void allowsAdminToReadMonitoringTargetsButNotPatientData() {
        Jwt adminToken = Jwt.withTokenValue("admin-token").header("alg", "none")
                .claim("realm_access", Map.of("roles", List.of("admin"))).build();
        when(jwtDecoder.decode("admin-token")).thenReturn(Mono.just(adminToken));

        webTestClient.get().uri("/api/admin/monitoring/targets")
                .header(HttpHeaders.AUTHORIZATION, "Bearer admin-token")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("success")
                .jsonPath("$.data.activeTargets").isArray();

        webTestClient.get().uri("/api/patients")
                .header(HttpHeaders.AUTHORIZATION, "Bearer admin-token")
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void deniesMonitoringTargetsToClinicians() {
        Jwt clinicianToken = Jwt.withTokenValue("clinician-token").header("alg", "none")
                .claim("realm_access", Map.of("roles", List.of("clinician")))
                .claim("patient_ids", List.of("90000001")).build();
        when(jwtDecoder.decode("clinician-token")).thenReturn(Mono.just(clinicianToken));

        webTestClient.get().uri("/api/admin/monitoring/targets")
                .header(HttpHeaders.AUTHORIZATION, "Bearer clinician-token")
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void allowsAdminToListAccountsAndCreatePatientAccountWithConfiguredScope() {
        Jwt adminToken = Jwt.withTokenValue("admin-users-token").header("alg", "none")
                .claim("realm_access", Map.of("roles", List.of("admin"))).build();
        when(jwtDecoder.decode("admin-users-token")).thenReturn(Mono.just(adminToken));

        webTestClient.get().uri("/api/admin/users")
                .header(HttpHeaders.AUTHORIZATION, "Bearer admin-users-token")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$[0].username").isEqualTo("dr-salma-ben-youssef")
                .jsonPath("$[0].role").isEqualTo("clinician")
                .jsonPath("$[0].patientIds[0]").isEqualTo("90000001");

        webTestClient.post().uri("/api/admin/users")
                .header(HttpHeaders.AUTHORIZATION, "Bearer admin-users-token")
                .bodyValue(Map.of(
                        "username", "new-patient",
                        "email", "new-patient@example.invalid",
                        "firstName", "Nouveau",
                        "lastName", "Patient",
                        "role", "patient",
                        "initialPassword", "temporary-test-password",
                        "patientIds", List.of("90000001")))
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.username").isEqualTo("new-patient")
                .jsonPath("$.role").isEqualTo("patient")
                .jsonPath("$.enabled").isEqualTo(true);
    }

    @Test
    void deniesAccountManagementToClinicians() {
        Jwt clinicianToken = Jwt.withTokenValue("clinician-admin-users-token").header("alg", "none")
                .claim("realm_access", Map.of("roles", List.of("clinician")))
                .claim("patient_ids", List.of("90000001")).build();
        when(jwtDecoder.decode("clinician-admin-users-token")).thenReturn(Mono.just(clinicianToken));

        webTestClient.get().uri("/api/admin/users")
                .header(HttpHeaders.AUTHORIZATION, "Bearer clinician-admin-users-token")
                .exchange()
                .expectStatus().isForbidden();
    }

    @Test
    void rejectsUnknownSyntheticPatientScopes() {
        Jwt adminToken = Jwt.withTokenValue("admin-invalid-scope-token").header("alg", "none")
                .claim("realm_access", Map.of("roles", List.of("admin"))).build();
        when(jwtDecoder.decode("admin-invalid-scope-token")).thenReturn(Mono.just(adminToken));

        webTestClient.post().uri("/api/admin/users")
                .header(HttpHeaders.AUTHORIZATION, "Bearer admin-invalid-scope-token")
                .bodyValue(Map.of(
                        "username", "new-clinician",
                        "email", "new-clinician@example.invalid",
                        "firstName", "Nouveau",
                        "lastName", "Clinicien",
                        "role", "clinician",
                        "initialPassword", "temporary-test-password",
                        "patientIds", List.of("not-a-configured-patient")))
                .exchange()
                .expectStatus().isBadRequest();
    }

    @Test
    void preventsDisablingTheLastActiveAdministrator() {
        Jwt adminToken = Jwt.withTokenValue("admin-last-account-token").header("alg", "none")
                .claim("realm_access", Map.of("roles", List.of("admin"))).build();
        when(jwtDecoder.decode("admin-last-account-token")).thenReturn(Mono.just(adminToken));

        webTestClient.patch().uri("/api/admin/users/admin-id")
                .header(HttpHeaders.AUTHORIZATION, "Bearer admin-last-account-token")
                .bodyValue(Map.of("enabled", false, "role", "admin", "patientIds", List.of()))
                .exchange()
                .expectStatus().isEqualTo(409);
    }

    @Test
    void rejectsPatientQueryOutsideTokenScopeAtGateway() {
        Jwt patientToken = Jwt.withTokenValue("query-scope").header("alg", "none")
                .claim("realm_access", Map.of("roles", List.of("patient")))
                .claim("patient_id", "90000001").build();
        when(jwtDecoder.decode("query-scope")).thenReturn(Mono.just(patientToken));

        webTestClient.get().uri("/api/ordonnances?ins=90000002")
                .header(HttpHeaders.AUTHORIZATION, "Bearer query-scope")
                .exchange()
                .expectStatus().isForbidden();
    }

    private static HttpServer startSoapServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", GatewayAuthorizationTest::respondWithWsdl);
            server.start();
            return server;
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private static HttpServer startPrometheusServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/api/v1/targets", exchange -> {
                byte[] response = """
                        {"status":"success","data":{"activeTargets":[]}}
                        """.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                try {
                    exchange.sendResponseHeaders(200, response.length);
                    exchange.getResponseBody().write(response);
                } finally {
                    exchange.close();
                }
            });
            server.start();
            return server;
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private static HttpServer startKeycloakAdminServer() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", GatewayAuthorizationTest::respondToKeycloakAdmin);
            server.start();
            return server;
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private static void respondToKeycloakAdmin(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        if (path.endsWith("/protocol/openid-connect/token")) {
            respond(exchange, 200, "{\"access_token\":\"test-admin-access-token\"}", "application/json");
        } else if (path.equals("/admin/realms/chu-atlas-demo/users") && exchange.getRequestMethod().equals("GET")) {
            respond(exchange, 200, """
                    [{"id":"existing-id","username":"dr-salma-ben-youssef","email":"salma.benyoussef@example.invalid",
                    "firstName":"Salma","lastName":"Ben Youssef","enabled":true,
                    "attributes":{"patient_ids":["90000001"]}},
                    {"id":"admin-id","username":"z-admin","email":"admin@example.invalid",
                    "firstName":"Atlas","lastName":"Admin","enabled":true,"attributes":{} }]
                    """, "application/json");
        } else if (path.equals("/admin/realms/chu-atlas-demo/users") && exchange.getRequestMethod().equals("POST")) {
            exchange.getResponseHeaders().set(
                    "Location", "http://localhost/admin/realms/chu-atlas-demo/users/created-id");
            respond(exchange, 201, "", "application/json");
        } else if (path.endsWith("/roles/patient")) {
            respond(exchange, 200, "{\"id\":\"patient-role-id\",\"name\":\"patient\"}", "application/json");
        } else if (path.endsWith("/users/created-id/role-mappings/realm")
                && exchange.getRequestMethod().equals("POST")) {
            respond(exchange, 204, "", "application/json");
        } else if (path.endsWith("/users/created-id/reset-password")
                && exchange.getRequestMethod().equals("PUT")) {
            respond(exchange, 204, "", "application/json");
        } else if (path.endsWith("/users/created-id") && exchange.getRequestMethod().equals("PUT")) {
            respond(exchange, 204, "", "application/json");
        } else if (path.endsWith("/users/created-id/role-mappings/realm")) {
            respond(exchange, 200, "[{\"id\":\"patient-role-id\",\"name\":\"patient\"}]", "application/json");
        } else if (path.endsWith("/users/created-id")) {
            respond(exchange, 200, """
                    {"id":"created-id","username":"new-patient","email":"new-patient@example.invalid",
                    "firstName":"Nouveau","lastName":"Patient","enabled":true,
                    "attributes":{"patient_id":["90000001"]},"requiredActions":["UPDATE_PASSWORD"]}
                    """, "application/json");
        } else if (path.endsWith("/users/existing-id/role-mappings/realm")) {
            respond(exchange, 200, "[{\"id\":\"clinician-role-id\",\"name\":\"clinician\"}]", "application/json");
        } else if (path.endsWith("/users/admin-id/role-mappings/realm")) {
            respond(exchange, 200, "[{\"id\":\"admin-role-id\",\"name\":\"admin\"}]", "application/json");
        } else {
            respond(exchange, 404, "{}", "application/json");
        }
    }

    private static void respond(HttpExchange exchange, int status, String body, String contentType)
            throws IOException {
        byte[] response = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", contentType);
        try {
            if (status == 204) {
                exchange.sendResponseHeaders(status, -1);
            } else {
                exchange.sendResponseHeaders(status, response.length);
                exchange.getResponseBody().write(response);
            }
        } finally {
            exchange.close();
        }
    }

    private static void respondWithWsdl(HttpExchange exchange) throws IOException {
        byte[] response = "<definitions/>".getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "text/xml");
        try {
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
        } finally {
            exchange.close();
        }
    }
}
