package lab.evm.funding.queue;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import lab.evm.funding.withdrawal.WithdrawalJob;
import lab.evm.funding.withdrawal.WithdrawalQueue;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

@Component
public class RedisWithdrawalQueue implements WithdrawalQueue {

    private final StringRedisTemplate redis;
    private final String key;

    public RedisWithdrawalQueue(
            StringRedisTemplate redis,
            @Value("${app.redis.queue-key}") String key
    ) {
        this.redis = redis;
        this.key = key;
    }

    @Override
    public void enqueue(WithdrawalJob job) {
        redis.opsForList().rightPush(key, job.encode());
    }

    @Override
    public Optional<WithdrawalJob> poll() {
        return decode(redis.opsForList().leftPop(key));
    }

    @Override
    public Optional<WithdrawalJob> take(Duration timeout) {
        return decode(redis.opsForList().leftPop(key, timeout));
    }

    @Override
    public long count(UUID withdrawalId) {
        List<String> payloads = redis.opsForList().range(key, 0, -1);
        if (payloads == null) {
            return 0;
        }
        String prefix = withdrawalId + ":";
        return payloads.stream().filter(payload -> payload.startsWith(prefix)).count();
    }

    private static Optional<WithdrawalJob> decode(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        return Optional.of(WithdrawalJob.decode(raw));
    }
}
