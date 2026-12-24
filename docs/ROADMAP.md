# LoginGuard roadmap

LoginGuard is the primary build. It starts as a Spring Boot security lab and becomes a platform that generates runnable Spring Boot starter apps. The adoption test is whether another developer can run a versioned starter, verify it in their own CI, and upgrade it. Runbook Search is the follow-on project and a prospective adopter.

Use this roadmap as the source of truth for scope, sequencing, decisions and the next handoff. The [README](../README.md) owns local setup and check commands. The [API protection exercise](API-PROTECTION.md) supplies the detailed local-to-AWS experiments.

## Current handoff

**Foundation verified.** The React landing page reads the aggregate Spring Boot health status through Vite. The backend allows anonymous `GET /api/health` and denies routes without an explicit rule. Maven, frontend verification, and the Chromium health flow passed locally. The health changes merged in [PR #13](https://github.com/jasonkwtan/loginguard/pull/13), and merge commit `3b38e7d` passed [CI](https://github.com/jasonkwtan/loginguard/actions/runs/48466664125) and [CodeQL](https://github.com/jasonkwtan/loginguard/actions/runs/48466664185). The [engineering quality baseline](development-tooling.md) covers analyzers, coverage, and dependency, secret and source scanning.

**Verification.** [PR #12](https://github.com/jasonkwtan/loginguard/pull/12) merged into `main` on 30 November 2026 (Singapore time). The merge commit `7d94a5d` passed [CI](https://github.com/jasonkwtan/loginguard/actions/runs/46286391591) and the first [advanced CodeQL run on `main`](https://github.com/jasonkwtan/loginguard/actions/runs/46286391665), which analyzed Java, JavaScript/TypeScript and GitHub Actions. The [Protect main ruleset](https://github.com/jasonkwtan/loginguard/rules/27848088) requires five checks and blocks CodeQL errors and high or critical security alerts. See [development tooling](development-tooling.md#validation-on-the-locked-toolchains) for reports and timings.

**Milestone 2 started.** Flyway creates the Spring Session JDBC tables, and sessions expire after 30 minutes of inactivity. `GET /api/csrf` provides a token for the form-encoded `POST /api/login` with `email` and `password` fields. `GET /api/account` returns the authenticated account's email. Real HTTP tests against PostgreSQL verify anonymous denial, rejection of missing, invalid and cross-session CSRF tokens, invalid credentials, login session rotation, and account access with the rotated cookie. The [production profile](../README.md#configuration) forces `Secure` on session cookies.

**Browser session flow verified.** React signs in, restores the account after a reload, and signs out. The [local demo profile](../README.md#create-a-local-demo-account) provisions users with hashed passwords. CSRF-protected `POST /api/logout` invalidates the session and expires its cookie. Sessions also expire eight hours after creation, even while active. Maven verification passed against PostgreSQL. Frontend verification and all four Chromium checks passed, including invalid credentials, account restoration, sign-out, and landing-page accessibility.

**Basic sign-up verified locally.** Anonymous visitors can [register](../README.md#sign-up-locally) with a CSRF-protected form-encoded `POST /api/signup`, then sign in separately. New and duplicate addresses receive the same empty 204 response. Maven verification against PostgreSQL, frontend verification and all five Chromium checks passed. A separate production-profile HTTP test confirmed registration is unavailable.

**Private deployment.** Exercise the browser flow in a private evaluation environment alongside milestone 2. Deploy a committed revision behind Nginx, check health through the proxy, register a disposable account, sign in, reload and sign out. Restart the app and confirm the account persists. Record the revision and rehearse rollback before expanding access. Keep public registration disabled pending abuse controls and email verification. AWS delivery stays in milestone 4.

**Session management and password hashing.** [PR #32](https://github.com/jasonkwtan/loginguard/pull/32) merged owner-scoped session listing and revocation with opaque handles, and Argon2id hashing for new credentials. Cross-account and unknown handles return 404. Revoking the current session signs the user out. Existing bcrypt credentials remain usable. See [hashing and rollback compatibility](../README.md#password-hashing-and-rollback). [CI on the merge](https://github.com/jasonkwtan/loginguard/actions/runs/50334504814) passed backend and frontend verification, production registration denial, and Chromium browser checks.

**Next task.** Implement the single-process login rate limit. Verify its fixed-window policy, 429 response, Retry-After and recovery before moving to Redis. Follow the [API protection exercise](API-PROTECTION.md).

**Release decision.** The [first public release](#first-public-release) ships one preset in one AWS region. Fast ZIP downloads, effective download rate limiting, and a verified starter upgrade and rollback are release gates.

**Maintaining the handoff.** When resuming milestone work, compare this handoff with the working tree and recent checks. When work changes the milestone status, record the observed result, the check or decision that supports it, and the next unfinished step here. Keep setup commands in the README and link detailed decisions or experiments from the relevant milestone.

## Delivery milestones

| Milestone | Build | Evidence to close it |
| --- | --- | --- |
| 1. Verify the foundation | Add GitHub Actions for Maven verification with isolated PostgreSQL and for React lint and the production build using the locked Java and Node versions. Build the health endpoint, deny-by-default security and Vite proxy as a small follow-up. | A successful workflow run from a clean checkout runs backend, frontend, browser and security verification and uploads CodeQL analyses for Java, JavaScript/TypeScript, and GitHub Actions. After the health slice, verify anonymous health access, denial of other requests and reachability from the React landing page. |
| 2. Build the first golden path | Add basic self-service registration, session login, protected account access, CSRF-protected logout and owner-scoped session listing and revocation. Store sessions in PostgreSQL using Spring Session JDBC and Flyway. Start rate limiting in-process, then use Redis to share the allowance across two app instances. | Verify registration, duplicate handling, session rotation, expiry, anonymous access, logout, CSRF and selective revocation. Run the same rate-limit contract locally and across two replicas, including recovery. See the [API protection exercise](API-PROTECTION.md). |
| 3. Ship a runnable ZIP | Compose **Sessions + Rate limiting** from templates at the same Git revision as the lab. CI pre-builds and tests every supported combination. Include editable source, setup instructions, example configuration, migrations, tests, Compose and CI configuration. Keep secrets out of the ZIP. Record the preset, source revision, artifact version and SHA-256 in a release manifest. | Extract the ZIP in a clean directory, build and start the app, and run its integration checks independently of the catalog. In a small standalone consumer, pin one release candidate, apply the documented upgrade to the next candidate, and rerun the consumer's own checks. |
| 4. Deploy to AWS | Publish the exact ZIP bytes that passed CI and the release manifest to S3. Serve the catalog through CloudFront and run the Spring Boot generator on ECS Fargate in one region. The generator uses the pinned base ZIP for validated customization such as project name. | Download a published ZIP, verify its checksum against the tested artifact, and run it. Verify customization and invalid-input handling. Promote the catalog only after checking that referenced artifacts are present and match the manifest. In staging, roll the catalog back to the previous tested version and verify that its ZIP is served while versioned artifacts remain intact. Pass the [download performance and abuse protection checks](#non-functional-requirements) before public release. |

The platform maintains templates, supported combinations and overrides, tested dependency versions, migrations, verification tests, upgrade notes and security fixes. Each app team owns its identities, secrets, provider registrations, business permissions, deployment and choice of limits. Use local Keycloak for the JWT and SSO exercises. The [API protection exercise](API-PROTECTION.md) covers the AWS perimeter checks and Shield Standard readiness.

## First public release

Ship one supported preset, **Sessions + Rate limiting**, with versioned ZIP downloads and validated custom generation in one AWS region. Milestones 1–4 and the download requirements define the release gates. Follow-up work includes the [authentication and identity curriculum](#authentication-and-identity-curriculum), the read-only audit view, and Runbook Search adoption. The additional identity exercises are not first-release gates. Run the active-active experiment with the stateless generator after the single-region release and record observed failover, artifact replication lag and rollback.

## Golden paths

| Golden path | What its tests prove |
| --- | --- |
| Sessions + Rate limiting | Login rotates the session identifier. After selective revocation, only the revoked browser loses access on its next protected request. Two instances enforce one allowance and a throttled request receives 429 with Retry-After. |
| JWT-protected API | A token with the expected signature, issuer, audience and scope works. Invalid credentials receive 401. Authenticated callers lacking permission receive 403. A browser cookie alone cannot authorize the API. |
| Company SSO | Two OIDC clients can use one provider login. The authorization-code flow uses PKCE S256 and separate client registrations and cookies. Logging out of one app has the documented effect on both apps and the provider session. |

## Authentication and identity curriculum

The following phases extend the lab and its reusable golden paths. Phase 1 is part of the existing first public release; phases 2–4 are post-release work, not additional release gates. Finish and verify each slice before packaging it as a supported starter. Use Spring Security and established identity providers rather than implementing authentication protocols or cryptographic primitives from scratch.

| Phase | Concepts and build | Evidence to close it |
| --- | --- | --- |
| 1. Session-based security | Authentication, authorization, adaptive salted password hashing, server-side sessions, CSRF, logout, revocation and distributed rate limiting. Use the existing Sessions + Rate limiting golden path. | Verify the existing milestone 2 and authorization contract, including password verification without plaintext storage, session fixation protection, cross-account denial and throttling across replicas. |
| 2. Token-based security | JWT-protected API, OAuth access tokens, scopes, expiry, refresh-token handling and revocation. Use local Keycloak as issuer and Spring Security as resource server. Keep the browser's refresh credential server-side where applicable; use provider-supported rotation and reuse detection rather than building a token issuer. | Verify signature, issuer, audience, expiry and scope; reject ID tokens as API credentials; exercise expiry, refresh, signing-key rotation and logout/revocation. Record whether existing access tokens remain valid until expiry and the maximum stale-permission interval. |
| 3. Enterprise identity | OAuth 2.0 delegated authorization, OpenID Connect authentication, company SSO, MFA and provider integration. Reuse local Keycloak for the initial exercise; Cognito is a later managed-provider comparison. Add an example role/permission mapping, not a universal business authorization model. | Verify authorization code with PKCE, state and nonce where applicable, two separate clients sharing an identity-provider session, documented logout behavior, and provider-enforced MFA for a privileged action or login policy. Verify role mapping and denied access. |
| 4. Machine and agent identity | API keys, OAuth client credentials, scoped service identities, delegated agent access, credential expiry, rotation and revocation, and per-identity rate limits. Separate interactive human, autonomous agent and third-party application trust policies. | Verify independent credentials and audit attribution, least-privilege scopes, cross-identity isolation, expiry/rotation/revocation and rejection of credentials at endpoints for which they are not intended. Demonstrate that a delegated agent cannot exceed the user's granted permissions or the agent's own policy. |

### Machine and agent trust model

| Caller | Credential and policy |
| --- | --- |
| Interactive human | Browser session or OIDC-backed login; resource-specific permissions and step-up MFA for sensitive actions where supported. |
| Delegated agent | Dedicated, short-lived, scoped access with explicit delegation and revocation; record both the acting agent and delegating user when applicable. Do not reuse the user's browser session or give agents blanket user privileges. |
| Third-party application or service | Individually registered service identity; OAuth client credentials for its own permissions or an API key for a deliberately scoped integration. No implicit end-user authority. |

Store only a digest of high-entropy API keys (and a non-secret identifier for lookup); reveal the secret only on creation, exclude it from logs and starter artifacts, support rotation/revocation, and enforce permissions server-side. Treat API keys as bearer credentials, not as proof of human identity. Use appropriate provider-supported delegated flows for user-authorized access; client credentials alone do not represent a user. Apply credential-specific policies based on verified identity and trusted server configuration, not a caller-supplied token-type label. Audit sensitive actions and denied requests without recording secrets.

### Learning and packaging boundaries

- Distinguish authentication (identity) from authorization (permission), session identifiers from self-contained access tokens, and OAuth 2.0 authorization from OIDC authentication. JWT is a token format, not an authentication or revocation strategy by itself.
- For each new golden path, document the trust boundary, credential lifecycle, failure modes, threat assumptions and reproducible integration tests. Reuse the release manifest, CI checks and versioned ZIP upgrade/rollback contract from the first release.
- Application teams remain responsible for their business roles, data ownership rules, secrets and provider registration. Provide secure defaults and extension points rather than a custom identity provider or a universal RBAC system.
- Keep the existing first-release handoff and AWS deployment milestones unchanged. Evaluate additional golden paths independently; do not add them to the supported catalog until their contracts pass.

## Non-functional requirements

| Requirement | Design | Release evidence |
| --- | --- | --- |
| Fast starter downloads | Pre-build default ZIPs in CI and serve immutable, versioned artifacts from CloudFront's cache. Reserve ECS generation for custom requests. | Measure p95 time to first byte and time to complete a representative ZIP download on cache hits and misses. Record ZIP size, client location and network conditions. Set targets from the staging baseline and verify them before public release. Track custom generation latency separately. |
| Download abuse protection | Apply a download-specific AWS WAF rate rule at CloudFront so cached requests are covered. Keep the S3 bucket private with CloudFront origin access control. Give custom generation its own rate limit and concurrency cap to bound expensive work. | In controlled staging, verify that the configured rate rule actually throttles requests for a cached ZIP, ordinary downloads still succeed, and throttled clients recover after their request rate drops. Verify that anonymous direct S3 reads are denied and that the generator rejects excess requests and recovers. Track throttles and bytes served. |

## Runbook Search

Runbook Search explores permission-aware search, Kafka, distributed systems and RAG. The WSL checkout contained a README and roadmap as of 25 November 2026. Application code and CI are still pending. It can adopt a LoginGuard starter once the first ZIP passes, then record how long setup took, which manual changes it needed, and whether its own checks pass after an upgrade.

1. **Prove correctness.** Start with two teams and two runbooks. Use Kafka to index revisions. Test that late or duplicate events cannot restore old or deleted content, and that access revocation takes effect while the index lags. Compare direct publishing with a transactional outbox and Debezium.
2. **Compare retrieval and answers.** Start with full-text search. Compare vector and hybrid retrieval and RAG on the same cases. Measure citation accuracy, access isolation, latency and cost.
3. **Test deployment boundaries.** Measure whether the query API and indexer benefit from independent deployments and scaling. Exercise rollout and recovery locally on Kubernetes. Helm and a short-lived EKS deployment are follow-ups.

## Session security assessment

The current session login design is suitable for private lab testing. It uses Spring Security password hashing, CSRF protection, session ID rotation, server-side PostgreSQL sessions, logout invalidation and default-deny routing. Sessions expire after 30 minutes of inactivity or eight hours in total. Cookies are HttpOnly and SameSite=Lax, with Secure enforced in the production profile. The HTTP tests cover these protections.

Production readiness still requires work. The priorities below distinguish the first-release security path from later identity features.

| Gap | Priority and placement |
| --- | --- |
| Owner-scoped session listing and revocation | Merged in PR #32 with passing HTTP authorization and Chromium checks in hosted CI. |
| Login abuse protection | High. Complete local and Redis-backed rate limiting in milestone 2. |
| Email verification and registration abuse controls | High before public registration. The production profile currently disables signup. |
| Password recovery | Follow-up before offering self-service account recovery. |
| MFA | Follow-up in the enterprise identity curriculum. |
| Security monitoring and alerting | Add operational evidence and alerts before public deployment. |

This assessment describes the implemented design. Re-run the integration and browser checks when changing the session flow.

## Authorization contract

Authentication establishes who is calling. Authorization decides whether that caller may perform this action on this resource. Implement default-deny routing plus service-level policy and owner-scoped queries. Derive principal, roles and scopes from a verified server-side identity. For OIDC, explicitly map trusted claims into local permissions and deny unrecognized values. Keep client-side visibility and button states in sync with the server. [OWASP authorization guidance](https://cheatsheetseries.owasp.org/cheatsheets/Authorization_Cheat_Sheet.html)

| Caller and action | Expected protected API result |
| --- | --- |
| Anonymous caller reads a private account | 401. Browser navigation may separately initiate sign-in. |
| Owner lists their sessions or revokes one with a valid CSRF token | List only their own entries. After revocation the next protected request with that session gets 401. Use opaque display handles. |
| Another signed-in user requests or revokes that session | Return the same 404 as an unknown handle. Verify the owner's session still works. |
| Ordinary user reads the restricted audit view (follow-up) | 403. An explicitly authorized audit reader can read redacted entries. This role grants no cross-account revocation. |
| API client has a valid token with read scope (JWT follow-up) | Read succeeds. A write requiring a different scope gets 403. Ownership rules still apply to user-owned records. |
| A role is removed (role-based access follow-up) | Document and test when the change takes effect for stored sessions and already-issued tokens. Record the maximum stale-permission interval for the chosen configuration. |

Use isolated owner and second-user identities for the first release. Add a separate audit-reader identity when building the audit view. Test at both the HTTP and service/repository boundaries. Record privileged changes and outcomes using safe references. Define retention and who may read the audit trail.

## Architecture and security decisions

The demo uses a React SPA and a Spring MVC modular monolith. Use Vite to proxy local API calls and Flyway to manage schemas. CloudFront serves the catalog and S3 stores versioned starter artifacts. The generator runs on ECS Fargate and remains stateless. Generated apps build and run in isolation. Bind all local-only controls to the demo configuration.

- **Browser.** Use HttpOnly cookies, Secure over HTTPS, an explicit SameSite policy, bounded idle and absolute lifetimes, session rotation on authentication and server-side revocation. Keep cookie-authenticated writes CSRF-protected. Use adaptive password hashing and generic failures for local credentials.
- **Tokens and SSO.** Use Spring Security for signature and protocol validation. Pin issuer and intended recipient, distinguish ID tokens from API access tokens, and test signing-key rotation. Keep client secrets server-side. Validate state and nonce as applicable. Document refresh and revocation support for the chosen provider. [OAuth security best current practice](https://www.rfc-editor.org/rfc/rfc9700) · [OIDC Core](https://openid.net/specs/openid-connect-core-1_0.html) · [Spring resource-server JWT reference](https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html)
- **Frontend.** Use strict TypeScript and accessible forms. Separate input state from server state, clear private caches on logout, and provide a text equivalent for each diagram. Label illustrative steps and observed outcomes. A replay reads recorded, redacted events. Exclude raw tokens, credentials, cookies and session identifiers from the UI, logs and traces.
- **Delivery.** Use Maven verification, frontend lint/type/build checks, real PostgreSQL/Redis integration tests where used, a controlled issuer and browser tests. Promote the tested image digests. Use encrypted, versioned Terraform state with locking, restricted access and a teardown runbook. Document the source and rotation of secrets, the owner of each recipe, how to report issues, and the supported upgrade window before publishing.
- **Observability.** Track route-level request counts, denials, throttles, dependency failures and latency. Use low-cardinality metric labels and redact logs. Connect WAF, ALB and app observations during a drill. Capture assumptions, measurements and limitations under `docs/experiments/`.

## Follow-up · Operational observability

After the private deployment is reproducible and its hardening checks pass, make the service observable before adding incident automation. Package application and infrastructure materials from the same committed revision so observations can be attributed to a release. Use a disposable account through the deployed ingress for a synthetic sign-in and protected-account smoke check, including denial after logout. Start with one user-facing SLI (for example, successful synthetic sign-ins divided by attempted sign-ins); observe a baseline before choosing an SLO and alert threshold.

Instrument the Spring Boot application with Micrometer and Prometheus, visualise the SLI and bounded route/dependency metrics in Grafana, and verify one useful alert against a controlled lab condition. Use structured redacted logs and correlate them with the relevant release. Add OpenTelemetry traces only where they help isolate a request across components. Keep credentials, session identifiers and personal data out of telemetry. Document the health endpoint's dependency coverage separately from runtime recovery and safe rollback checks.

A later Runbook Search experiment may use scoped, read-only telemetry to evaluate incident recommendations against known lab observations. This is a follow-up learning slice, not an additional first-public-release gate or a reason to expand AWS scope.

## Scope decisions after the core release

| Candidate | When it earns a place |
| --- | --- |
| Redis-backed sessions | A consumer needs Redis for session storage. Run the same ownership and revocation suite as PostgreSQL. |
| Cognito user pool | Repeat the SSO or JWT consumer checks with a managed issuer and document provider differences. Add client credentials when a machine caller has its own requirement. |
| Additional identity and defense studies | Compare WorkOS AuthKit/Radar, Auth0, Cognito and Keycloak against implemented behavior. Study managed recovery, provider MFA capabilities, bot protection, pricing and operating responsibility before adding integrations. The phased MFA and machine-identity exercises are defined in the authentication and identity curriculum. |
