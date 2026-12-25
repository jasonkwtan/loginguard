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

Implement a fixed window first with an injected clock. Compare it on paper with a token bucket for the same burst near a window boundary. With small test limits, verify that two independent keys each receive their allowance, concurrent calls cannot over-admit within one window, and a rejected caller can try again after the advertised delay. Record the measured behavior and the policy a team is allowed to override. [HTTP 429 semantics](https://www.rfc-editor.org/rfc/rfc6585#section-4)

### Single-process login policy

| Setting | Default and behavior |
| --- | --- |
| Action | Each CSRF-valid `POST /api/login` that is admitted counts before credential verification, regardless of its eventual result. |
| Key | The trimmed, case-sensitive submitted email used by Spring login. Unknown emails follow the same rule as existing accounts. Blank or oversized values share one key. |
| Allowance | `loginguard.login-rate-limit.attempts` defaults to 5 per key. |
| Window | `loginguard.login-rate-limit.window` defaults to 60 seconds, with windows aligned to the Unix epoch. At rollover, the next login attempt discards the previous window's counters. Blocked attempts leave the reset time unchanged. |
| Capacity | `loginguard.login-rate-limit.max-keys` defaults to 10,000 keys per process. Once full, new keys receive 429 until rollover, while tracked keys keep their remaining allowances. |
| Response | Empty HTTP 429 with `Retry-After` set to the remaining window, rounded up to a whole second. The sign-in form displays the wait. |
| Ownership | The deploying app team owns the allowance, window and key capacity. Counters live in process memory and reset at restart. Application logging omits the key and credentials. |

An account key groups attempts for a submitted email even when the source address changes. Other accounts behind the same proxy keep independent allowances. Repeated attempts can temporarily exhaust a targeted account's allowance. A source-IP key would also group attempts across different emails from that source, but a shared proxy or NAT would group unrelated users. A source-IP policy needs trusted client-address forwarding when deployed behind a proxy. This first implementation uses the account key. [OWASP login throttling](https://cheatsheetseries.owasp.org/cheatsheets/Authentication_Cheat_Sheet.html#login-throttling)

With a five-attempt allowance, the fixed window can admit five attempts just before a boundary and five more just after it. A token bucket with five tokens and a refill rate of one token per 12 seconds would admit the first five and refill gradually across the boundary. The fixed window provides a common reset time for calculating `Retry-After`.

## 2. Repeat across two local instances

Set `LOGINGUARD_LOGIN_RATE_LIMIT_STORE=redis` on every replica. Use the same Redis endpoint, database, attempts, window and maximum key count. Set `LOGINGUARD_LOGIN_RATE_LIMIT_REDIS_KEY_SECRET` to the same randomly generated secret of at least 32 bytes on each replica. It derives the account fields stored in Redis. Configure the connection with `SPRING_DATA_REDIS_HOST` and `SPRING_DATA_REDIS_PORT`, or `SPRING_DATA_REDIS_URL` for an authenticated or TLS connection. Use a dedicated Redis database or instance for each deployment. Apply policy or secret changes together across replicas to keep a single allowance.

Redis server time determines the fixed-window boundary. One Lua script checks the account, updates its count, and sets the expiration at that boundary when it creates the window hash. The maximum key count is shared across replicas. The hash fields use a keyed digest of the normalized email. Use a Redis instance with a no-eviction policy so memory pressure does not silently reset the allowance. [Redis counter and limiter patterns](https://redis.io/docs/latest/commands/incr/)

Login fails closed with HTTP 503 when Redis is unavailable. The Redis connection and command timeouts default to 500 ms each. The aggregate health check and existing sessions continue to use their independent dependencies, and sessions remain in PostgreSQL. During evaluation, monitor sustained login 503s and Redis connection errors or timeouts. A Redis restart that loses the window key restores service with a fresh allowance.

Run the two-instance experiment from the repository root with Docker running. The check creates disposable Redis and PostgreSQL containers on dynamically assigned loopback ports, starts two LoginGuard JVMs for each store, and removes the containers when finished.

```bash
mise exec -- ./backend/mvnw -f backend/pom.xml -DskipTests package
mise exec -- python backend/checks/shared-login-limit.py backend/target/loginguard-0.0.1-SNAPSHOT.jar
```

The fixture sends eight attempts for one synthetic account with an allowance of three per 12-second window. The local run admitted six with independent memory stores and three with shared Redis 8.12.2. Both modes allowed sign-in after the advertised wait. Redis enforced the shared capacity and expired the window key. Stopping Redis returned HTTP 503 on both login endpoints while health checks and an existing session still worked. Sign-in recovered after Redis restarted.

## 3. Add AWS perimeter controls

Use Terraform to associate a regional AWS WAF web ACL with the HTTPS ALB. Restrict app ingress to the load balancer. Scope a rate-based rule to the intended method and route, specify the aggregation key and evaluation window, and enable visibility with appropriate redaction. WAF estimates rates and can take time to apply or release a limit. Use the app's verified policy for account-specific decisions. [AWS WAF rate-based rule behavior](https://docs.aws.amazon.com/waf/latest/developerguide/waf-rule-statement-type-rate-based-caveats.html)

Start in Count mode in staging. Check legitimate login, an unrelated route and the app's own 429 behavior. To verify ACL coverage and Count/Block wiring with a few requests, use a temporary exact-match test rule for a harmless staging marker, observe the metric, briefly switch that test rule to Block, then restore/remove it. Record the actual WAF response and whether the request reached the app. This smoke test proves rule action and routing. Review the real rate rule's scope and metrics separately and label threshold behavior unmeasured unless observed. Tune before enforcing. A rule rollback returns it to Count and verifies normal traffic. [AWS testing and tuning guidance](https://docs.aws.amazon.com/waf/latest/developerguide/web-acl-testing.html)

## 4. Verify starter download performance and protection

Measure the [download release criteria](ROADMAP.md#non-functional-requirements) using a representative versioned ZIP. Use a cache key that includes the artifact version and omits request attributes that do not change the ZIP. Confirm that repeated requests can hit the cache and that an anonymous direct S3 request is denied. [CloudFront S3 origin access control](https://docs.aws.amazon.com/AmazonCloudFront/latest/DeveloperGuide/private-content-restricting-access-to-s3.html)

Scope a CloudFront WAF rate rule to ZIP downloads. Start in Count mode and check the effect on legitimate clients that share an IP. Use a low-volume block smoke test to confirm that the Web ACL covers a cached ZIP. Before release, exercise the rate rule itself in controlled staging with a bounded test threshold. Record when it starts throttling, whether an ordinary download succeeds during the test, and when the throttled client can download again. Record the test configuration and verify rollback to Count. Track cache hit rate, bytes served and requests blocked. Exercise the custom generator's rate and concurrency limits and confirm default ZIPs remain available. [AWS WAF rule scope](https://docs.aws.amazon.com/waf/latest/developerguide/waf-rule-scope-down-statements.html) · [Rate rule behavior](https://docs.aws.amazon.com/waf/latest/developerguide/waf-rule-statement-type-rate-based-caveats.html)

## 5. Practice DDoS readiness and handover

Shield Standard provides automatic baseline protection for common network- and transport-layer DDoS attacks. WAF handles HTTP request patterns, application limits control actions by account or scope, and capacity planning covers dependencies such as the database. Compare Shield Advanced as a design and cost study only. Keep high-volume traffic out of cloud exercises. Use a tabletop incident and routine low-volume staging requests for evidence. [AWS Shield Standard overview](https://docs.aws.amazon.com/waf/latest/developerguide/ddos-standard-summary.html)

In the tabletop, a dashboard reports elevated requests and login latency. Have the operator compare WAF counted/blocked requests, ALB target errors and latency, application 429/503 rates, Redis health and database connections. Identify where traffic first changes, who can tune the rule, how legitimate clients recover, when to roll back and how to escalate. Save a redacted metric snapshot, the decision and the recovery check. Document budget alerts, log retention and how to remove lab resources. Present this as readiness evidence and explicitly label any untested capacity assumptions.
