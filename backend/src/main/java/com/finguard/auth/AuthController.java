package com.finguard.auth;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/auth")
class AuthController {
    // Record types give authentication requests and responses an explicit JSON shape.
    record Login(@NotBlank @Email @Size(max = 254) String email,
                 @NotBlank @Size(max = 72) String password) {}
    record Registration(@NotBlank @Email @Size(max = 254) String email,
                        @NotBlank @Size(min = 12, max = 72) String password) {}
    record Token(String accessToken, String tokenType, int expiresIn) {}
    record UserView(UUID id, String email, List<String> roles) {}
    record LocalCredentials(String role, String email, String password) {}

    private final AuthService auth;
    private final boolean showLocalCredentials;
    private final List<LocalCredentials> localCredentials;

    AuthController(AuthService auth,
            @Value("${finguard.show-local-login-credentials}") boolean enabled,
            @Value("${server.address:}") String bindAddress,
            @Value("${finguard.admin-email}") String adminEmail,
            @Value("${finguard.admin-password}") String adminPassword) {
        this.auth = auth;
        this.showLocalCredentials = enabled && "127.0.0.1".equals(bindAddress);
        this.localCredentials = List.of(
            new LocalCredentials("Admin", adminEmail, adminPassword));
    }

    // The HTTP layer validates incoming authentication data before delegating it.
    @PostMapping("/login")
    Token login(@Valid @RequestBody Login request) {
        return new Token(auth.login(request.email(), request.password()), "Bearer", 900);
    }

    @GetMapping("/local-credentials")
    ResponseEntity<List<LocalCredentials>> localCredentials(HttpServletRequest request) {
        // Check both the listener configuration and the request's local origin.
        if (!showLocalCredentials || !Set.of("localhost", "127.0.0.1").contains(request.getServerName())
                || !"127.0.0.1".equals(request.getRemoteAddr())
                || "cross-site".equals(request.getHeader("Sec-Fetch-Site"))) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(localCredentials);
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    UserView register(@Valid @RequestBody Registration request) {
        // Public signup always creates an isolated customer owner.
        AppUser user = auth.register(request.email(), request.password(), AppUser.Role.OWNER);
        return new UserView(user.id(), user.email(), List.of(user.role().name()));
    }

    @GetMapping("/me")
    UserView me(@AuthenticationPrincipal Jwt jwt) {
        return new UserView(UUID.fromString(jwt.getSubject()), jwt.getClaimAsString("email"),
            jwt.getClaimAsStringList("roles"));
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Exposes registration, login and current-user
// endpoints.
//
// How the file fits into FinGuard
// Request records validate credentials, the service
// handles registration and authentication, and the
// profile endpoint reads the authenticated identity.
//
// Why the boundary exists
// The browser needs endpoints to register, sign in and
// check its current identity.
//
// Execution and data flow
// The controller connects authentication routes to
// AuthService and exposes the current user from an
// authenticated JWT. Request and response records hold a
// bounded set of fields.
//
// Design reasoning and trade-offs
// Authentication rules and token signing remain in the
// service and security configuration. Clients must also
// handle expired credentials and authorization failures.
//
// First place to read
// The HTTP layer validates incoming authentication data
// before delegating it.
//
// Second place to read
// Record types give authentication requests and
// responses an explicit JSON shape.
//
// Trace the caller and dependencies
// Follow the constructor dependencies to locate the
// boundary between this class and Spring-managed
// collaborators.
//
// Check the contract before editing
// Compare the Java type or method contract with its
// callers, the relevant SQL schema, and the tests before
// changing it.
//
// Verify the behavior
// For a service change, verify both the successful path
// and the first boundary where invalid input, a missing
// record, or an infrastructure failure stops processing.
//
// Before extending the implementation
// Use an existing caller or test as a concrete example.
// Track where each value changes representation, where
// errors surface, and which component owns the resulting
// state.
//


// What this does: Exposes registration, login and current-user endpoints.
// How it works: Request records validate credentials, the service handles registration and authentication, and the profile endpoint reads the authenticated identity.

// Why this file is needed: The browser needs endpoints to register, sign in and check its current identity.

// Beginner explanation: When someone signs in, this controller reads the submitted details and returns a token after the authentication service checks them.
