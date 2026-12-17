package com.finguard.auth;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.util.Base64;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.*;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
class SecurityConfig {
    static final String ISSUER = "finguard";

    @Bean
    SecretKey signingKey(@Value("${finguard.jwt-secret}") String secret) {
        byte[] bytes = Base64.getDecoder().decode(secret);
        if (bytes.length < 32) {
            throw new IllegalArgumentException("JWT_SECRET must encode at least 32 random bytes");
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    @Bean
    JwtEncoder jwtEncoder(SecretKey key) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    @Bean
    JwtDecoder jwtDecoder(SecretKey key) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));
        return decoder;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    // URL and method rules protect endpoints independently of frontend buttons.
    SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        // Translate stored roles into authorities that Spring can match against API rules.
        var roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("roles");
        roles.setAuthorityPrefix("ROLE_");
        var converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);

        return http
            .csrf(csrf -> csrf.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a
                .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/redis", "/actuator/prometheus").permitAll()
                // API clients can discover the contract before authenticating.
                .requestMatchers(HttpMethod.GET, "/api/openapi.json").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/v1/auth/login", "/api/v1/auth/register").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/v1/auth/local-credentials").permitAll()
                // Internal tools can traverse accounts, so only operators may access them.
                .requestMatchers("/api/v1/transactions/*/network", "/api/v1/anomaly/**",
                    "/api/v1/accounts/*/relationships", "/api/v1/accounts/*/connected-transactions",
                    "/api/v1/documents/**", "/api/v1/investigations/**", "/api/v1/audit/**",
                    "/api/v1/dashboard", "/api/v1/rag/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/v1/auth/me", "/api/v1/accounts",
                    "/api/v1/transactions", "/api/v1/transactions/*",
                    "/api/v1/transactions/account/*", "/api/v1/transactions/*/anomaly").hasAnyRole("ADMIN", "OWNER")
                .requestMatchers(HttpMethod.POST, "/api/v1/accounts", "/api/v1/transactions").hasAnyRole("ADMIN", "OWNER")
                .requestMatchers(HttpMethod.PUT, "/api/v1/accounts/*/bank-number").hasAnyRole("ADMIN", "OWNER")
                .requestMatchers(HttpMethod.POST, "/api/v1/statements/preview", "/api/v1/statements/import").hasAnyRole("ADMIN", "OWNER")
                .requestMatchers(HttpMethod.PUT, "/api/v1/transactions/*").hasRole("ADMIN")
                .requestMatchers(HttpMethod.DELETE, "/api/v1/transactions/*").hasRole("ADMIN")
                .anyRequest().denyAll())
            .oauth2ResourceServer(o -> o.jwt(jwt -> jwt.jwtAuthenticationConverter(converter)))
            .build();
    }
}

// TECHNICAL OVERVIEW
//
// Responsibility
// Enforces authentication and API access by role.
//
// How the file fits into FinGuard
// It configures stateless bearer-token authentication,
// validates the JWT issuer and signature, and applies
// HTTP method and path rules for administrators and
// customer owners.
//
// Why the boundary exists
// Every protected endpoint needs consistent
// authentication and authorization.
//
// Execution and data flow
// The filter chain determines which paths are public and
// which require authenticated roles. Token codecs are
// configured from the signing secret and JWT issuer
// settings. Protected audit routes derive identity from
// the verified principal.
//
// Design reasoning and trade-offs
// The browser sending an identifier never substitutes
// for authentication. Test both allowed and denied
// requests when adding endpoints or roles.
//
// First place to read
// URL and method rules protect endpoints independently
// of frontend buttons.
//
// Second place to read
// Translate stored roles into authorities that Spring
// can match against API rules.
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


// What this does: Enforces authentication and API access by role.
// How it works: It configures stateless bearer-token authentication, validates the JWT issuer and signature, and applies HTTP method and path rules for platform admins and customer owners.

// Why this file is needed: Every protected endpoint needs consistent authentication and authorization.

// Beginner explanation: Think of this as the API entry check. It verifies a caller's signed token and checks whether that person's role can use the requested endpoint.
