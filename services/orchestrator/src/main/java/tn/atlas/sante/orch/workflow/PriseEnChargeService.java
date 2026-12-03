package tn.atlas.sante.orch.workflow;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import tn.atlas.sante.grpc.gen.MedicalAlert;
import tn.atlas.sante.grpc.gen.VitalSign;
import tn.atlas.sante.orch.security.KeycloakBearerTokenProvider;
import tn.atlas.sante.orch.soap.SoapModels;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.MDC;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.io.IOException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

@Service
public class PriseEnChargeService {

    private static final Logger log = LoggerFactory.getLogger(PriseEnChargeService.class);
    private static final int MAX_SAFE_ATTEMPTS = 2;

    private final SoapModels.DossierPatientPort soap;
    private final RestClient rest;
    private final RestClient graphqlHttp;
    private final RestClient graphqlInternal;
    private final KeycloakBearerTokenProvider bearerTokenProvider;
    private final WorkflowExecutionStore executionStore;
    private final WorkflowCircuitBreakers circuitBreakers;
    private final ObjectMapper objectMapper;
    private final MeterRegistry meterRegistry;

    public PriseEnChargeService(
            SoapModels.DossierPatientPort soap,
            KeycloakBearerTokenProvider bearerTokenProvider,
            WorkflowExecutionStore executionStore,
            WorkflowCircuitBreakers circuitBreakers,
            ObjectMapper objectMapper,
            MeterRegistry meterRegistry,
            @Value("${clients.rest-url}") String restUrl,
            @Value("${clients.graphql-url}") String graphqlUrl,
            @Value("${clients.graphql-internal}") String graphqlInternal,
            @Value("${clients.timeout.connect:2s}") Duration connectTimeout,
            @Value("${clients.timeout.read:5s}") Duration readTimeout) {
        this.soap = soap;
        this.bearerTokenProvider = bearerTokenProvider;
        this.executionStore = executionStore;
        this.circuitBreakers = circuitBreakers;
        this.objectMapper = objectMapper;
        this.meterRegistry = meterRegistry;
        this.rest = authorizedClient(restUrl, connectTimeout, readTimeout);
        this.graphqlHttp = authorizedClient(graphqlUrl, connectTimeout, readTimeout);
        this.graphqlInternal = authorizedClient(graphqlInternal, connectTimeout, readTimeout);
    }

    private RestClient authorizedClient(String baseUrl, Duration connectTimeout, Duration readTimeout) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(connectTimeout);
        requestFactory.setReadTimeout(readTimeout);
        return RestClient.builder().baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .requestInterceptor((request, body, execution) -> {
                    String token = bearerTokenProvider.currentToken();
                    if (token != null) {
                        request.getHeaders().setBearerAuth(token);
                    }
                    String correlationId = MDC.get("correlationId");
                    if (correlationId != null) {
                        request.getHeaders().set("X-Correlation-ID", correlationId);
                    }
                    return execution.execute(request, body);
                })
                .build();
    }

    public Map<String, Object> executer(String ins, Map<String, Object> alertePayload) {
        String alertId = normalizedAlertId(alertePayload);
        String payloadHash = fingerprint(ins, alertePayload);
        String idempotencyKey = "alert-" + sha256(ins + "\n" + alertId);

        Map<String, Object> initialResult = initialResult(ins, alertId, alertePayload, idempotencyKey);
        String correlationId = MDC.get("correlationId");
        initialResult.put("correlationId",
                correlationId != null ? correlationId : UUID.randomUUID().toString());
        WorkflowExecutionStore.StartResult started =
                executionStore.startOrLoad(idempotencyKey, ins, payloadHash, initialResult);
        if (!started.created()) {
            meterRegistry.counter("workflow.replays").increment();
            return started.result();
        }

        Map<String, Object> result = started.result();
        try {
            SoapModels.DroitsCnam droits = beginAndRun(
                    idempotencyKey, result, 2, "soap-read",
                    "ERREUR", () -> soap.verifierDroitsCNAM(ins, "CS-URGENCE"));
            result.put("droits", droits);
            boolean droitsOuverts = droits.isDroitsOuverts();
            finishStep(idempotencyKey, result, 2, droitsOuverts ? "OK" : "REFUS", droits);

            SoapModels.ActeMedical acte = new SoapModels.ActeMedical();
            acte.setCodeActe("CS-URGENCE");
            acte.setLibelle("Consultation d'urgence post-alerte domicile");
            acte.setLettreCle("CS");
            acte.setCoefficient(1);
            acte.setMontant(180);
            acte.setDateActe(LocalDate.now().toString());
            acte.setPraticien("Dr. Mehdi Lahlou");

            beginStep(idempotencyKey, result, 3);
            SoapModels.FeuilleDeSoins feuille;
            try {
                feuille = circuitBreakers.execute("soap-write", () -> soap.emettreFeuilleDeSoins(ins, acte));
            } catch (RuntimeException exception) {
                return degrade(idempotencyKey, result, 3, "INCONNU");
            }
            if (feuille == null) {
                return degrade(idempotencyKey, result, 3, "INCONNU");
            }
            result.put("feuilleSoins", feuille);
            String statutFeuille = feuille.getStatut();
            finishStep(idempotencyKey, result, 3,
                    statutFeuille == null || statutFeuille.isBlank() ? "INCONNU" : statutFeuille, feuille);

            Map<String, Object> ambulanceRequest = new LinkedHashMap<>();
            ambulanceRequest.put("ins", ins);
            ambulanceRequest.put("priorite", "CRITIQUE");
            ambulanceRequest.put("motif", String.valueOf(
                    alertePayload.getOrDefault("message", "Alerte domicile")));

            Map<?, ?> ambulance = beginAndRun(
                    idempotencyKey, result, 4, "rest-ambulance", "INCONNU",
                    () -> rest.post()
                            .uri("/api/urgences/ambulance")
                            .contentType(MediaType.APPLICATION_JSON)
                            .header("Idempotency-Key", idempotencyKey)
                            .body(ambulanceRequest)
                            .retrieve()
                            .body(Map.class));
            if (ambulance == null) {
                return degrade(idempotencyKey, result, 4, "INCONNU");
            }
            result.put("ambulance", ambulance);
            finishStep(idempotencyKey, result, 4, "OK", ambulance);

            beginStep(idempotencyKey, result, 5);
            boolean alerteConsolidee = false;
            String ingestionStatus;
            try {
                Map<String, Object> body = graphqlAlertBody(ins, alertePayload);
                circuitBreakers.execute("graphql-write", () -> {
                    graphqlInternal.post()
                            .uri("/internal/alertes")
                            .contentType(MediaType.APPLICATION_JSON)
                            .body(body)
                            .retrieve()
                            .toBodilessEntity();
                    return Boolean.TRUE;
                });
                alerteConsolidee = true;
                ingestionStatus = "OK";
            } catch (RuntimeException exception) {
                ingestionStatus = isTransientFailure(exception) ? "INCONNU" : "ERREUR";
                log.warn("L'ingestion GraphQL de l'alerte a échoué; issue enregistrée comme {}", ingestionStatus);
            }

            Map<String, Object> gqlBody = Map.of(
                    "query", "query($ins: ID!) { ficheIntervention(ins: $ins) { ins priorite synthese constantes { frequenceCardiaque saturation tensionSys chuteDetectee } alertesRecentes { id type gravite message news2Score news2Complete news2Details } patient { nom prenom pathologie risque traitements { medicament posologie } } } }",
                    "variables", Map.of("ins", ins));
            Map<?, ?> fiche;
            boolean lectureGraphQlOk;
            try {
                fiche = safeCall("graphql-read", () -> graphqlHttp.post()
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(gqlBody)
                        .retrieve()
                        .body(Map.class));
                lectureGraphQlOk = fiche != null && !fiche.containsKey("errors")
                        && fiche.get("data") instanceof Map<?, ?>;
            } catch (RuntimeException exception) {
                log.warn("La lecture GraphQL de la fiche d'intervention est indisponible");
                fiche = Map.of("errors", List.of(Map.of("message", "Dépendance GraphQL indisponible")));
                lectureGraphQlOk = false;
            }

            result.put("fiche", fiche);
            String graphqlStatus = alerteConsolidee && lectureGraphQlOk
                    ? "OK"
                    : ("INCONNU".equals(ingestionStatus) ? "INCONNU" : "ERREUR");
            Map<String, Object> graphqlDetail = new LinkedHashMap<>();
            graphqlDetail.put("ingestionAlerte", ingestionStatus);
            graphqlDetail.put("lectureFiche", lectureGraphQlOk ? "OK" : "ERREUR");
            graphqlDetail.put("fiche", fiche);
            finishStep(idempotencyKey, result, 5, graphqlStatus, graphqlDetail);

            boolean acteCertifie = "CERTIFIEE".equalsIgnoreCase(statutFeuille);
            boolean workflowCompleted = droitsOuverts && acteCertifie
                    && alerteConsolidee && lectureGraphQlOk;
            if (!alerteConsolidee || !lectureGraphQlOk) {
                compensate(idempotencyKey, result, ins);
            }
            result.put("executionStatus", workflowCompleted ? "TERMINE" : "DEGRADE");
            meterRegistry.counter("workflow.executions", "status",
                    workflowCompleted ? "TERMINE" : "DEGRADE").increment();
            executionStore.save(idempotencyKey, result, currentStep(result));
            return result;
        } catch (WorkflowStepException exception) {
            return degrade(idempotencyKey, result, exception.step(), exception.status());
        } catch (RuntimeException exception) {
            int currentStep = currentStep(result);
            return degrade(idempotencyKey, result, currentStep, "ERREUR");
        }
    }

    public Map<String, Object> fromGrpcAlert(MedicalAlert alert) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", alert.getId());
        payload.put("ins", alert.getIns());
        payload.put("type", alert.getType());
        payload.put("severity", alert.getSeverity());
        payload.put("message", alert.getMessage());
        payload.put("timestampMs", alert.getTimestampMs());
        payload.put("news2Score", alert.getNews2Score());
        payload.put("news2Complete", alert.getNews2Complete());
        payload.put("news2Details", alert.getNews2DetailsList());
        VitalSign v = alert.getVitals();
        payload.put("vitals", Map.of(
                "heartRate", v.getHeartRate(),
                "spo2", v.getSpo2(),
                "systolic", v.getSystolic(),
                "diastolic", v.getDiastolic(),
                "temperature", v.getTemperature(),
                "respiratoryRate", v.getRespiratoryRate(),
                "fallDetected", v.getFallDetected()));
        return executer(alert.getIns(), payload);
    }

    private <T> T beginAndRun(
            String idempotencyKey,
            Map<String, Object> result,
            int step,
            String dependency,
            String failureStatus,
            Supplier<T> operation) {
        beginStep(idempotencyKey, result, step);
        try {
            T value = safeCall(dependency, operation);
            if (value == null) {
                throw new WorkflowStepException(step, failureStatus);
            }
            return value;
        } catch (WorkflowStepException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new WorkflowStepException(step, failureStatus);
        }
    }

    private <T> T safeCall(String dependency, Supplier<T> operation) {
        RuntimeException lastFailure = null;
        for (int attempt = 1; attempt <= MAX_SAFE_ATTEMPTS; attempt++) {
            try {
                return circuitBreakers.execute(dependency, operation);
            } catch (RuntimeException exception) {
                lastFailure = exception;
                if (attempt == MAX_SAFE_ATTEMPTS || !isTransientFailure(exception)) {
                    throw exception;
                }
                try {
                    Thread.sleep(100);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Retry interrupted", interrupted);
                }
            }
        }
        throw lastFailure;
    }

    private boolean isTransientFailure(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof IOException || cause instanceof TimeoutException
                    || cause instanceof ConnectException || cause instanceof SocketTimeoutException) {
                return true;
            }
            if (cause instanceof RestClientResponseException responseException
                    && responseException.getStatusCode().is5xxServerError()) {
                return true;
            }
        }
        return false;
    }

    private Map<String, Object> graphqlAlertBody(String ins, Map<String, Object> alertePayload) {
        @SuppressWarnings("unchecked")
        Map<String, Object> vitals = (Map<String, Object>) alertePayload.getOrDefault("vitals", Map.of());
        Map<String, Object> alert = new LinkedHashMap<>();
        alert.put("id", alertePayload.getOrDefault("id", "AL-ORCH"));
        alert.put("type", alertePayload.getOrDefault("type", "ALERTE"));
        alert.put("gravite", alertePayload.getOrDefault("severity", "CRITIQUE"));
        alert.put("message", alertePayload.getOrDefault("message", ""));
        alert.put("horodatage", String.valueOf(
                alertePayload.getOrDefault("timestampMs", System.currentTimeMillis())));
        alert.put("news2Score", alertePayload.getOrDefault("news2Score", 0));
        alert.put("news2Complete", alertePayload.getOrDefault("news2Complete", false));
        alert.put("news2Details", alertePayload.getOrDefault("news2Details", List.of()));

        Map<String, Object> constantes = new LinkedHashMap<>();
        constantes.put("horodatage", String.valueOf(System.currentTimeMillis()));
        constantes.put("frequenceCardiaque", vitals.getOrDefault("heartRate", 0));
        constantes.put("saturation", vitals.getOrDefault("spo2", 0));
        constantes.put("tensionSys", vitals.getOrDefault("systolic", 0));
        constantes.put("tensionDia", vitals.getOrDefault("diastolic", 0));
        constantes.put("temperature", vitals.getOrDefault("temperature", 36.5));
        constantes.put("frequenceRespiratoire", vitals.getOrDefault("respiratoryRate", 0));
        constantes.put("chuteDetectee", vitals.getOrDefault("fallDetected", false));
        return Map.of("ins", ins, "alerte", alert, "constantes", constantes);
    }

    private Map<String, Object> initialResult(
            String ins, String alertId, Map<String, Object> alert, String idempotencyKey) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("workflow", "prise-en-charge-alerte-domicile");
        result.put("ins", ins);
        result.put("alertId", alertId);
        result.put("idempotencyKey", idempotencyKey);
        result.put("executionStatus", "EN_COURS");

        Map<String, Object> alertSummary = new LinkedHashMap<>();
        alertSummary.put("id", alertId);
        alertSummary.put("type", alert.getOrDefault("type", "ALERTE"));
        alertSummary.put("severity", alert.getOrDefault("severity", "CRITIQUE"));
        alertSummary.put("timestampMs", alert.getOrDefault("timestampMs", ""));

        List<Map<String, Object>> steps = new ArrayList<>();
        steps.add(step(1, "gRPC", "Alerte biométrique reçue", "OK", alertSummary));
        steps.add(step(2, "SOAP", "Vérification des droits CNAM", "PENDING", null));
        steps.add(step(3, "SOAP", "Émission feuille de soins certifiée", "PENDING", null));
        steps.add(step(4, "REST", "Ambulance + créneau urgence", "PENDING", null));
        steps.add(step(5, "GraphQL", "Fiche d'intervention consolidée", "PENDING", null));
        steps.add(step(6, "SAGA", "Compensation des effets connus", "NON_REQUISE", null));
        result.put("etapes", steps);
        result.put("droits", null);
        result.put("feuilleSoins", null);
        result.put("ambulance", null);
        result.put("fiche", null);
        return result;
    }

    private Map<String, Object> step(int order, String protocol, String action, String status, Object detail) {
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("ordre", order);
        step.put("protocole", protocol);
        step.put("action", action);
        step.put("statut", status);
        step.put("detail", detail);
        return step;
    }

    private void beginStep(String key, Map<String, Object> result, int order) {
        updateStep(result, order, "EN_COURS", null);
        result.put("executionStatus", "EN_COURS");
        executionStore.save(key, result, order);
    }

    private void finishStep(
            String key, Map<String, Object> result, int order, String status, Object detail) {
        updateStep(result, order, status, detail);
        executionStore.save(key, result, order);
    }

    private void compensate(String key, Map<String, Object> result, String ins) {
        beginStep(key, result, 6);
        Map<String, String> outcomes = new LinkedHashMap<>();

        String alertId = String.valueOf(result.get("alertId"));
        try {
            Map<?, ?> rollback = graphqlInternal.post()
                    .uri("/internal/alertes/{alertId}/compensate", alertId)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of("ins", ins))
                    .retrieve()
                    .body(Map.class);
            outcomes.put("graphql", rollback != null
                    && Boolean.TRUE.equals(rollback.get("compensated")) ? "ANNULEE" : "AUCUNE_ECRITURE");
        } catch (RuntimeException exception) {
            log.warn("Compensation GraphQL impossible pour l'alerte {}", alertId);
            outcomes.put("graphql", "ECHEC");
        }

        String missionId = valueFrom(result.get("ambulance"), "id", "missionId");
        if (missionId == null) {
            outcomes.put("ambulance", "INCONNUE");
        } else {
            try {
                Map<?, ?> cancellation = rest.post()
                        .uri("/api/urgences/ambulance/{id}/annuler", missionId)
                        .retrieve()
                        .body(Map.class);
                outcomes.put("ambulance", cancellation != null
                        && "ANNULEE".equals(cancellation.get("statut")) ? "ANNULEE" : "ECHEC");
            } catch (RuntimeException exception) {
                log.warn("Compensation ambulance impossible pour la mission {}", missionId);
                outcomes.put("ambulance", "ECHEC");
            }
        }

        Object rawSheet = result.get("feuilleSoins");
        String sheetId = rawSheet instanceof SoapModels.FeuilleDeSoins sheet
                ? sheet.getNumeroFeuille()
                : null;
        if (sheetId == null || sheetId.isBlank()) {
            outcomes.put("soap", "INCONNUE");
        } else {
            try {
                soap.annulerFeuilleDeSoins(ins, sheetId);
                outcomes.put("soap", "ANNULEE");
            } catch (RuntimeException exception) {
                log.warn("Compensation SOAP impossible pour la feuille {}", sheetId);
                outcomes.put("soap", "ECHEC");
            }
        }

        boolean fullyCompensated = outcomes.values().stream()
                .allMatch(status -> "ANNULEE".equals(status) || "AUCUNE_ECRITURE".equals(status));
        meterRegistry.counter("workflow.compensations", "status",
                fullyCompensated ? "COMPENSEE" : "PARTIELLE").increment();
        result.put("compensations", outcomes);
        result.put("compensationStatus", fullyCompensated ? "COMPENSEE" : "COMPENSATION_PARTIELLE");
        finishStep(key, result, 6,
                fullyCompensated ? "COMPENSEE" : "COMPENSATION_PARTIELLE", outcomes);
    }

    private String valueFrom(Object value, String primaryKey, String fallbackKey) {
        if (!(value instanceof Map<?, ?> map)) {
            return null;
        }
        Object primary = map.get(primaryKey);
        Object selected = primary != null ? primary : map.get(fallbackKey);
        return selected == null ? null : String.valueOf(selected);
    }

    private void updateStep(Map<String, Object> result, int order, String status, Object detail) {
        Object rawSteps = result.get("etapes");
        if (!(rawSteps instanceof List<?> steps)) {
            throw new IllegalStateException("Workflow steps are missing from persisted state");
        }
        for (Object rawStep : steps) {
            if (rawStep instanceof Map<?, ?> step && step.get("ordre") instanceof Number number
                    && number.intValue() == order) {
                @SuppressWarnings("unchecked")
                Map<String, Object> mutableStep = (Map<String, Object>) step;
                mutableStep.put("statut", status);
                mutableStep.put("detail", detail);
                return;
            }
        }
        throw new IllegalStateException("Workflow step " + order + " does not exist");
    }

    private Map<String, Object> degrade(
            String key, Map<String, Object> result, int failedStep, String stepStatus) {
        updateStep(result, failedStep, stepStatus, "Résultat non confirmé; aucune relance automatique d'un effet potentiellement appliqué.");
        Object rawSteps = result.get("etapes");
        if (rawSteps instanceof List<?> steps) {
            for (Object rawStep : steps) {
                if (rawStep instanceof Map<?, ?> step && step.get("ordre") instanceof Number number
                        && number.intValue() > failedStep && "PENDING".equals(step.get("statut"))) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> mutableStep = (Map<String, Object>) step;
                    mutableStep.put("statut", "NON_EXECUTE");
                }
            }
        }
        result.put("executionStatus", "DEGRADE");
        meterRegistry.counter("workflow.executions", "status", "DEGRADE").increment();
        result.put("recovery", "Reprise automatique arrêtée; vérifier l'effet externe avant toute action manuelle.");
        executionStore.save(key, result, failedStep);
        log.warn("Workflow d'urgence enregistré en état dégradé à l'étape {}", failedStep);
        return result;
    }

    private int currentStep(Map<String, Object> result) {
        Object rawSteps = result.get("etapes");
        if (rawSteps instanceof List<?> steps) {
            for (Object rawStep : steps) {
                if (rawStep instanceof Map<?, ?> step && "EN_COURS".equals(step.get("statut"))
                        && step.get("ordre") instanceof Number number) {
                    return number.intValue();
                }
            }
        }
        return 1;
    }

    private String normalizedAlertId(Map<String, Object> payload) {
        String alertId = String.valueOf(payload.getOrDefault("id", ""));
        if (!alertId.isBlank() && !"null".equalsIgnoreCase(alertId)) {
            return alertId;
        }
        return "anon-" + fingerprint(String.valueOf(payload.getOrDefault("ins", "")), payload);
    }

    private String fingerprint(String ins, Map<String, Object> payload) {
        try {
            return sha256(objectMapper.writeValueAsString(canonicalize(Map.of("ins", ins, "payload", payload))));
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("L'alerte ne peut pas être normalisée pour l'idempotence.", e);
        }
    }

    private Object canonicalize(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> sorted = new TreeMap<>();
            map.forEach((key, item) -> sorted.put(String.valueOf(key), canonicalize(item)));
            return sorted;
        }
        if (value instanceof List<?> list) {
            return list.stream().map(this::canonicalize).toList();
        }
        return value;
    }

    private String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }

    private static final class WorkflowStepException extends RuntimeException {
        private final int step;
        private final String status;

        private WorkflowStepException(int step, String status) {
            this.step = step;
            this.status = status;
        }

        private int step() {
            return step;
        }

        private String status() {
            return status;
        }
    }
}
