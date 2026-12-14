package lab.evm.funding.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import redis.embedded.RedisServer;
import lab.evm.funding.withdrawal.WithdrawalQueue;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WithdrawalApiTest {

    private static final EmbeddedPostgres POSTGRES = startPostgres();
    private static final RedisServer REDIS = startRedis();

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private WithdrawalQueue queue;

    @Autowired
    private ObjectMapper mapper;

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.data.redis.url", WithdrawalApiTest::redisUrl);
        registry.add("app.worker.enabled", () -> "false");
        registry.add("app.redis.queue-key", () -> "test:api:withdrawals");
    }

    @AfterAll
    static void stopServers() throws IOException {
        POSTGRES.close();
        REDIS.stop();
    }

    @Test
    void postWithoutKeyIs400AndInsertsNothing() {
        String token = address();
        HttpResult result = post(null, body("10", token, address()));

        assertEquals(400, result.status());
        assertEquals("Idempotency-Key header is required", result.body().get("error").asText());
        assertEquals(0, countByToken(token));
    }

    @Test
    void replayReturnsTheSameIdAndEnqueuesOnce() {
        String key = "key-" + UUID.randomUUID();
        String token = address();
        String json = body("1000", token, address());

        HttpResult first = post(key, json);
        HttpResult second = post(key, json);

        assertEquals(201, first.status());
        assertEquals(200, second.status());
        assertEquals(first.body().get("id"), second.body().get("id"));
        assertEquals("accepted", first.body().get("status").asText());
        assertEquals("1000", second.body().get("amount").asText());
        assertTrue(first.body().get("tx_hash").isNull());
        assertEquals(1, countByKey(key));
        assertEquals(1, queue.count(UUID.fromString(first.body().get("id").asText())));
    }

    @Test
    void sameAddressWithDifferentCaseIsTheSameBody() {
        String key = "key-" + UUID.randomUUID();
        String token = address();
        String to = address();

        HttpResult first = post(key, body("10", token, to));
        HttpResult second = post(key, body("010", "0x" + token.substring(2).toUpperCase(), "0x" + to.substring(2).toUpperCase()));

        assertEquals(201, first.status());
        assertEquals(200, second.status());
        assertEquals(first.body().get("id"), second.body().get("id"));
        assertEquals(1, countByKey(key));
    }

    @Test
    void sameKeyWithADifferentBodyIs422AndKeepsTheOriginal() {
        String key = "key-" + UUID.randomUUID();
        String token = address();
        String to = address();

        HttpResult created = post(key, body("1000", token, to));
        HttpResult conflict = post(key, body("1001", token, to));
        HttpResult shown = get("/withdrawals/" + created.body().get("id").asText());

        assertEquals(201, created.status());
        assertEquals(422, conflict.status());
        assertEquals("idempotency key already used with a different body", conflict.body().get("error").asText());
        assertEquals(200, shown.status());
        assertEquals("1000", shown.body().get("amount").asText());
        assertEquals(1, countByKey(key));
        assertEquals(1, queue.count(UUID.fromString(created.body().get("id").asText())));
    }

    @Test
    void getMissingWithdrawalIs404() {
        HttpResult result = get("/withdrawals/" + UUID.randomUUID());

        assertEquals(404, result.status());
        assertEquals("withdrawal not found", result.body().get("error").asText());
    }

    @Test
    void invalidAmountIs400AndInsertsNothing() {
        String token = address();
        HttpResult result = post("key-" + UUID.randomUUID(), body("0", token, address()));

        assertEquals(400, result.status());
        assertEquals(0, countByToken(token));
    }

    @Test
    void concurrentPostsWithTheSameKeyCreateOneRow() throws Exception {
        String key = "key-" + UUID.randomUUID();
        String json = body("50", address(), address());
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            ArrayList<Callable<HttpResult>> calls = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                calls.add(() -> post(key, json));
            }
            ArrayList<String> ids = new ArrayList<>();
            for (Future<HttpResult> future : pool.invokeAll(calls)) {
                HttpResult result = future.get();
                assertTrue(result.status() == 201 || result.status() == 200);
                ids.add(result.body().get("id").asText());
            }
            assertTrue(ids.stream().allMatch(ids.get(0)::equals));
            assertEquals(1, countByKey(key));
            assertEquals(1, queue.count(UUID.fromString(ids.get(0))));
        } finally {
            pool.shutdownNow();
        }
    }

    private HttpResult post(String key, String json) {
        return http().post()
                .uri("/withdrawals")
                .contentType(MediaType.APPLICATION_JSON)
                .headers(headers -> {
                    if (key != null) {
                        headers.set("Idempotency-Key", key);
                    }
                })
                .body(json)
                .exchange((request, response) -> read(response));
    }

    private HttpResult get(String path) {
        return http().get().uri(path).exchange((request, response) -> read(response));
    }

    private RestClient http() {
        return RestClient.builder().baseUrl("http://127.0.0.1:" + port).build();
    }

    private HttpResult read(RestClient.RequestHeadersSpec.ConvertibleClientHttpResponse response) throws IOException {
        byte[] bytes = response.getBody().readAllBytes();
        JsonNode body = bytes.length == 0 ? mapper.nullNode() : mapper.readTree(bytes);
        return new HttpResult(response.getStatusCode().value(), body);
    }

    private int countByKey(String key) {
        Integer count = jdbc.queryForObject(
                "select count(*) from withdrawals where idempotency_key = ?",
                Integer.class,
                key
        );
        return count == null ? 0 : count;
    }

    private int countByToken(String token) {
        Integer count = jdbc.queryForObject(
                "select count(*) from withdrawals where token = ?",
                Integer.class,
                token
        );
        return count == null ? 0 : count;
    }

    private static String body(String amount, String token, String to) {
        return """
                {"amount":"%s","token":"%s","to":"%s"}
                """.formatted(amount, token, to);
    }

    private static String address() {
        return "0x" + UUID.randomUUID().toString().replace("-", "") + "00000000";
    }

    private static String redisUrl() {
        return "redis://127.0.0.1:" + REDIS.ports().get(0);
    }

    private static RedisServer startRedis() {
        try {
            RedisServer server = RedisServer.newRedisServer().port(freePort()).bind("127.0.0.1").build();
            server.start();
            return server;
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    private static EmbeddedPostgres startPostgres() {
        try {
            return EmbeddedPostgres.start();
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private record HttpResult(int status, JsonNode body) {
    }
}
