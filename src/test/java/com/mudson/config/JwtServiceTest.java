package com.mudson.config;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private final JwtService jwt = new JwtService("unit-test-secret-at-least-32-bytes-long", "tolu-project-bank", 3600);

    @Test
    void issuedTokenVerifies() {
        assertThat(jwt.verify(jwt.issue("alice"))).hasValueSatisfying(c -> {
            assertThat(c.getSubject()).isEqualTo("alice");
            assertThat(c.getIssuer()).isEqualTo("tolu-project-bank");
            assertThat(c.getJWTID()).isNotBlank();
        });
    }

    @Test
    void tokenFromOtherSecretOrIssuerIsRejected() {
        JwtService otherKey = new JwtService("a-completely-different-secret-32-bytes!", "tolu-project-bank", 3600);
        JwtService otherIssuer = new JwtService("unit-test-secret-at-least-32-bytes-long", "someone-else", 3600);
        assertThat(jwt.verify(otherKey.issue("alice"))).isEmpty();
        assertThat(jwt.verify(otherIssuer.issue("alice"))).isEmpty();
    }

    @Test
    void expiredTokenIsRejected() {
        JwtService alreadyExpired = new JwtService("unit-test-secret-at-least-32-bytes-long", "tolu-project-bank", -1);
        assertThat(jwt.verify(alreadyExpired.issue("alice"))).isEmpty();
    }

    @Test
    void revokedTokenIsRejected() {
        String token = jwt.issue("alice");
        jwt.revoke(token);
        assertThat(jwt.verify(token)).isEmpty();
        assertThat(jwt.verify(jwt.issue("alice"))).isPresent(); // other tokens unaffected
    }

    @Test
    void garbageIsRejected() {
        assertThat(jwt.verify("not-a-jwt")).isEmpty();
        assertThat(jwt.verify("")).isEmpty();
    }

    @Test
    void shortSecretIsRefusedAtStartup() {
        assertThatThrownBy(() -> new JwtService("too-short", "x", 60)).isInstanceOf(IllegalStateException.class);
    }
}
