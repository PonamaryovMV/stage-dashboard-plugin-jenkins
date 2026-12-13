package io.jenkins.plugins.fleetstages.service;

import java.io.IOException;
import java.net.Socket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;

/**
 * Package-private HTTP client factory and request helper for Argo CD API calls.
 */
final class ArgoHttpSupport {

    private static final Duration HTTP_TIMEOUT = Duration.ofSeconds(3);
    private static final Logger LOGGER = Logger.getLogger(ArgoHttpSupport.class.getName());

    private static volatile HttpClient standardClient;
    private static volatile HttpClient insecureClient;

    private ArgoHttpSupport() {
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
        if (!ignoreTls) {
            if (standardClient == null) {
                standardClient = HttpClient.newBuilder().connectTimeout(HTTP_TIMEOUT).build();
            }
            return standardClient;
        }
        if (insecureClient == null) {
            insecureClient = buildInsecureClient();
        }
        return insecureClient;
    }

    private static HttpClient buildInsecureClient() {
        try {
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, new TrustManager[]{new TrustAllManager()}, new SecureRandom());
            return HttpClient.newBuilder()
                    .connectTimeout(HTTP_TIMEOUT)
                    .sslContext(ctx)
                    .build();
        } catch (GeneralSecurityException ex) {
            LOGGER.log(Level.WARNING, "Failed to initialize insecure SSLContext", ex);
            return HttpClient.newBuilder().connectTimeout(HTTP_TIMEOUT).build();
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
