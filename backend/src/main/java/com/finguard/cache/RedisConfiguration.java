package com.finguard.cache;

import java.net.URI;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import redis.clients.jedis.JedisPooled;
import redis.clients.jedis.exceptions.JedisException;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "REDIS_URL")
class RedisConfiguration {
    @Bean(destroyMethod = "close")
    JedisPooled redisClient(@Value("${REDIS_URL}") String redisUrl) {
        URI endpoint;
        try {
            endpoint = URI.create(redisUrl);
        } catch (IllegalArgumentException ex) {
            // The URI parser's exception can include the password.
            throw new IllegalArgumentException("REDIS_URL must be a valid rediss:// URL");
        }
        if (!"rediss".equalsIgnoreCase(endpoint.getScheme()) || endpoint.getHost() == null) {
            throw new IllegalArgumentException("REDIS_URL must use rediss:// with a valid host");
        }
        return new JedisPooled(endpoint);
    }

    @Bean
    HealthIndicator redisHealthIndicator(JedisPooled redisClient) {
        return () -> {
            try {
                return "PONG".equals(redisClient.ping()) ? Health.up().build() : Health.down().build();
            } catch (JedisException ex) {
                // Publish the health status without including connection details.
                return Health.down().build();
            }
        };
    }
}

// TECHNICAL OVERVIEW
//
// Configuration boundary
// Spring loads this configuration when REDIS_URL is supplied.
// Native startup can read the value from the ignored runtime directory.
// A shell environment variable takes precedence over the runtime file.
// Compose can provide the same setting to a backend container.
// A deployment can leave the setting unset to omit the Redis beans.
//
// URI and authentication
// The URI holds the endpoint, port and authentication information.
// URI.create parses those fields before Jedis uses the connection.
// This configuration checks for a valid host and the rediss scheme.
// Jedis reads the credentials from the parsed URI when connecting.
// The URI scheme selects encrypted transport to the Redis service.
// A malformed URL can include credentials in its parsing error.
// The configuration replaces that error with a message safe to log.
//
// Connection ownership
// The client is a Spring singleton shared by consumers in the app.
// JedisPooled leases connections from a pool for Redis commands.
// Reusing the client avoids creating a new pool on every health request.
// Spring invokes close on the bean when the application shuts down.
// Connection limits and network timeouts belong at this client boundary.
//
// Health reporting
// Actuator discovers the HealthIndicator as the redis contributor.
// The indicator sends PING and checks for an expected PONG response.
// PING tests connectivity without inserting or changing application data.
// A connection error is mapped to DOWN without including its text.
// The caller can see availability without seeing the password or URI.
// A successful PING checks reachability and authentication at that moment.
// Write permissions and round-trip behavior can be tested separately.
// Use a uniquely named expiring key when checking those operations.
//
// Effect on the rest of FinGuard
// Transaction ingestion and case persistence continue to use PostgreSQL.
// The Redis client is available for features that explicitly need Redis.
// Adding this connection does not change how the existing workflows
// calculate scores, forward Kafka messages, or retrieve policy evidence.
// Health checks report a configured dependency failure to operators.
// A deployment should choose deliberately which checks gate traffic.
//
// What to verify when making changes
// Confirm the application starts with Redis configured and unconfigured.
// Check that TLS and authentication succeed against the target endpoint.
// Confirm that failed connections produce a sanitized status.
// Keep credentials out of documentation, responses and tracked files.
// If a Redis feature is added, define the key prefix and expiration.
// For new cache reads, define what callers see when Redis is unavailable.
// Keep the authoritative database write separate from cache maintenance.
// Document whether cache contents can be rebuilt from PostgreSQL.
//
// Beginner explanation
// This file gives the Java app a reusable connection to Redis. The health
// check asks Redis if it is reachable and reports only whether it answered.
