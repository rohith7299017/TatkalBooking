package com.tatkal.inventory.waitingroom.redis;

import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

import java.util.*;
import java.util.concurrent.TimeUnit;

/**
 * Encapsulates all wr:* Redis keys and atomic Lua scripts for the waiting room.
 */
@Repository
public class WaitingRoomRedisRepository {

    public record JoinScriptResult(String state, long value, long queueLength, String token, boolean newlyJoined) {
    }

    public record AdmittedEntry(String token, long ttlSeconds) {
    }

    private static final String PREFIX = "wr:";

    private final StringRedisTemplate redisTemplate;
    private final DefaultRedisScript<List> joinScript;
    private final DefaultRedisScript<Long> admitScript;

    public WaitingRoomRedisRepository(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;

        this.joinScript = new DefaultRedisScript<>();
        this.joinScript.setLocation(new ClassPathResource("redis/join.lua"));
        this.joinScript.setResultType(List.class);

        this.admitScript = new DefaultRedisScript<>();
        this.admitScript.setLocation(new ClassPathResource("redis/admit.lua"));
        this.admitScript.setResultType(Long.class);
    }

    public static String seqKey(Long trainRunId, String classCode) {
        return PREFIX + "seq:" + trainRunId + ":" + classCode;
    }

    public static String queueKey(Long trainRunId, String classCode) {
        return PREFIX + "queue:" + trainRunId + ":" + classCode;
    }

    public static String admittedPrefix(Long trainRunId, String classCode) {
        return PREFIX + "admitted:" + trainRunId + ":" + classCode + ":";
    }

    public static String admittedKey(Long trainRunId, String classCode, String userId) {
        return admittedPrefix(trainRunId, classCode) + userId;
    }

    @SuppressWarnings("unchecked")
    public JoinScriptResult executeJoin(Long trainRunId, String classCode, String userId) {
        List<String> keys = List.of(
                seqKey(trainRunId, classCode),
                queueKey(trainRunId, classCode),
                admittedKey(trainRunId, classCode, userId));
        List<Object> result = redisTemplate.execute(joinScript, keys, userId);
        if (result == null || result.isEmpty()) {
            throw new IllegalStateException("join.lua returned empty result");
        }
        String state = String.valueOf(result.get(0));
        if ("ADMITTED".equals(state)) {
            String token = String.valueOf(result.get(1));
            long ttl = Long.parseLong(String.valueOf(result.get(2)));
            return new JoinScriptResult("ADMITTED", ttl, 0L, token, false);
        }
        long position = Long.parseLong(String.valueOf(result.get(1)));
        long queueLength = Long.parseLong(String.valueOf(result.get(2)));
        boolean isNew = result.size() > 3 && "1".equals(String.valueOf(result.get(3)));
        return new JoinScriptResult("WAITING", position, queueLength, null, isNew);
    }

    public int executeAdmitBatch(Long trainRunId, String classCode, long ttlSeconds, List<Map.Entry<String, String>> userTokens) {
        if (userTokens.isEmpty()) {
            return 0;
        }
        List<String> args = new ArrayList<>(2 + userTokens.size() * 2);
        args.add(admittedPrefix(trainRunId, classCode));
        args.add(String.valueOf(ttlSeconds));
        for (Map.Entry<String, String> entry : userTokens) {
            args.add(entry.getKey());
            args.add(entry.getValue());
        }
        Long admitted = redisTemplate.execute(
                admitScript,
                List.of(queueKey(trainRunId, classCode)),
                args.toArray());
        return admitted == null ? 0 : admitted.intValue();
    }

    public List<String> peekFront(Long trainRunId, String classCode, int count) {
        if (count <= 0) {
            return List.of();
        }
        Set<String> members = redisTemplate.opsForZSet().range(queueKey(trainRunId, classCode), 0, count - 1L);
        return members == null ? List.of() : new ArrayList<>(members);
    }

    public Optional<AdmittedEntry> getAdmitted(Long trainRunId, String classCode, String userId) {
        String key = admittedKey(trainRunId, classCode, userId);
        String token = redisTemplate.opsForValue().get(key);
        if (token == null) {
            return Optional.empty();
        }
        Long ttl = redisTemplate.getExpire(key, TimeUnit.SECONDS);
        return Optional.of(new AdmittedEntry(token, ttl == null || ttl < 0 ? 0L : ttl));
    }

    public OptionalLong getPositionOneBased(Long trainRunId, String classCode, String userId) {
        Long rank = redisTemplate.opsForZSet().rank(queueKey(trainRunId, classCode), userId);
        return rank == null ? OptionalLong.empty() : OptionalLong.of(rank + 1L);
    }

    public long getQueueLength(Long trainRunId, String classCode) {
        Long size = redisTemplate.opsForZSet().zCard(queueKey(trainRunId, classCode));
        return size == null ? 0L : size;
    }

    public void removeFromQueue(Long trainRunId, String classCode, String userId) {
        redisTemplate.opsForZSet().remove(queueKey(trainRunId, classCode), userId);
    }

    public long countAdmitted(Long trainRunId, String classCode) {
        return countByPattern(admittedPrefix(trainRunId, classCode) + "*");
    }

    public void clearAllKeys() {
        Set<String> keysToDelete = scanKeys(PREFIX + "*");
        if (!keysToDelete.isEmpty()) {
            redisTemplate.delete(keysToDelete);
        }
    }

    private long countByPattern(String pattern) {
        long count = 0;
        ScanOptions options = ScanOptions.scanOptions().match(pattern).count(500).build();
        try (Cursor<String> cursor = redisTemplate.scan(options)) {
            while (cursor.hasNext()) {
                cursor.next();
                count++;
            }
        }
        return count;
    }

    private Set<String> scanKeys(String pattern) {
        Set<String> keys = new HashSet<>();
        ScanOptions options = ScanOptions.scanOptions().match(pattern).count(500).build();
        try (Cursor<String> cursor = redisTemplate.scan(options)) {
            while (cursor.hasNext()) {
                keys.add(cursor.next());
            }
        }
        return keys;
    }
}
