package lab.evm.funding.queue;

import java.time.Duration;

import lab.evm.funding.withdrawal.WithdrawalQueue;
import lab.evm.funding.withdrawal.WithdrawalWorker;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;

@Component
@ConditionalOnProperty(name = "app.worker.enabled", havingValue = "true", matchIfMissing = true)
public class WithdrawalWorkerRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(WithdrawalWorkerRunner.class);

    private final WithdrawalQueue queue;
    private final WithdrawalWorker worker;
    private volatile boolean running = true;
    private Thread thread;

    public WithdrawalWorkerRunner(WithdrawalQueue queue, WithdrawalWorker worker) {
        this.queue = queue;
        this.worker = worker;
    }

    @Override
    public void run(ApplicationArguments args) {
        thread = new Thread(this::loop, "withdrawal-worker");
        thread.setDaemon(true);
        thread.start();
    }

    @PreDestroy
    public void stop() {
        running = false;
        if (thread != null) {
            thread.interrupt();
        }
    }

    private void loop() {
        while (running && !Thread.currentThread().isInterrupted()) {
            try {
                queue.take(Duration.ofSeconds(5)).ifPresent(worker::handle);
            } catch (RuntimeException exception) {
                log.error("withdrawal queue read failed", exception);
                sleep();
            }
        }
    }

    private void sleep() {
        try {
            Thread.sleep(1000);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}
