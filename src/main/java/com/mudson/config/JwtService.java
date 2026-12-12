package com.mudson.config;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.MACVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Issues and verifies the app's own HS256 JWTs (replaces Supabase auth).
 *
 * Logout revokes a token by its jti. Revocations are kept in memory until the token would
 * have expired anyway, so they are lost on restart (tokens are short-lived, see jwt.expiry-seconds).
 */
@Service
public class JwtService {

    private final byte[] secret;
    private final String issuer;
    private final long expirySeconds;
    private final Map<String, Instant> revoked = new ConcurrentHashMap<>();

    public JwtService(@Value("${jwt.secret}") String secret,
                      @Value("${jwt.issuer:tolu-project-bank}") String issuer,
                      @Value("${jwt.expiry-seconds:3600}") long expirySeconds) {
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        if (this.secret.length < 32) {
            throw new IllegalStateException("jwt.secret (JWT_SECRET) must be at least 32 bytes");
        }
        this.issuer = issuer;
        this.expirySeconds = expirySeconds;
    }

    public long getExpirySeconds() {
        return expirySeconds;
    }

    public String issue(String username) {
        Instant now = Instant.now();
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .subject(username)
                .issuer(issuer)
                .jwtID(UUID.randomUUID().toString())
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(expirySeconds)))
                .build();
        try {
            SignedJWT jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
            jwt.sign(new MACSigner(secret));
            return jwt.serialize();
        } catch (JOSEException e) {
            throw new IllegalStateException("Could not sign JWT", e);
        }
    }

    /**
     * @return the token's claims if the signature, algorithm, issuer and expiry are valid
     *         and it has not been revoked; empty otherwise.
     */
    public Optional<JWTClaimsSet> verify(String token) {
        try {
            SignedJWT jwt = SignedJWT.parse(token);
            if (!JWSAlgorithm.HS256.equals(jwt.getHeader().getAlgorithm())) {
                return Optional.empty();
            }
            if (!jwt.verify(new MACVerifier(secret))) {
                return Optional.empty();
            }
            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            Date exp = claims.getExpirationTime();
            if (exp == null || !exp.toInstant().isAfter(Instant.now())) {
                return Optional.empty();
            }
            if (!issuer.equals(claims.getIssuer()) || claims.getSubject() == null) {
                return Optional.empty();
            }
            if (claims.getJWTID() == null || revoked.containsKey(claims.getJWTID())) {
                return Optional.empty();
            }
            return Optional.of(claims);
        } catch (ParseException | JOSEException e) {
            return Optional.empty();
        }
    }

    /** Revoke a valid token until its expiry. Invalid tokens are ignored. */
    public void revoke(String token) {
        verify(token).ifPresent(claims ->
                revoked.put(claims.getJWTID(), claims.getExpirationTime().toInstant()));
        Instant now = Instant.now();
        revoked.values().removeIf(expiry -> expiry.isBefore(now));
    }
}
