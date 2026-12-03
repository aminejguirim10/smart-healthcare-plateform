package tn.atlas.sante.gateway.api;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import reactor.core.publisher.Mono;

@RestController
@RequestMapping("/api/admin")
public class AdminManagementController {

    private final AdminManagementService service;

    public AdminManagementController(AdminManagementService service) {
        this.service = service;
    }

    @GetMapping("/users")
    public Mono<List<AdminManagementService.Account>> users() {
        return service.users();
    }

    @GetMapping("/patient-ids")
    public List<String> patientIds() {
        return service.patientIds();
    }

    @PostMapping("/users")
    public Mono<AdminManagementService.Account> createUser(@RequestBody CreateAccountRequest request) {
        if (request == null
                || blank(request.username())
                || blank(request.email())
                || blank(request.firstName())
                || blank(request.lastName())
                || request.initialPassword() == null
                || request.initialPassword().length() < 12) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Provide a username, email, first and last name, and a password of at least 12 characters.");
        }
        return service.create(request);
    }

    @PatchMapping("/users/{id}")
    public Mono<AdminManagementService.Account> updateUser(
            @PathVariable String id,
            @RequestBody UpdateAccountRequest request) {
        if (id == null || !id.matches("[A-Za-z0-9-]{1,80}") || request == null || blank(request.role())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid account update request.");
        }
        return service.update(id, request);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    public record CreateAccountRequest(
            String username,
            String email,
            String firstName,
            String lastName,
            String role,
            String initialPassword,
            List<String> patientIds) {}

    public record UpdateAccountRequest(
            boolean enabled,
            String role,
            List<String> patientIds) {}
}
