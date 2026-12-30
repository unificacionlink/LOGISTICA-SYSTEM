package com.tdem.logistica.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class JwtService {

    private final SecretKey key;
    private final long expirationMinutes;
    private final long rememberDays;

    public JwtService(
            @Value("${app.jwt.secret}") String secret,
            @Value("${app.jwt.expiration-minutes}") long expirationMinutes,
            @Value("${app.jwt.remember-days}") long rememberDays) {
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expirationMinutes = expirationMinutes;
        this.rememberDays = rememberDays;
    }

    /** Claim con la sesion del token (DEC-L090: sesion unica). */
    public static final String CLAIM_SESION = "sid";

    /** Claim de la sesion recordada (DEC-L139): al cambiar la contrasena el token nuevo dura lo mismo. */
    public static final String CLAIM_RECORDAR = "rec";

    public String generar(UUID userId, List<String> roles, UUID sesion, boolean recordar) {
        Instant ahora = Instant.now();
        return Jwts.builder()
                .subject(userId.toString())
                .claim("roles", roles)
                .claim(CLAIM_SESION, sesion.toString())
                .claim(CLAIM_RECORDAR, recordar)
                .issuedAt(Date.from(ahora))
                .expiration(Date.from(ahora.plus(vigencia(recordar))))
                .signWith(key)
                .compact();
    }

    /** Cuanto vale el token: una jornada, o los dias de la sesion recordada (sin renovarse sola). */
    public Duration vigencia(boolean recordar) {
        return recordar ? Duration.ofDays(rememberDays) : Duration.ofMinutes(expirationMinutes);
    }

    public boolean esRecordada(String token) {
        return token != null && validar(token)
                .map(c -> Boolean.TRUE.equals(c.get(CLAIM_RECORDAR))).orElse(false);
    }

    /** La sesion del token; null si es un token anterior a la sesion unica. */
    public static UUID sesion(Claims claims) {
        Object sid = claims.get(CLAIM_SESION);
        try {
            return sid == null ? null : UUID.fromString(sid.toString());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    public Optional<Claims> validar(String token) {
        try {
            return Optional.of(Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload());
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
