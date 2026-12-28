# API protection exercise

Deliver the local limiter as part of the Sessions + Rate limiting starter. The application team selects a route and a policy, adopts the default implementation, and runs the same checks in its own application. Finish the local checks before the AWS perimeter exercise. See the [roadmap](ROADMAP.md) for delivery milestones.

| Layer | Question | Evidence |
| --- | --- | --- |
| Single process | How should this endpoint behave at its limit? | A deterministic policy test and an HTTP test for 429, Retry-After and recovery. |
| Shared application state | Do two replicas enforce one configured allowance? | The same contract against two local app instances and Redis, plus a dependency-failure test. |
| Starter ZIP delivery | Can the edge serve cached ZIPs quickly and throttle excessive requests? | Cache-hit and cache-miss timings, a CloudFront WAF staging check, and a denied anonymous S3 read. |
| AWS application perimeter | Can the team observe and change a coarse HTTP traffic control independently of the app? | Terraform plan, regional WAF web ACL associated with the ALB, CloudWatch rule metrics and a staging rollback record. |
| Network and transport protection | Which DDoS risks does AWS mitigate, and which risks still need application design? | Architecture diagram and tabletop response record showing what was verified in configuration, what was observed in staging and what follows from AWS documentation. |

## 1. Define and test the local policy

Pick one sensitive route, initially local session login. Record the action counted, key, configurable threshold, window, expiry, response and owner. Evaluate per-account and source-IP rules separately using synthetic users. Account keys can inconvenience a targeted user and IP keys can group unrelated users behind one office address. Keep cooldowns bounded. Protect identifiers in logs and bound the number of counters and their lifetime.

With small test limits, verify that two independent keys each receive their allowance, concurrent calls cannot over-admit, and a rejected caller can try again after the advertised delay. For the default token bucket, verify that attempts become available one at a time as tokens refill. [HTTP 429 semantics](https://www.rfc-editor.org/rfc/rfc6585#section-4)

### Single-process login policy

| Setting | Default and behavior |
| --- | --- |
| Action | Each CSRF-valid `POST /api/login` that is admitted counts before credential verification, regardless of its eventual result. |
| Key | The trimmed, case-sensitive submitted email used by Spring login. Unknown emails follow the same rule as existing accounts. Blank or oversized values share one key. |
| Algorithm | `loginguard.login-rate-limit.algorithm` defaults to `token-bucket`. Set `LOGINGUARD_LOGIN_RATE_LIMIT_ALGORITHM=fixed-window` for an epoch-aligned reset. |
| Allowance | `loginguard.login-rate-limit.attempts` defaults to 5 per key. This is the burst capacity for a token bucket or the quota for a fixed window. |
| Period | `loginguard.login-rate-limit.window` defaults to 60 seconds. A token bucket refills its full capacity over that period, so the default restores one token every 12 seconds. A fixed window restores the full quota at each boundary. |
| Capacity | `loginguard.login-rate-limit.max-keys` defaults to 10,000 tracked keys per process. A new key can take a slot once a tracked bucket is full again or the fixed window resets. Tracked keys keep their remaining allowances. |
| Response | Empty HTTP 429 with `Retry-After` set to the earliest retry time in seconds, rounded up. Rejected attempts leave the allowance unchanged. |
| Ownership | The deploying app team owns the algorithm, allowance, period and key capacity. In-memory state resets at restart. Application logging omits the key and credentials. |

An account key groups attempts for a submitted email even when the source address changes. Other accounts behind the same proxy keep independent allowances. Repeated attempts can temporarily exhaust a targeted account's allowance. A source-IP key would also group attempts across different emails from that source, but a shared proxy or NAT would group unrelated users. A source-IP policy needs trusted client-address forwarding when deployed behind a proxy. This first implementation uses the account key. [OWASP login throttling](https://cheatsheetseries.owasp.org/cheatsheets/Authentication_Cheat_Sheet.html#login-throttling)

With a five-attempt allowance, the fixed window can admit five attempts just before a boundary and five more just after it. The default token bucket admits the initial burst and refills gradually. A token bucket can admit more than five attempts in a rolling minute when it starts full. AWS API Gateway also uses token buckets to set a sustained rate and a burst allowance. [AWS API Gateway throttling](https://docs.aws.amazon.com/apigateway/latest/developerguide/http-api-throttling.html)

If the clock moves backward, an active fixed window keeps its original end time. The memory store advances only to a later window. Redis uses the remaining lifetime of the existing hash. A rejection can therefore advertise more than one period. Neither store can recover state already discarded after a forward jump.

### Integer token accounting

For A attempts over W milliseconds, each token costs W credits and each millisecond restores A credits. A bucket holds A × W credits. Elapsed time is capped at W and the addition is capped at the missing balance, so neither the refill product nor the resulting balance exceeds capacity. Divide missing credits by A and round up to get the wait in milliseconds.

Redis Lua uses binary64 numbers, which represent every integer through 2^53. The conservative 2^52 capacity limit also bounds W. Adding up to W to an epoch timestamp of at most 2^52 ms keeps the full-bucket score and idle expiry within 2^53. Allowing 2^53 credits with A = 1 could lose a millisecond when adding an odd timestamp. Java checks by division before multiplying and uses the same bound for both stores.

## 2. Repeat across two local instances

Set `LOGINGUARD_LOGIN_RATE_LIMIT_STORE=redis` on every replica. Use the same Redis endpoint, database, algorithm, attempts, period and maximum key count. Set `LOGINGUARD_LOGIN_RATE_LIMIT_REDIS_KEY_SECRET` to the same randomly generated secret of at least 32 bytes on each replica. It derives the account fields stored in Redis. Configure the connection with `SPRING_DATA_REDIS_HOST` and `SPRING_DATA_REDIS_PORT`, or `SPRING_DATA_REDIS_URL` for an authenticated or TLS connection. Use a dedicated Redis database or instance for each deployment. Apply policy or secret changes together across replicas to keep a single allowance.

Redis server time governs both policies. The token-bucket Lua script refills and charges the bucket atomically. A sorted set tracks when buckets are full again so a new email can reclaim the earliest available slot. Both Redis keys expire after idle time. After a backward clock adjustment, the shared expiry still covers the latest full-refill deadline. In fixed-window mode, one hash expires at the next window boundary. The maximum key count is shared across replicas. The hash fields use a keyed digest of the normalized email. Use a Redis instance with a no-eviction policy so memory pressure does not silently reset the allowance.

Login fails closed with HTTP 503 when Redis is unavailable. The Redis connection and command timeouts default to 500 ms each. The aggregate health check and existing sessions continue to use their independent dependencies, and sessions remain in PostgreSQL. During evaluation, monitor sustained login 503s and Redis connection errors or timeouts. A Redis restart that loses limiter state restores service with a fresh allowance.

Run the two-instance experiment from the repository root with Docker running. The check creates disposable Redis and PostgreSQL containers on dynamically assigned loopback ports, starts two LoginGuard JVMs for each store, and removes the containers when finished.

```bash
mise exec -- ./backend/mvnw -f backend/pom.xml -DskipTests package
mise exec -- python backend/checks/shared-login-limit.py backend/target/loginguard-0.0.1-SNAPSHOT.jar
```

The fixture sends eight attempts for one synthetic account with a burst of three and a refill period of 12 seconds. Pass `--algorithm fixed-window` after the jar path to check the alternate policy. Both runs check the shared allowance, capacity, expiry, recovery after `Retry-After`, and login behavior during a Redis restart.

The outage check signs in once on each replica before stopping Redis. It reads each session on both replicas, checks both health endpoints and expects 503 from both login endpoints. Both JVMs must accept a fresh login after Redis restarts. The check simulates rollback without changing the host clock. For fixed windows it shifts the hash deadline forward. For token buckets it gives an exhausted bucket a future charge time and verifies that admitting another account preserves both shared key deadlines.

### Capacity and scaling limits

The two-replica check demonstrates quota sharing and rejection of a new key when all slots are occupied. At capacity, a stream of distinct emails can deny service to new accounts. Fixed windows release slots at the boundary. Token buckets reclaim only fully refilled entries. Redis eviction or loss of state can instead grant a fresh allowance prematurely.

These checks do not measure throughput. Each in-memory limiter serializes all keys on one monitor, so unrelated requests can contend. Redis executes each Lua decision atomically on one shard. The fixed hash and the co-located token-bucket keys each concentrate their policy's traffic on one shard, which could become hot as replicas are added. Bounding the number of tracked keys limits state growth but establishes no latency or throughput guarantee.

## 3. Add AWS perimeter controls

Use Terraform to associate a regional AWS WAF web ACL with the HTTPS ALB. Restrict app ingress to the load balancer. Scope a rate-based rule to the intended method and route, specify the aggregation key and evaluation window, and enable visibility with appropriate redaction. WAF estimates rates and can take time to apply or release a limit. Use the app's verified policy for account-specific decisions. [AWS WAF rate-based rule behavior](https://docs.aws.amazon.com/waf/latest/developerguide/waf-rule-statement-type-rate-based-caveats.html)

Start in Count mode in staging. Check legitimate login, an unrelated route and the app's own 429 behavior. To verify ACL coverage and Count/Block wiring with a few requests, use a temporary exact-match test rule for a harmless staging marker, observe the metric, briefly switch that test rule to Block, then restore/remove it. Record the actual WAF response and whether the request reached the app. This smoke test proves rule action and routing. Review the real rate rule's scope and metrics separately and label threshold behavior unmeasured unless observed. Tune before enforcing. A rule rollback returns it to Count and verifies normal traffic. [AWS testing and tuning guidance](https://docs.aws.amazon.com/waf/latest/developerguide/web-acl-testing.html)

## 4. Verify starter download performance and protection

Measure the [download release criteria](ROADMAP.md#non-functional-requirements) using a representative versioned ZIP. Use a cache key that includes the artifact version and omits request attributes that do not change the ZIP. Confirm that repeated requests can hit the cache and that an anonymous direct S3 request is denied. [CloudFront S3 origin access control](https://docs.aws.amazon.com/AmazonCloudFront/latest/DeveloperGuide/private-content-restricting-access-to-s3.html)

Scope a CloudFront WAF rate rule to ZIP downloads. Start in Count mode and check the effect on legitimate clients that share an IP. Use a low-volume block smoke test to confirm that the Web ACL covers a cached ZIP. Before release, exercise the rate rule itself in controlled staging with a bounded test threshold. Record when it starts throttling, whether an ordinary download succeeds during the test, and when the throttled client can download again. Record the test configuration and verify rollback to Count. Track cache hit rate, bytes served and requests blocked. Exercise the custom generator's rate and concurrency limits and confirm default ZIPs remain available. [AWS WAF rule scope](https://docs.aws.amazon.com/waf/latest/developerguide/waf-rule-scope-down-statements.html) · [Rate rule behavior](https://docs.aws.amazon.com/waf/latest/developerguide/waf-rule-statement-type-rate-based-caveats.html)

## 5. Practice DDoS readiness and handover

Shield Standard provides automatic baseline protection for common network- and transport-layer DDoS attacks. WAF handles HTTP request patterns, application limits control actions by account or scope, and capacity planning covers dependencies such as the database. Compare Shield Advanced as a design and cost study only. Keep high-volume traffic out of cloud exercises. Use a tabletop incident and routine low-volume staging requests for evidence. [AWS Shield Standard overview](https://docs.aws.amazon.com/waf/latest/developerguide/ddos-standard-summary.html)

In the tabletop, a dashboard reports elevated requests and login latency. Have the operator compare WAF counted/blocked requests, ALB target errors and latency, application 429/503 rates, Redis health and database connections. Identify where traffic first changes, who can tune the rule, how legitimate clients recover, when to roll back and how to escalate. Save a redacted metric snapshot, the decision and the recovery check. Document budget alerts, log retention and how to remove lab resources. Present this as readiness evidence and explicitly label any untested capacity assumptions.
