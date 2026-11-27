package com.yt.user.security;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.crypto.RSASSAVerifier;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Component;
import org.springframework.util.Assert;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.Date;
import java.util.Objects;
import java.util.UUID;

@Component
public class TokenService {
    private static final String BEGIN_PRIVATE_KEY = "-----BEGIN PRIVATE KEY-----";
    private static final String END_PRIVATE_KEY = "-----END PRIVATE KEY-----";
    private static final JWSHeader HEADER = new JWSHeader.Builder(JWSAlgorithm.RS256).type(JOSEObjectType.JWT).build();
    private static final int TOKEN_ID_MAX_BYTES = 128;

    private final RSASSASigner signer;
    private final RSASSAVerifier verifier;
    private final Clock clock;
    private final String issuer;
    private final String audience;
    private final Duration lifetime;

    @Autowired
    public TokenService(@Value("${JWT_PRIVATE_KEY_FILE}") String privateKeyFile) {
        this(readPrivateKey(privateKeyFile), Clock.systemUTC(), "user-service", "forcast-system", Duration.ofMinutes(15));
    }

    public TokenService(RSAPrivateCrtKey signingKey, Clock clock, String issuer, String audience, Duration lifetime) {
        Assert.hasText(issuer, "JWT issuer is required");
        Assert.hasText(audience, "JWT audience is required");
        Assert.isTrue(!lifetime.isNegative() && !lifetime.isZero() && lifetime.getNano() == 0,
                "JWT lifetime must be a positive number of whole seconds");
        this.signer = new RSASSASigner(signingKey);
        this.verifier = new RSASSAVerifier(publicKey(signingKey));
        this.clock = Objects.requireNonNull(clock, "clock");
        this.issuer = issuer;
        this.audience = audience;
        this.lifetime = lifetime;
    }

    // Implements: [REQ-01] [AC-25] issue a short-lived signed token for the authenticated subject.
    public IssuedToken issue(long userId) {
        Assert.isTrue(userId > 0, "JWT subject must be a positive account ID");
        Instant issuedAt = clock.instant().truncatedTo(ChronoUnit.SECONDS);
        Instant expiresAt = issuedAt.plus(lifetime);
        JWTClaimsSet claims = new JWTClaimsSet.Builder()
                .issuer(issuer)
                .audience(audience)
                .subject(Long.toString(userId))
                .issueTime(Date.from(issuedAt))
                .expirationTime(Date.from(expiresAt))
                .jwtID(UUID.randomUUID().toString())
                .build();
        SignedJWT jwt = new SignedJWT(HEADER, claims);
        try {
            jwt.sign(signer);
        } catch (JOSEException ex) {
            throw new IllegalStateException("Cannot sign session JWT", ex);
        }
        return new IssuedToken(jwt.serialize(), expiresAt);
    }

    // Implements: [REQ-01] [AC-25] reject invalid or expired tokens before authorization lookup.
    public VerifiedToken verify(String accessToken) {
        if (!StringUtils.hasText(accessToken)) {
            throw invalidToken();
        }
        try {
            SignedJWT jwt = SignedJWT.parse(accessToken);
            if (!JWSAlgorithm.RS256.equals(jwt.getHeader().getAlgorithm()) || !jwt.verify(verifier)) {
                throw invalidToken();
            }

            JWTClaimsSet claims = jwt.getJWTClaimsSet();
            Date issuedAt = claims.getIssueTime();
            Date expiresAt = claims.getExpirationTime();
            Date notBefore = claims.getNotBeforeTime();
            String tokenId = claims.getJWTID();
            Instant now = clock.instant();
            if (!issuer.equals(claims.getIssuer()) || !claims.getAudience().contains(audience)
                    || issuedAt == null || expiresAt == null || issuedAt.toInstant().isAfter(now)
                    || !expiresAt.after(issuedAt) || !now.isBefore(expiresAt.toInstant())
                    || (notBefore != null && notBefore.toInstant().isAfter(now)) || !StringUtils.hasText(tokenId)) {
                throw invalidToken();
            }

            byte[] tokenIdBytes = tokenId.getBytes(StandardCharsets.UTF_8);
            String subject = claims.getSubject();
            long userId = Long.parseLong(subject);
            if (userId <= 0 || !Long.toString(userId).equals(subject) || tokenIdBytes.length > TOKEN_ID_MAX_BYTES) {
                throw invalidToken();
            }
            return new VerifiedToken(userId, tokenIdBytes, expiresAt.toInstant());
        } catch (ParseException | NumberFormatException ex) {
            // Parser diagnostics may include user-provided token data.
            throw invalidToken();
        } catch (JOSEException ex) {
            throw new IllegalStateException("Cannot verify session JWT signature", ex);
        }
    }

    private static BadCredentialsException invalidToken() {
        return new BadCredentialsException("Invalid session token");
    }

    private static RSAPrivateCrtKey readPrivateKey(String privateKeyFile) {
        Assert.hasText(privateKeyFile, "JWT_PRIVATE_KEY_FILE is required");
        try {
            String pem = new String(Files.readAllBytes(Paths.get(privateKeyFile)), StandardCharsets.US_ASCII).trim();
            if (!pem.startsWith(BEGIN_PRIVATE_KEY) || !pem.endsWith(END_PRIVATE_KEY)) {
                throw new IllegalStateException("JWT_PRIVATE_KEY_FILE must contain an unencrypted PKCS#8 RSA private key");
            }
            String encoded = pem.substring(BEGIN_PRIVATE_KEY.length(), pem.length() - END_PRIVATE_KEY.length());
            byte[] key = Base64.getDecoder().decode(encoded.replaceAll("\\s", ""));
            PrivateKey decoded = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(key));
            if (!(decoded instanceof RSAPrivateCrtKey)) {
                throw new IllegalStateException("JWT_PRIVATE_KEY_FILE must contain an RSA key with public exponent");
            }
            return (RSAPrivateCrtKey) decoded;
        } catch (IOException | GeneralSecurityException | IllegalArgumentException ex) {
            throw new IllegalStateException("Cannot load session signing key from JWT_PRIVATE_KEY_FILE", ex);
        }
    }

    private static RSAPublicKey publicKey(RSAPrivateCrtKey signingKey) {
        try {
            return (RSAPublicKey) KeyFactory.getInstance("RSA").generatePublic(
                    new RSAPublicKeySpec(signingKey.getModulus(), signingKey.getPublicExponent()));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Cannot derive the session verification key", ex);
        }
    }

    public static final class IssuedToken {
        private final String accessToken;
        private final Instant expiresAt;

        private IssuedToken(String accessToken, Instant expiresAt) {
            this.accessToken = accessToken;
            this.expiresAt = expiresAt;
        }

        public String getAccessToken() { return accessToken; }

        public Instant getExpiresAt() { return expiresAt; }
    }

    public static final class VerifiedToken {
        private final long userId;
        private final byte[] tokenId;
        private final Instant expiresAt;

        private VerifiedToken(long userId, byte[] tokenId, Instant expiresAt) {
            this.userId = userId;
            this.tokenId = tokenId;
            this.expiresAt = expiresAt;
        }

        public long getUserId() { return userId; }

        public byte[] getTokenId() { return tokenId.clone(); }

        public Instant getExpiresAt() { return expiresAt; }
    }
}
