package com.yt.user.security;

import org.apache.catalina.connector.Connector;
import org.apache.coyote.http11.Http11NioProtocol;
import org.apache.tomcat.util.net.SSLHostConfig;
import org.apache.tomcat.util.net.SSLHostConfigCertificate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.embedded.tomcat.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.WebServerFactoryCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.util.Assert;

import javax.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.cert.CertificateParsingException;
import java.security.cert.X509Certificate;
import java.util.Collection;
import java.util.List;

@Configuration(proxyBeanMethods = false)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class InternalServiceSecurity {
    private static final String PATH = "/internal/authorizations/check";
    private static final String PEER_CERTIFICATES = "javax.servlet.request.X509Certificate";
    private static final int DNS_NAME = 2;

    // Implements: [REQ-01] [AC-25], plan §3–4 require the TLS-authenticated data-service identity before checking the JWT.
    @Bean
    @Order(1)
    SecurityFilterChain internalServiceFilterChain(HttpSecurity http) throws Exception {
        return http.antMatcher(PATH)
                .csrf(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(sessions -> sessions.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(errors -> errors.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.FORBIDDEN)))
                .authorizeHttpRequests(requests -> requests
                        .antMatchers(HttpMethod.POST, PATH)
                        .access((authentication, context) -> new AuthorizationDecision(isDataService(context.getRequest())))
                        .anyRequest().denyAll())
                .build();
    }

    private static boolean isDataService(HttpServletRequest request) {
        Object peer = request.getAttribute(PEER_CERTIFICATES);
        if (!request.isSecure() || !(peer instanceof X509Certificate[])) {
            return false;
        }
        X509Certificate[] chain = (X509Certificate[]) peer;
        if (chain.length == 0) {
            return false;
        }
        try {
            Collection<List<?>> names = chain[0].getSubjectAlternativeNames();
            return names != null && names.stream().anyMatch(name -> name.size() == 2
                    && Integer.valueOf(DNS_NAME).equals(name.get(0))
                    && name.get(1) instanceof String && "data-service".equalsIgnoreCase((String) name.get(1)));
        } catch (CertificateParsingException ex) {
            throw new AccessDeniedException("Cannot read the TLS peer identity", ex);
        }
    }

    // Implements: [REQ-01] [AC-25], plan §4 validate client certificates on the internal TLS listener.
    @Bean
    WebServerFactoryCustomizer<TomcatServletWebServerFactory> internalAuthorizationTlsConnector(Environment environment) {
        return factory -> {
            int port = environment.getProperty("authorization.tls.port", Integer.class, -1);
            if (port == -1) {
                return;
            }
            Assert.isTrue(port >= 0 && port <= 65535, "Invalid authorization.tls.port");
            String keyPassword = required(environment, "authorization.tls.key-store-password");
            String trustPassword = required(environment, "authorization.tls.trust-store-password");

            Connector connector = new Connector(Http11NioProtocol.class.getName());
            connector.setPort(port);
            connector.setScheme("https");
            connector.setSecure(true);

            SSLHostConfig tls = new SSLHostConfig();
            tls.setProtocols("TLSv1.2+TLSv1.3");
            tls.setCertificateVerification("required");
            tls.setTrustStore(loadStore(environment, "authorization.tls.trust-store", trustPassword));
            SSLHostConfigCertificate certificate = new SSLHostConfigCertificate(tls, SSLHostConfigCertificate.Type.UNDEFINED);
            certificate.setCertificateKeystore(loadStore(environment, "authorization.tls.key-store", keyPassword));
            certificate.setCertificateKeystorePassword(keyPassword);
            tls.addCertificate(certificate);

            Http11NioProtocol protocol = (Http11NioProtocol) connector.getProtocolHandler();
            protocol.setSSLEnabled(true);
            protocol.addSslHostConfig(tls);
            factory.addAdditionalTomcatConnectors(connector);
        };
    }

    private static KeyStore loadStore(Environment environment, String property, String password) {
        String file = required(environment, property);
        try (InputStream input = Files.newInputStream(Paths.get(file))) {
            KeyStore store = KeyStore.getInstance("PKCS12");
            store.load(input, password.toCharArray());
            Assert.state(store.size() > 0, property + " is empty");
            return store;
        } catch (IOException | GeneralSecurityException ex) {
            throw new IllegalStateException("Cannot load " + property, ex);
        }
    }

    private static String required(Environment environment, String property) {
        String value = environment.getRequiredProperty(property);
        Assert.hasText(value, property + " is required for internal authorization TLS");
        return value;
    }
}
