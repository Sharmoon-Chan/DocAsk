package com.kama.jchatmind.models;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.DoubleNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.LoggerFactory;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ModelRuntimeRerankTest {
    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void requestUsesBoundEndpointKeyAndAllDocumentsWithoutTopN() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicReference<JsonNode> request = new AtomicReference<>();
        AtomicReference<String> key = new AtomicReference<>();
        AtomicReference<String> method = new AtomicReference<>();
        AtomicInteger calls = new AtomicInteger();
        server.createContext("/v1/rerank", exchange -> {
            calls.incrementAndGet();
            method.set(exchange.getRequestMethod());
            request.set(JSON.readTree(exchange.getRequestBody()));
            key.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] body;
            try (var stream = getClass().getClassLoader().getResourceAsStream("retrieval-golden/rerank/siliconflow-response.json")) {
                body = stream.readAllBytes();
            }
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (var output = exchange.getResponseBody()) { output.write(body); }
        });
        server.start();
        try (var runtime = runtime(WebClient.builder())) {
            var result = runtime.rerank(model("openai", "http://127.0.0.1:" + server.getAddress().getPort() + "/v1"),
                    "configured-rerank", "fixture-question", List.of("first", "second", "third"), 3000);
            assertEquals(3, result.scores().size());
            assertEquals("POST", method.get());
            assertEquals("Bearer fixture-secret", key.get());
            assertEquals(JSON.readTree("""
                    {"model":"configured-rerank","query":"fixture-question","documents":["first","second","third"],"return_documents":false}
                    """), request.get());
            assertEquals(1, calls.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void liveFixtureParsesUnknownFieldsAndNullDocuments() throws Exception {
        try (var stream = getClass().getClassLoader().getResourceAsStream("retrieval-golden/rerank/siliconflow-response.json");
             var runtime = runtime(WebClient.builder())) {
            ObjectNode body = (ObjectNode) JSON.readTree(stream);
            body.put("id", "changing-id").put("future-field", "ignored");
            var scores = runtime.extractRerank(body, 3);
            assertEquals(List.of(1, 0, 2), scores.stream().map(RerankResult.RerankScore::index).toList());
            assertEquals(0.9962695837020874, scores.get(0).relevanceScore());
            assertEquals(1.667284050199669e-05, scores.get(1).relevanceScore());
            assertEquals(1.6040854461607523e-05, scores.get(2).relevanceScore());
        }
    }

    @ParameterizedTest
    @MethodSource("invalidResponseBodies")
    void rejectsInvalidBatch(JsonNode body) {
        try (var runtime = runtime(WebClient.builder())) {
            RerankException failure = assertThrows(RerankException.class, () -> runtime.extractRerank(body, 2));
            assertEquals(RerankException.Reason.INVALID_RESPONSE, failure.reason());
        }
    }

    static Stream<JsonNode> invalidResponseBodies() throws Exception {
        List<JsonNode> cases = new ArrayList<>();
        for (String body : List.of("null", "[]", "{}", "{\"results\":null}", "{\"results\":{}}",
                "{\"results\":[]}", "{\"results\":[{}]}", "{\"results\":[{},{},{}]}",
                "{\"results\":[null,{}]}", "{\"results\":[1,{}]}")) cases.add(JSON.readTree(body));
        for (String index : List.of("null", "true", "0.5", "\"0\"", "-1", "2", "2147483648")) {
            cases.add(JSON.readTree("{\"results\":[{\"index\":" + index
                    + ",\"relevance_score\":0.5},{\"index\":1,\"relevance_score\":0.6}]}"));
        }
        cases.add(JSON.readTree("{\"results\":[{\"relevance_score\":0.5},{\"index\":1,\"relevance_score\":0.6}]}"));
        cases.add(JSON.readTree("{\"results\":[{\"index\":0,\"relevance_score\":0.5},{\"index\":0,\"relevance_score\":0.6}]}"));
        for (String score : List.of("null", "true", "\"0.5\"", "1e1000")) {
            cases.add(JSON.readTree("{\"results\":[{\"index\":0,\"relevance_score\":" + score
                    + "},{\"index\":1,\"relevance_score\":0.6}]}"));
        }
        cases.add(JSON.readTree("{\"results\":[{\"index\":0},{\"index\":1,\"relevance_score\":0.6}]}"));
        for (double nonfinite : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            ObjectNode body = (ObjectNode) JSON.readTree("{\"results\":[{\"index\":0},{\"index\":1,\"relevance_score\":0.6}]}");
            ((ObjectNode) body.path("results").get(0)).set("relevance_score", DoubleNode.valueOf(nonfinite));
            cases.add(body);
        }
        return cases.stream();
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-json", "", "<html>private-response</html>"})
    void nonJsonResponseIsInvalidResponse(String body) {
        try (var runtime = runtime(returning(200, body))) {
            assertEquals(RerankException.Reason.INVALID_RESPONSE, failure(runtime, "openai", 1000).reason());
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {300, 400, 401, 403, 404, 429, 500, 503})
    void non2xxIsProviderError(int status) {
        AtomicInteger calls = new AtomicInteger();
        try (var runtime = runtime(WebClient.builder().exchangeFunction(request -> {
            calls.incrementAndGet();
            return Mono.just(ClientResponse.create(org.springframework.http.HttpStatusCode.valueOf(status))
                    .body("private-provider-response fixture-secret").build());
        }))) {
            var error = failure(runtime, "openai", 1000);
            assertEquals(RerankException.Reason.PROVIDER_ERROR, error.reason());
            assertEquals(status, error.httpStatus());
            assertEquals(1, calls.get());
            assertNull(error.getCause());
        }
    }

    @Test
    void timeoutIsBoundedAndDoesNotRetry() {
        AtomicInteger calls = new AtomicInteger();
        try (var runtime = runtime(WebClient.builder().exchangeFunction(request -> {
            calls.incrementAndGet();
            return Mono.never();
        }))) {
            assertTimeout(Duration.ofSeconds(2), () -> {
                var error = failure(runtime, "openai", 60);
                assertEquals(RerankException.Reason.TIMEOUT, error.reason());
                assertTrue(error.latencyMs() >= 0);
                assertEquals(1, calls.get());
            });
        }
    }

    @Test
    void ollamaIsUnsupportedBeforeTransport() {
        AtomicInteger calls = new AtomicInteger();
        ModelSecretCipher cipher = mock(ModelSecretCipher.class);
        try (var runtime = new ModelRuntimeService(cipher, new ModelSettings(), WebClient.builder().exchangeFunction(request -> {
            calls.incrementAndGet();
            return Mono.never();
        }))) {
            assertEquals(RerankException.Reason.UNSUPPORTED_PROTOCOL, failure(runtime, "ollama", 500).reason());
            assertEquals(0, calls.get());
            verifyNoInteractions(cipher);
        }
    }

    @Test
    void emptyDocumentsNeverStartTransport() {
        AtomicInteger calls = new AtomicInteger();
        try (var runtime = runtime(WebClient.builder().exchangeFunction(request -> {
            calls.incrementAndGet();
            return Mono.never();
        }))) {
            assertEquals(new RerankResult(List.of(), 0), runtime.rerank(model("openai", "http://fixture.invalid"),
                    "rerank", "question", List.of(), 1));
            assertEquals(0, calls.get());
        }
    }

    @Test
    void exceptionsAndLogsContainOnlySafeDiagnostics() {
        Logger logger = (Logger) LoggerFactory.getLogger(ModelRuntimeService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            List<WebClient.Builder> builders = List.of(returning(500, "private-provider-response fixture-secret"),
                    returning(200, "private-provider-response fixture-secret"),
                    WebClient.builder().exchangeFunction(request -> Mono.never()),
                    WebClient.builder().exchangeFunction(request -> Mono.error(new IllegalStateException("private-network fixture-secret"))));
            for (var builder : builders) {
                try (var runtime = runtime(builder)) {
                    var error = failure(runtime, "openai", 60);
                    assertNull(error.getCause());
                    assertEquals(0, error.getSuppressed().length);
                    for (String privateText : List.of("fixture-secret", "private-provider", "private-network", "fixture-question",
                            "candidate-private", "Authorization", "http://", "fixture.invalid")) {
                        assertFalse(error.toString().contains(privateText));
                    }
                }
            }
            assertEquals(4, appender.list.size());
            for (ILoggingEvent event : appender.list) {
                assertTrue(event.getFormattedMessage().matches("Rerank failed: reason=[A-Z_]+, httpStatus=(null|[0-9]+), latencyMs=[0-9]+"));
                assertNull(event.getThrowableProxy());
            }
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void finiteRawScoresAreAcceptedWithoutProbabilityConversion() throws Exception {
        try (var runtime = runtime(WebClient.builder())) {
            var result = runtime.extractRerank(JSON.readTree("{\"results\":[{\"index\":0,\"relevance_score\":-2},{\"index\":1,\"relevance_score\":2.5}]}"), 2);
            assertEquals(-2, result.get(0).relevanceScore());
            assertEquals(2.5, result.get(1).relevanceScore());
            for (double bad : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
                assertThrows(IllegalArgumentException.class, () -> new RerankResult.RerankScore(0, bad));
            }
            assertThrows(IllegalArgumentException.class, () -> new RerankResult(List.of(new RerankResult.RerankScore(1, 0.5)), 1));
            assertThrows(IllegalArgumentException.class, () -> new RerankResult(List.of(new RerankResult.RerankScore(0, 0.5), new RerankResult.RerankScore(0, 1)), 1));
        }
    }

    @Test
    void connectionFailureIsProviderError() {
        try (var runtime = runtime(WebClient.builder().exchangeFunction(request -> Mono.error(new java.net.ConnectException("private"))))) {
            assertEquals(RerankException.Reason.PROVIDER_ERROR, failure(runtime, "openai", 500).reason());
        }
        ModelSecretCipher cipher = mock(ModelSecretCipher.class);
        when(cipher.decrypt(anyString(), any())).thenThrow(new IllegalStateException("private-secret-error"));
        try (var runtime = new ModelRuntimeService(cipher, new ModelSettings(), WebClient.builder())) {
            var failure = failure(runtime, "openai", 500);
            assertEquals(RerankException.Reason.PROVIDER_ERROR, failure.reason());
            assertNull(failure.getCause());
        }
    }

    private static RerankException failure(ModelRuntimeService runtime, String protocol, int timeout) {
        return assertThrows(RerankException.class, () -> runtime.rerank(model(protocol, "http://fixture.invalid/v1"),
                "rerank", "fixture-question", List.of("candidate-private"), timeout));
    }

    private static ModelRuntimeService runtime(WebClient.Builder builder) {
        ModelSecretCipher cipher = mock(ModelSecretCipher.class);
        when(cipher.decrypt(anyString(), any())).thenReturn("fixture-secret");
        return new ModelRuntimeService(cipher, new ModelSettings(), builder);
    }

    private static WebClient.Builder returning(int status, String body) {
        return WebClient.builder().exchangeFunction(request -> Mono.just(ClientResponse
                .create(org.springframework.http.HttpStatusCode.valueOf(status))
                .header("Content-Type", "application/json").body(body).build()));
    }

    private static ModelDefinition model(String protocol, String baseUrl) {
        return new ModelDefinition("bound", "bound", ModelKind.EMBEDDING, protocol, baseUrl,
                "embedding-name", "encrypted", true, true, 1024, Instant.EPOCH, Instant.EPOCH);
    }
}
