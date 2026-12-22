package lab.evm.funding.withdrawal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.ServerSocket;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import lab.evm.funding.settlement.StubSettlement;
import redis.embedded.RedisServer;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest
class WithdrawalWorkerTest {

    private static final EmbeddedPostgres POSTGRES = startPostgres();
    private static final RedisServer REDIS = startRedis();

    @Autowired
    private WithdrawalService service;

    @Autowired
    private WithdrawalStore store;

    @Autowired
    private WithdrawalQueue queue;

    @DynamicPropertySource
    static void infrastructure(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> POSTGRES.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.data.redis.url", WithdrawalWorkerTest::redisUrl);
        registry.add("app.worker.enabled", () -> "false");
        registry.add("app.redis.queue-key", () -> "test:worker:withdrawals");
    }

    @AfterAll
    static void stopServers() throws IOException {
        POSTGRES.close();
        REDIS.stop();
    }

    @Test
    void postThenWorkerSettlesOnce() {
        StubSettlement rail = StubSettlement.confirm();
        WithdrawalWorker worker = new WithdrawalWorker(store, queue, rail, 3);
        Withdrawal created = accept();
        WithdrawalJob job = queue.poll().orElseThrow();

        worker.handle(job);
        worker.handle(job);

        Withdrawal stored = store.findById(created.id()).orElseThrow();
        assertEquals(WithdrawalStatus.SETTLED, stored.status());
        assertEquals("stub:" + created.id(), stored.txHash());
        assertEquals(1, rail.calls());
        assertTrue(queue.poll().isEmpty());
    }

    @Test
    void concurrentJobsSettleOnce() throws Exception {
        StubSettlement rail = StubSettlement.confirm();
        WithdrawalWorker worker = new WithdrawalWorker(store, queue, rail, 3);
        Withdrawal created = accept();
        WithdrawalJob job = queue.poll().orElseThrow();

        try (var pool = Executors.newFixedThreadPool(8)) {
            ArrayList<Future<?>> tasks = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                tasks.add(pool.submit(() -> worker.handle(job)));
            }
            for (Future<?> task : tasks) {
                task.get();
            }
        }

        Withdrawal stored = store.findById(created.id()).orElseThrow();
        assertEquals(WithdrawalStatus.SETTLED, stored.status());
        assertEquals("stub:" + created.id(), stored.txHash());
        assertEquals(1, rail.calls());
    }

    @Test
    void definitiveFailureDoesNotRetry() {
        StubSettlement rail = StubSettlement.definitiveFailure();
        WithdrawalWorker worker = new WithdrawalWorker(store, queue, rail, 3);
        Withdrawal created = accept();
        WithdrawalJob job = queue.poll().orElseThrow();

        worker.handle(job);
        worker.handle(job);

        Withdrawal stored = store.findById(created.id()).orElseThrow();
        assertEquals(WithdrawalStatus.FAILED, stored.status());
        assertNull(stored.txHash());
        assertEquals(1, rail.calls());
        assertTrue(queue.poll().isEmpty());
    }

    @Test
    void pendingTransactionStaysOffThePublicHashUntilSettled() {
        Withdrawal created = accept();
        queue.poll().orElseThrow();
        store.claimAttempt(created.id(), 1);

        assertTrue(store.savePendingTransaction(created.id(), 1, "0xabc", "0xsigned", 7));

        Withdrawal pending = store.findById(created.id()).orElseThrow();
        assertEquals("0xabc", pending.pendingTxHash());
        assertEquals("0xsigned", pending.signedTx());
        assertEquals(7L, pending.pendingNonce());
        assertNull(pending.txHash());

        assertTrue(store.markSettled(created.id(), 1, "0xabc"));
        Withdrawal settled = store.findById(created.id()).orElseThrow();
        assertEquals("0xabc", settled.txHash());
        assertNull(settled.pendingTxHash());
        assertNull(settled.signedTx());
    }

    @Test
    void transientFailureStopsAtThreeAttempts() {
        StubSettlement rail = StubSettlement.transientFailure();
        WithdrawalWorker worker = new WithdrawalWorker(store, queue, rail, 3);
        Withdrawal created = accept();

        for (int i = 0; i < 3; i++) {
            WithdrawalJob job = queue.poll().orElseThrow();
            worker.handle(job);
        }

        Withdrawal stored = store.findById(created.id()).orElseThrow();
        assertEquals(WithdrawalStatus.FAILED, stored.status());
        assertNull(stored.txHash());
        assertEquals(3, rail.calls());
        assertEquals(3, stored.attempts());
        assertTrue(queue.poll().isEmpty());
    }

    private Withdrawal accept() {
        AcceptResult result = service.accept(
                "key-" + UUID.randomUUID(),
                WithdrawalRequest.parse("1000", address(), address())
        );
        assertTrue(result instanceof AcceptResult.Created);
        return result.withdrawal();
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
}
