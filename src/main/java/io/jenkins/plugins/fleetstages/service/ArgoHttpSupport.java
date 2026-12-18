package io.jenkins.plugins.fleetstages.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.Collection;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509ExtendedTrustManager;

/**
 * Package-private HTTP client factory, SSRF/TLS validator, and request helper for Argo CD API calls (#A24, #A27).
 */
public final class ArgoHttpSupport {

    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(3);
    private static final int MAX_CUSTOM_CA_CLIENTS = 32;
    private static final Logger LOGGER = Logger.getLogger(ArgoHttpSupport.class.getName());

    private static volatile HttpClient standardClient;
    private static volatile HttpClient insecureClient;
    private static final ConcurrentHashMap<String, HttpClient> CUSTOM_CA_CLIENTS = new ConcurrentHashMap<>();

    private ArgoHttpSupport() {
    }

    /**
     * Validates an Argo CD server URL against SSRF risks (scheme, userinfo, query/fragment, link-local/metadata).
     * Returns {@code null} if valid, or a human-readable error message.
     */
    public static String validateServerUrl(String rawUrl) {
        String normalized = rawUrl != null ? rawUrl.trim() : "";
        while (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        if (normalized.isEmpty()) {
            return "Argo CD Server URL is required.";
        }
        URI uri;
        try {
            uri = URI.create(normalized);
        } catch (IllegalArgumentException ex) {
            return "Invalid Argo CD Server URL: " + ex.getMessage();
        }
        String scheme = uri.getScheme();
        if ((!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
                || uri.getHost() == null || uri.getHost().isBlank()) {
            return "Invalid Argo CD Server URL: must be http(s)://host[:port].";
        }
        if (uri.getRawUserInfo() != null) {
            return "Argo CD Server URL must not contain embedded credentials (user:pass@).";
        }
        if (uri.getRawQuery() != null || uri.getRawFragment() != null) {
            return "Argo CD Server URL must not contain query parameters or fragments.";
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        if ("169.254.169.254".equals(host)
                || "metadata.google.internal".equals(host)
                || "metadata.goog".equals(host)
                || host.startsWith("169.254.")
                || host.startsWith("[fe80:")
                || host.startsWith("fe80:")) {
            return "Blocked Argo CD Server URL host (cloud metadata / link-local address): " + host;
        }
        if (isLinkLocalIpLiteral(host)) {
            return "Blocked Argo CD Server URL host (link-local address): " + host;
        }
        return null;
    }

    /**
     * Validates an optional PEM-encoded X.509 CA certificate bundle.
     * Returns {@code null} if empty or valid, or an error message if malformed.
     */
    public static String validateCaCertificatePem(String pem) {
        if (pem == null || pem.isBlank()) {
            return null;
        }
        try {
            Collection<? extends Certificate> certs = parseCertificates(pem);
            if (certs.isEmpty()) {
                return "No X.509 certificates found in PEM input.";
            }
            return null;
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            return "Invalid PEM CA certificate: " + ex.getMessage();
        }
    }

    static String buildAppUrl(String serverUrl, String appName) {
        String encodedApp = URLEncoder.encode(appName, StandardCharsets.UTF_8).replace("+", "%20");
        return serverUrl + "/api/v1/applications/" + encodedApp;
    }

    static HttpResponse<String> sendGet(HttpClient client, String url, String bearerToken)
            throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(HTTP_TIMEOUT)
                .header("Accept", "application/json")
                .GET();
        if (bearerToken != null && !bearerToken.isBlank()) {
            builder.header("Authorization", "Bearer " + bearerToken);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    static HttpClient getClient(boolean ignoreTls) {
        return getClient(ignoreTls, null);
    }

    static HttpClient getClient(boolean ignoreTls, String caCertificatePem) {
        if (ignoreTls) {
            if (insecureClient == null) {
                insecureClient = buildInsecureClient();
            }
            return insecureClient;
        }
        if (caCertificatePem != null && !caCertificatePem.isBlank()) {
            String key = sha256Hex(caCertificatePem.trim());
            if (CUSTOM_CA_CLIENTS.size() >= MAX_CUSTOM_CA_CLIENTS && !CUSTOM_CA_CLIENTS.containsKey(key)) {
                CUSTOM_CA_CLIENTS.clear();
            }
            return CUSTOM_CA_CLIENTS.computeIfAbsent(key, k -> buildCustomCaClient(caCertificatePem));
        }
        if (standardClient == null) {
            standardClient = HttpClient.newBuilder()
                    .connectTimeout(HTTP_TIMEOUT)
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();
        }
        return standardClient;
    }

    private static Collection<? extends Certificate> parseCertificates(String pem)
            throws GeneralSecurityException {
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        ByteArrayInputStream in = new ByteArrayInputStream(pem.trim().getBytes(StandardCharsets.UTF_8));
        return cf.generateCertificates(in);
    }

    private static HttpClient buildCustomCaClient(String pem) {
        try {
            Collection<? extends Certificate> certs = parseCertificates(pem);
            if (certs.isEmpty()) {
                return getClient(false, null);
            }
            KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            ks.load(null, null);
            int idx = 0;
            for (Certificate cert : certs) {
                ks.setCertificateEntry("argo-ca-" + idx++, cert);
            }
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(ks);
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, tmf.getTrustManagers(), new SecureRandom());
            return HttpClient.newBuilder()
                    .connectTimeout(HTTP_TIMEOUT)
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .sslContext(ctx)
                    .build();
        } catch (GeneralSecurityException | IOException ex) {
            LOGGER.log(Level.WARNING, "Failed to initialize custom PEM CA SSLContext", ex);
            return getClient(false, null);
        }
    }

    private static HttpClient buildInsecureClient() {
        try {
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, new TrustManager[]{new TrustAllManager()}, new SecureRandom());
            return HttpClient.newBuilder()
                    .connectTimeout(HTTP_TIMEOUT)
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .sslContext(ctx)
                    .build();
        } catch (GeneralSecurityException ex) {
            LOGGER.log(Level.WARNING, "Failed to initialize insecure SSLContext", ex);
            return HttpClient.newBuilder()
                    .connectTimeout(HTTP_TIMEOUT)
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();
        }
    }

    private static boolean isLinkLocalIpLiteral(String host) {
        String bare = host.startsWith("[") && host.endsWith("]")
                ? host.substring(1, host.length() - 1) : host;
        boolean looksLikeIp = bare.indexOf(':') >= 0
                || bare.chars().allMatch(c -> (c >= '0' && c <= '9') || c == '.');
        if (!looksLikeIp) {
            return false;
        }
        try {
            InetAddress addr = InetAddress.getByName(bare);
            return addr.isLinkLocalAddress();
        } catch (IOException ex) {
            return false;
        }
    }

    static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 MessageDigest must be available", ex);
        }
    }

    private static final class TrustAllManager extends X509ExtendedTrustManager {
        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket) {}
        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket) {}
        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine) {}
        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine) {}
        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) {}
        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) {}
        @Override
        public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
    }
}
