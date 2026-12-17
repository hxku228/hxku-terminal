package com.hxku_terminal.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("demo")
class GatewayRoutesTest {
    private static final String TOKEN = "gateway-test-token";
    private static final String INTENT = "11111111-1111-4111-8111-000000000007";
    private static final AtomicReference<Received> received = new AtomicReference<>();
    private static final HttpServer upstream = startUpstream();

    @Autowired TestRestTemplate client;
    @MockitoBean JwtDecoder decoder;

    @DynamicPropertySource
    static void backend(DynamicPropertyRegistry properties) {
        for (String name : new String[]{"tracking", "trading", "portfolio"}) {
            properties.add("gateway.upstream." + name, () -> "http://127.0.0.1:" + upstream.getAddress().getPort());
        }
    }

    @BeforeEach
    void token() {
        received.set(null);
        when(decoder.decode(TOKEN)).thenReturn(Jwt.withTokenValue(TOKEN).header("alg", "RS256")
            .subject("11111111-1111-4111-8111-000000000010").build());
    }

    @AfterAll
    static void stopUpstream() {
        upstream.stop(0);
    }

    @Test
    void forwardsBodyAndIdempotencyHeaderAndPreservesProblemResponse() {
        String json = "{\"walletAddress\":\"example\"}";
        var headers = authorized();
        headers.set("Idempotency-Key", INTENT);
        headers.setContentType(MediaType.APPLICATION_JSON);
        var response = client.exchange("/api/v1/tracking/wallets", HttpMethod.POST,
            new HttpEntity<>(json, headers), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
        assertThat(response.getBody()).contains("\"detail\":\"Already created\"");
        assertThat(received.get()).isEqualTo(new Received("POST", "/api/v1/tracking/wallets",
            "Bearer " + TOKEN, INTENT, json));
    }

    @Test
    void keepsQueryParametersAndRewritesOnlyTheDemoPath() {
        var request = new HttpEntity<>(authorized());
        var response = client.exchange("/api/v1/positions?walletId=" + INTENT + "&page=1", HttpMethod.GET, request, String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(received.get().path()).isEqualTo("/api/v1/positions?walletId=" + INTENT + "&page=1");

        response = client.exchange("/api/v1/demo/orders/" + INTENT, HttpMethod.GET, request, String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(received.get().path()).isEqualTo("/internal/demo/orders/" + INTENT);
        assertThat(received.get().authorization()).isEqualTo("Bearer " + TOKEN);
    }

    @Test
    void requiresJwtAndDoesNotExposeInternalPaths() {
        assertThat(client.getForEntity("/api/v1/positions", String.class).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
        var request = new HttpEntity<>(authorized());
        var hidden = client.exchange("/internal/demo/orders/" + INTENT, HttpMethod.GET, request, String.class);
        assertThat(hidden.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(received.get()).isNull();
    }

    private static HttpHeaders authorized() {
        var headers = new HttpHeaders();
        headers.setBearerAuth(TOKEN);
        return headers;
    }

    private static HttpServer startUpstream() {
        try {
            var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/", GatewayRoutesTest::reply);
            server.start();
            return server;
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static void reply(HttpExchange exchange) throws IOException {
        try (exchange) {
            var headers = exchange.getRequestHeaders();
            received.set(new Received(exchange.getRequestMethod(), exchange.getRequestURI().toString(),
                headers.getFirst(HttpHeaders.AUTHORIZATION), headers.getFirst("Idempotency-Key"),
                new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)));
            boolean conflict = exchange.getRequestMethod().equals("POST");
            var body = (conflict ? "{\"status\":409,\"detail\":\"Already created\"}" : "{}")
                .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", conflict ? "application/problem+json" : "application/json");
            exchange.sendResponseHeaders(conflict ? 409 : 200, body.length);
            exchange.getResponseBody().write(body);
        }
    }

    private record Received(String method, String path, String authorization, String idempotencyKey, String body) {}
}
