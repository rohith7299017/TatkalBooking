-- Atomic waiting room batch admission script (Section 11).
-- Ensures no user can be removed from the queue without receiving their admission token.
-- KEYS[1] = wr:queue:{run}:{class}
-- ARGV[1] = admitted key prefix (e.g. wr:admitted:10:3A:)
-- ARGV[2] = token TTL in seconds
-- ARGV[3..] = alternating userId, token pairs

local queueKey = KEYS[1]
local admittedPrefix = ARGV[1]
local ttlSeconds = tonumber(ARGV[2])
local admitted = 0

local i = 3
while i <= #ARGV do
    local userId = ARGV[i]
    local token = ARGV[i + 1]
    if userId and token then
        local removed = redis.call('ZREM', queueKey, userId)
        if removed == 1 then
            redis.call('SET', admittedPrefix .. userId, token, 'EX', ttlSeconds)
            admitted = admitted + 1
        end
    end
    i = i + 2
end

return admitted
