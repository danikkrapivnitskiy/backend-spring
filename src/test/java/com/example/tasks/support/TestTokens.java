package com.example.tasks.support;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import java.io.InputStream;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.RSAPublicKeySpec;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/** Builds real signed tokens for tests; keys here are demo-only. */
public final class TestTokens {

    private static final JwtEncoder TEST_ENCODER = encoderFor(testKey());

    private TestTokens() {}

    private static RSAKey testKey() {
        return keyFrom(new ClassPathResource("test/test-private.pem"));
    }

    private static RSAKey keyFrom(Resource privateKeyPem) {
        try (InputStream in = privateKeyPem.getInputStream()) {
            RSAPrivateCrtKey priv = (RSAPrivateCrtKey) RsaKeyConverters.pkcs8().convert(in);
            RSAPublicKey pub =
                    (RSAPublicKey)
                            KeyFactory.getInstance("RSA")
                                    .generatePublic(
                                            new RSAPublicKeySpec(
                                                    priv.getModulus(), priv.getPublicExponent()));
            return new RSAKey.Builder(pub).privateKey(priv).build();
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static JwtEncoder encoderFor(RSAKey key) {
        return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(key)));
    }

    public static JwtClaimsSet.Builder claims(String sub, Duration validFor) {
        Instant now = Instant.now();
        JwtClaimsSet.Builder builder =
                JwtClaimsSet.builder()
                        .issuedAt(now.minus(Duration.ofHours(2)))
                        .expiresAt(now.plus(validFor));
        return sub == null ? builder : builder.subject(sub);
    }

    public static String signedWithTestKey(JwtClaimsSet claims) {
        return sign(TEST_ENCODER, claims);
    }

    /**
     * Signed with the demo key under dev/, as scripts/mint-token.sh does; read from the working
     * directory.
     */
    public static String signedWithDevKey(JwtClaimsSet claims) {
        return sign(encoderFor(keyFrom(new FileSystemResource("dev/dev-private.pem"))), claims);
    }

    public static String valid(String sub) {
        return signedWithTestKey(claims(sub, Duration.ofHours(1)).build());
    }

    /** RS256, well-formed, but signed by a key the application does not trust. */
    public static String signedWithOtherKey(JwtClaimsSet claims) {
        try {
            return sign(encoderFor(new RSAKeyGenerator(2048).generate()), claims);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static String hs256(String sub) {
        try {
            SignedJWT jwt =
                    new SignedJWT(
                            new JWSHeader(JWSAlgorithm.HS256),
                            new JWTClaimsSet.Builder()
                                    .subject(sub)
                                    .expirationTime(Date.from(Instant.now().plusSeconds(3600)))
                                    .build());
            // Algorithm confusion: the attacker uses the public key's encoded bytes as the HMAC
            // secret
            jwt.sign(new MACSigner(testKey().toRSAPublicKey().getEncoded()));
            return jwt.serialize();
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    public static String algNone(String sub) {
        return new PlainJWT(
                        new JWTClaimsSet.Builder()
                                .subject(sub)
                                .expirationTime(Date.from(Instant.now().plusSeconds(3600)))
                                .build())
                .serialize();
    }

    private static String sign(JwtEncoder encoder, JwtClaimsSet claims) {
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
