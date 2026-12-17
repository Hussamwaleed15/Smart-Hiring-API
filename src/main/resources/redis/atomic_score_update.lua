local job_key = KEYS[1]
local rank_key = KEYS[2]
local exact_rank_key = KEYS[3]
local ko_key = KEYS[4]
local exact_ko_key = KEYS[5]
local app_key = KEYS[6]
local hist_key = KEYS[7]
local skills_key = KEYS[8]
local top_key = KEYS[9]
local changes_key = KEYS[10]
local jobs_ids_key = KEYS[11]

local job_id = ARGV[1]
local app_id = ARGV[2]
local candidate_name = ARGV[3]
local score_str = ARGV[4]
local composite_score = tonumber(ARGV[5])
local new_rank_member = ARGV[6]
local applied_at = ARGV[7]
local incoming_decision = ARGV[8]
local new_version = tonumber(ARGV[9])
local new_knocked_out = ARGV[10]
local skills_json = ARGV[11]
local breakdown_json = ARGV[12]
local matched_json = ARGV[13]
local missing_json = ARGV[14]
local new_bucket = ARGV[15]
local new_skills_csv = ARGV[16]
local scored_at = ARGV[17]
local pub_channel = ARGV[18]
local default_top_n = tonumber(ARGV[19]) or 10
local max_changes_cap = tonumber(ARGV[20]) or 10000

local cur_seq = tonumber(redis.call('HGET', job_key, 'change_seq')) or 0
local job_version = tonumber(redis.call('HGET', job_key, 'version'))
if job_version and new_version < job_version then
    return {'IGNORED_STALE_VERSION', cur_seq, 0, '', ''}
end

local prev_version = tonumber(redis.call('HGET', app_key, 'scored_version'))
local is_rescore = false
if prev_version then
    if new_version < prev_version then
        return {'IGNORED_STALE_VERSION', cur_seq, 0, '', ''}
    end
    if new_version == prev_version then
        return {'IGNORED_DUPLICATE', cur_seq, 0, '', ''}
    end
    is_rescore = true
end

local prev_rank_member = redis.call('HGET', app_key, 'rank_member')
local prev_knocked_out = redis.call('HGET', app_key, 'knocked_out')
local prev_bucket = redis.call('HGET', app_key, 'hist_bucket')
local prev_skills_csv = redis.call('HGET', app_key, 'skills_csv')
local prev_decision = redis.call('HGET', app_key, 'decision')

local effective_decision = incoming_decision
if is_rescore and prev_decision and prev_decision ~= false and prev_decision ~= '' then
    effective_decision = prev_decision
end

if prev_rank_member and prev_rank_member ~= false and prev_rank_member ~= '' and prev_rank_member ~= new_rank_member then
    redis.call('ZREM', exact_rank_key, prev_rank_member)
    redis.call('ZREM', exact_ko_key, prev_rank_member)
end

if new_knocked_out == 'true' then
    redis.call('ZREM', rank_key, app_id)
    redis.call('ZREM', exact_rank_key, new_rank_member)
    redis.call('ZADD', ko_key, composite_score, app_id)
    redis.call('ZADD', exact_ko_key, 0, new_rank_member)
else
    redis.call('ZREM', ko_key, app_id)
    redis.call('ZREM', exact_ko_key, new_rank_member)
    redis.call('ZADD', rank_key, composite_score, app_id)
    redis.call('ZADD', exact_rank_key, 0, new_rank_member)
end

redis.call(
    'HSET', app_key,
    'application_id', app_id,
    'job_id', job_id,
    'candidate_name', candidate_name,
    'score', score_str,
    'applied_at', applied_at,
    'decision', effective_decision,
    'scored_version', tostring(new_version),
    'knocked_out', new_knocked_out,
    'skills', skills_json,
    'skills_csv', new_skills_csv,
    'breakdown', breakdown_json,
    'matched_skills', matched_json,
    'missing_skills', missing_json,
    'rank_member', new_rank_member,
    'hist_bucket', new_bucket,
    'processing_status', 'SCORED',
    'scored_at', scored_at
)

local prev_bucket_out = ''
if not is_rescore then
    redis.call('HINCRBY', hist_key, new_bucket, 1)
else
    if prev_bucket and prev_bucket ~= false and prev_bucket ~= '' then
        prev_bucket_out = prev_bucket
    end
    if prev_bucket_out ~= new_bucket then
        if prev_bucket_out ~= '' then
            local decremented = redis.call('HINCRBY', hist_key, prev_bucket_out, -1)
            if decremented < 0 then
                redis.call('HSET', hist_key, prev_bucket_out, '0')
            end
        end
        redis.call('HINCRBY', hist_key, new_bucket, 1)
    end
end

local function adjust_skills(csv, delta)
    if not csv or csv == false or csv == '' then
        return
    end
    for skill in string.gmatch(csv, '[^,]+') do
        if skill ~= '' then
            local updated = redis.call('HINCRBY', skills_key, skill, delta)
            if updated < 0 then
                redis.call('HSET', skills_key, skill, '0')
            end
        end
    end
end

if not is_rescore then
    adjust_skills(new_skills_csv, 1)
elseif (prev_skills_csv or '') ~= new_skills_csv then
    adjust_skills(prev_skills_csv, -1)
    adjust_skills(new_skills_csv, 1)
end

redis.call('SADD', jobs_ids_key, job_id)
if not is_rescore then
    redis.call('HINCRBY', job_key, 'scored', 1)
    if new_knocked_out == 'true' then
        redis.call('HINCRBY', job_key, 'knocked_out', 1)
    end
    local queued_val = tonumber(redis.call('HGET', job_key, 'queued'))
    if queued_val and queued_val > 0 then
        redis.call('HINCRBY', job_key, 'queued', -1)
    end
else
    local was_ko = (prev_knocked_out == 'true')
    local now_ko = (new_knocked_out == 'true')
    if (not was_ko) and now_ko then
        redis.call('HINCRBY', job_key, 'knocked_out', 1)
    elseif was_ko and (not now_ko) then
        local dec_ko = redis.call('HINCRBY', job_key, 'knocked_out', -1)
        if dec_ko < 0 then
            redis.call('HSET', job_key, 'knocked_out', '0')
        end
    end
end

local top_n = tonumber(redis.call('HGET', job_key, 'top_n')) or default_top_n
if top_n < 1 then
    top_n = 1
end
local blind_review = (redis.call('HGET', job_key, 'blind_review') == 'true')
local top_members = redis.call('ZRANGE', exact_rank_key, 0, top_n - 1)
local top_parts = {}
for idx, member in ipairs(top_members) do
    local member_app_id = string.sub(member, 29)
    local member_app_key = 'app:' .. member_app_id
    local member_name = redis.call('HGET', member_app_key, 'candidate_name') or ''
    local member_score = redis.call('HGET', member_app_key, 'score') or '0.00'
    local display_name = member_name
    if blind_review then
        display_name = 'Candidate ' .. member_app_id
    end
    local score_num = tonumber(member_score) or 0
    local entry_json = '{"rank":' .. tostring(idx)
        .. ',"application_id":' .. cjson.encode(member_app_id)
        .. ',"name":' .. cjson.encode(display_name)
        .. ',"score":' .. tostring(score_num) .. '}'
    table.insert(top_parts, entry_json)
end

local new_top_json = '[' .. table.concat(top_parts, ',') .. ']'
local prev_top_json = redis.call('GET', top_key)
local top_changed = 0
local result_seq = cur_seq

-- Contract: exactly one APPLICATION_SCORED per scored application per job version (never coalesced).
local scored_rank_json = 'null'
if new_knocked_out ~= 'true' then
    local zero_based = redis.call('ZRANK', exact_rank_key, new_rank_member)
    if zero_based then
        scored_rank_json = tostring(zero_based + 1)
    end
end
result_seq = redis.call('HINCRBY', job_key, 'change_seq', 1)
local scored_event_json = '{"seq":' .. tostring(result_seq)
    .. ',"type":"APPLICATION_SCORED","ts":' .. cjson.encode(scored_at)
    .. ',"application_id":' .. cjson.encode(app_id)
    .. ',"score":' .. tostring(tonumber(score_str) or 0)
    .. ',"rank":' .. scored_rank_json
    .. ',"knocked_out":' .. ((new_knocked_out == 'true') and 'true' or 'false') .. '}'
redis.call('RPUSH', changes_key, scored_event_json)
redis.call('LTRIM', changes_key, -max_changes_cap, -1)
redis.call('PUBLISH', pub_channel, scored_event_json)

if prev_top_json ~= new_top_json then
    redis.call('SET', top_key, new_top_json)
    result_seq = redis.call('HINCRBY', job_key, 'change_seq', 1)
    local event_json = '{"seq":' .. tostring(result_seq)
        .. ',"type":"TOP_CHANGED","ts":' .. cjson.encode(scored_at)
        .. ',"top":' .. new_top_json .. '}'
    redis.call('RPUSH', changes_key, event_json)
    redis.call('LTRIM', changes_key, -max_changes_cap, -1)
    redis.call('PUBLISH', pub_channel, event_json)
    top_changed = 1
end

local status = is_rescore and 'APPLIED_RESCORE' or 'APPLIED_NEW'
return {status, result_seq, top_changed, new_bucket, prev_bucket_out}
