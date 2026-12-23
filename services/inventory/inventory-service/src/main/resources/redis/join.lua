-- Atomic waiting room join script (Section 11).
-- KEYS[1] = wr:seq:{run}:{class}
-- KEYS[2] = wr:queue:{run}:{class}
-- KEYS[3] = wr:admitted:{run}:{class}:{userId}
-- ARGV[1] = userId

local admittedToken = redis.call('GET', KEYS[3])
if admittedToken then
    local ttl = redis.call('TTL', KEYS[3])
    return {'ADMITTED', admittedToken, tostring(ttl)}
end

local existingScore = redis.call('ZSCORE', KEYS[2], ARGV[1])
local isNew = 0
if not existingScore then
    local seq = redis.call('INCR', KEYS[1])
    local added = redis.call('ZADD', KEYS[2], 'NX', seq, ARGV[1])
    if added == 1 then
        isNew = 1
    end
end

local rank = redis.call('ZRANK', KEYS[2], ARGV[1])
local queueLen = redis.call('ZCARD', KEYS[2])
return {'WAITING', tostring((rank or 0) + 1), tostring(queueLen), tostring(isNew)}
