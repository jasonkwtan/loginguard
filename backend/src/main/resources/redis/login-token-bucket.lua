local state, expiry = KEYS[1], KEYS[2]
local account = ARGV[1]
local attempts_per_window, window_millis, max_keys = tonumber(ARGV[2]), tonumber(ARGV[3]), tonumber(ARGV[4])
-- Integer credits retain fractional tokens. Java caps capacity at 2^52 so
-- absolute deadlines also fit the exact integer range (through 2^53).
local credits_per_token = window_millis
local refill_credits_per_millis = attempts_per_window
local capacity_credits = attempts_per_window * credits_per_token

local time = redis.call('TIME')
local now = tonumber(time[1]) * 1000 + math.floor(tonumber(time[2]) / 1000)
local stored = redis.call('HGET', state, account)
local credits, charged_at = capacity_credits, now

if stored then
    local balance, timestamp = stored:match('^(%d+):(%d+)$')
    credits, charged_at = tonumber(balance), tonumber(timestamp)
    local elapsed = math.min(window_millis, math.max(0, now - charged_at))
    charged_at = math.max(now, charged_at)
    credits = credits + math.min(capacity_credits - credits, elapsed * refill_credits_per_millis)
    if credits < credits_per_token then
        return charged_at - now + math.ceil((credits_per_token - credits) / refill_credits_per_millis)
    end
elseif redis.call('HLEN', state) >= max_keys then
    -- Reclaim one fully refilled bucket only when a new email needs its slot.
    local oldest = redis.call('ZRANGE', expiry, 0, 0, 'WITHSCORES')
    if not oldest[1] then
        return redis.error_reply('Missing login token bucket expiry index')
    end
    local wait = tonumber(oldest[2]) - now
    if wait > 0 then
        return wait
    end
    redis.call('HDEL', state, oldest[1])
    redis.call('ZREM', expiry, oldest[1])
end

credits = credits - credits_per_token
local full_at = charged_at + math.ceil((capacity_credits - credits) / refill_credits_per_millis)
redis.call('HSET', state, account, string.format('%.0f:%.0f', credits, charged_at))
redis.call('ZADD', expiry, full_at, account)
-- After a clock rollback, another account can still have a later deadline.
local idle_until = math.max(charged_at + window_millis,
    redis.call('PEXPIRETIME', state), redis.call('PEXPIRETIME', expiry))
redis.call('PEXPIREAT', state, idle_until)
redis.call('PEXPIREAT', expiry, idle_until)
return 0
