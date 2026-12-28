# LoginGuard roadmap

LoginGuard starts as a Spring Boot security lab and becomes a platform that distributes security starters for existing Spring Boot and React applications. The adoption test is whether another developer can add a versioned starter to an existing app, verify it in their own CI, and upgrade it. Runbook Search is the follow-on project and a prospective adopter.

Use this roadmap as the source of truth for scope, sequencing, decisions and the next handoff. The [README](../README.md) owns local setup and check commands. The [API protection exercise](API-PROTECTION.md) supplies the detailed local-to-AWS experiments.

## Current handoff

**Foundation verified.** The React landing page reads the aggregate Spring Boot health status through Vite. The backend allows anonymous `GET /api/health` and denies routes without an explicit rule. Maven, frontend verification, and the Chromium health flow passed locally. The health changes merged in [PR #13](https://github.com/jasonkwtan/loginguard/pull/13), and merge commit `3b38e7d` passed [CI](https://github.com/jasonkwtan/loginguard/actions/runs/48466664125) and [CodeQL](https://github.com/jasonkwtan/loginguard/actions/runs/48466664185). The [engineering quality baseline](development-tooling.md) covers analyzers, coverage, and dependency, secret and source scanning.

**Verification.** [PR #12](https://github.com/jasonkwtan/loginguard/pull/12) merged into `main` on 30 November 2026 (Singapore time). The merge commit `7d94a5d` passed [CI](https://github.com/jasonkwtan/loginguard/actions/runs/46286391591) and the first [advanced CodeQL run on `main`](https://github.com/jasonkwtan/loginguard/actions/runs/46286391665), which analyzed Java, JavaScript/TypeScript and GitHub Actions. The [Protect main ruleset](https://github.com/jasonkwtan/loginguard/rules/27848088) requires five checks and blocks CodeQL errors and high or critical security alerts. See [development tooling](development-tooling.md#validation-on-the-locked-toolchains) for reports and timings.

**Milestone 2 started.** Flyway creates the Spring Session JDBC tables, and sessions expire after 30 minutes of inactivity. `GET /api/csrf` provides a token for the form-encoded `POST /api/login` with `email` and `password` fields. `GET /api/account` returns the authenticated account's email. Real HTTP tests against PostgreSQL verify anonymous denial, rejection of missing, invalid and cross-session CSRF tokens, invalid credentials, login session rotation, and account access with the rotated cookie. The [production profile](../README.md#configuration) forces `Secure` on session cookies.

**Browser session flow verified.** React signs in, restores the account after a reload, and signs out. The [local demo profile](../README.md#create-a-local-demo-account) provisions users with hashed passwords. CSRF-protected `POST /api/logout` invalidates the session and expires its cookie. Sessions also expire eight hours after creation, even while active. Maven verification passed against PostgreSQL. Frontend verification and all four Chromium checks passed, including invalid credentials, account restoration, sign-out, and landing-page accessibility.

**Basic sign-up verified locally.** Anonymous visitors can [register](../README.md#sign-up-locally) with a CSRF-protected form-encoded `POST /api/signup`, then sign in separately. New and duplicate addresses receive the same empty 204 response. Maven verification against PostgreSQL, frontend verification and all five Chromium checks passed. A separate production-profile HTTP test confirmed registration is unavailable.

**Private deployment.** Exercise the browser flow in a private evaluation environment alongside milestone 2. Deploy a committed revision behind Nginx, check health through the proxy, register a disposable account, sign in, reload and sign out. Restart the app and confirm the account persists. Record the revision and rehearse rollback before expanding access. Keep public registration disabled pending abuse controls and email verification. AWS delivery stays in milestone 4.

**Private evaluation follow-up.** Add [operational observability](#operational-observability) once the deployment is reproducible and its hardening checks pass.

**Session management and password hashing merged.** [PR #32](https://github.com/jasonkwtan/loginguard/pull/32) added owner-scoped session listing and revocation using opaque display handles. Cross-account and unknown handles return the same 404. Revoking the current session signs the user out. New credentials use Argon2id, and existing bcrypt credentials remain usable without truncation. [Merge CI](https://github.com/jasonkwtan/loginguard/actions/runs/50334504814) passed backend, frontend, production registration denial, and Chromium checks. See [hashing and rollback compatibility](../README.md#password-hashing-and-rollback).

**Login rate-limit policy.** The [token bucket](API-PROTECTION.md#single-process-login-policy) is the default. It starts with five attempts per submitted email and refills one every 12 seconds. Fixed window remains selectable. Policy and HTTP tests cover fractional refill, independent keys, bounded capacity, CSRF ordering, 429, Retry-After and successful sign-in after a token refills.

**Shared login rate limit verified locally.** In the [two-instance exercise](API-PROTECTION.md#2-repeat-across-two-local-instances), independent memory stores admitted six attempts and a shared Redis store admitted three across the same two replicas with each policy. The test verified expiry, shared capacity, 503 on both login endpoints during an outage, continued health and session access, and successful sign-in after Redis restarted. Maven verification, production-profile checks, frontend verification and all six Chromium checks passed.

**Application slice verified locally.** React Router sends the browser to `/app` after sign-in and restores validated protected paths and queries. A session provider feeds the signed-in route guard and the separate account admin guard. The opt-in [admin area](#lab-admin-area) can list users, revoke selected sessions, and delete accounts within the active profile’s policy. PostgreSQL-backed HTTP tests verify production deletion with explicit opt-in, default denial, and revocation. Chromium exercises the lab flow.

**Next task.** Start milestone 3 by packaging the Sessions + Rate limiting preset as a runnable ZIP and verifying it from a clean extraction.

**Release decision.** The [first public release](#first-public-release) ships one preset in one AWS region. Fast ZIP downloads, effective download rate limiting, and a verified starter upgrade and rollback are release gates.

**Adoption decision.** The [starter integration](#starter-integration) must work in an existing Spring Boot and React app that keeps its routes and branding. The optional sign-in page runs under the adopting app's origin. The [admin area](#lab-admin-area) belongs to LoginGuard.

**Maintaining the handoff.** When resuming milestone work, compare this handoff with the working tree and recent checks. When work changes the milestone status, record the observed result, the check or decision that supports it, and the next unfinished step here. Keep setup commands in the README and link detailed decisions or experiments from the relevant milestone.

## Delivery milestones

| Milestone | Build | Evidence to close it |
| --- | --- | --- |
| 1. Verify the foundation | Add GitHub Actions for Maven verification with isolated PostgreSQL and for React lint and the production build using the locked Java and Node versions. Build the health endpoint, deny-by-default security and Vite proxy as a small follow-up. | A successful workflow run from a clean checkout runs backend, frontend, browser and security verification and uploads CodeQL analyses for Java, JavaScript/TypeScript, and GitHub Actions. After the health slice, verify anonymous health access, denial of other requests and reachability from the React landing page. |
| 2. Build the first golden path | Add basic self-service registration, session login, protected account access, CSRF-protected logout and owner-scoped session listing and revocation. Store sessions in PostgreSQL using Spring Session JDBC and Flyway. Start rate limiting in-process, then use Redis to share the allowance across two app instances. | Verify registration, duplicate handling, session rotation, expiry, anonymous access, logout, CSRF and selective revocation. Run the same rate-limit contract locally and across two replicas, including recovery. See the [API protection exercise](API-PROTECTION.md). |
| 3. Ship a runnable ZIP | Compose **Sessions + Rate limiting** from templates at the same Git revision as the lab. Include reusable Spring code, an optional sign-in page, a small React integration example, and setup and upgrade instructions. Include editable source, example configuration, migrations, tests, Compose and CI configuration. Keep secrets out of the ZIP. Record the preset, source revision, artifact version and SHA-256 in a release manifest. | Build and verify the extracted ZIP independently of the catalog. Add it to an existing Spring Boot and React consumer and verify the [sign-in and return flow](#starter-integration) in that app's CI. Upgrade the consumer from one pinned release candidate to the next, rehearse rollback, and rerun its checks. |
| 4. Deploy to AWS | Publish the exact ZIP bytes that passed CI and the release manifest to S3. Serve the catalog through CloudFront and run the Spring Boot generator on ECS Fargate in one region. The generator uses the pinned base ZIP for validated customization such as project name. | Download a published ZIP, verify its checksum against the tested artifact, and run it. Verify customization and invalid-input handling. Promote the catalog only after checking that referenced artifacts are present and match the manifest. In staging, roll the catalog back to the previous tested version and verify that its ZIP is served while versioned artifacts remain intact. Pass the [download performance and abuse protection checks](#non-functional-requirements) before public release. |

The platform maintains templates, supported combinations and overrides, tested dependency versions, migrations, verification tests, upgrade notes and security fixes. Each app team owns its identities, secrets, provider registrations, business permissions, deployment and choice of limits. Use local Keycloak for the JWT and SSO exercises. The [API protection exercise](API-PROTECTION.md) covers the AWS perimeter checks and Shield Standard readiness.

## First public release

Ship one supported preset, **Sessions + Rate limiting**, with versioned ZIP downloads and validated custom generation in one AWS region. Milestones 1–4 and the download requirements define the release gates. Prove integration in an existing consumer before release. Follow-up work includes the [authentication and identity curriculum](#authentication-and-identity-curriculum), the read-only audit view, and Runbook Search adoption. Run the active-active experiment with the stateless generator after the single-region release and record observed failover, artifact replication lag and rollback.

## Starter integration

The adopting team keeps its React routes, navigation, and branding. Add the starter to its Spring Boot app and configure the protected routes and sign-in destination. Teams can serve the optional sign-in page at `/auth/sign-in` on their app's origin or connect their own form to the same Spring authentication endpoints. Include a React example that shows how to link to sign-in and handle session expiry. The runnable example can use a protected placeholder for its post-login screen.

1. A user clicks the adopting app's **Sign in** button or opens a protected React route while signed out. The app navigates to sign-in with the intended destination. Protected API calls return `401` when the session is missing or expired, and React handles the browser navigation.
2. Spring authenticates the user and establishes the browser session. After sign-in, return to the validated same-origin path with its query string, or to the app-configured default when there is no valid destination. Spring enforces permissions on the destination and its API calls. [Spring Security request caching](https://docs.spring.io/spring-security/reference/7.1/servlet/architecture.html) · [OWASP redirect guidance](https://cheatsheetseries.owasp.org/cheatsheets/Unvalidated_Redirects_and_Forwards_Cheat_Sheet.html)
3. In an existing consumer, verify that the app's sign-in button uses the configured destination, a direct visit to a protected deep link returns to that exact path and query after sign-in, and an external return destination falls back to the configured default. Verify that the protected data remains inaccessible before sign-in and after logout.

## Lab admin area

LoginGuard's `/app/admin` route uses the same sign-in flow as `/app`. Admin access requires a configured account UUID and either the `lab-admin` profile outside production or the `account-admin` profile alongside `prod`. [Local and production setup](../README.md#golden-path-application-and-lab-administration).

Admins can list users, view a selected user's active sessions, and revoke a specific session. In the lab they can delete disposable accounts. In production they can permanently delete another LoginGuard account. Both deletion paths cascade to stored LoginGuard sessions. Privileged writes require CSRF protection, and the backend logs the acting admin UUID, target UUID, and result. Adopting apps own their data and define their own administration policy.

## Golden paths

| Golden path | What its tests prove |
| --- | --- |
| Sessions + Rate limiting | An existing Spring Boot and React app returns users to their protected page after sign-in. Login rotates the session identifier. After selective revocation, only the revoked browser loses access on its next protected request. Two instances enforce one allowance and a throttled request receives 429 with Retry-After. |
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

## Authorization contract

Authentication establishes who is calling. Authorization decides whether that caller may perform this action on this resource. Implement default-deny routing plus service-level policy and owner-scoped queries. Derive principal, roles and scopes from a verified server-side identity. For OIDC, explicitly map trusted claims into local permissions and deny unrecognized values. Keep client-side visibility and button states in sync with the server. [OWASP authorization guidance](https://cheatsheetseries.owasp.org/cheatsheets/Authorization_Cheat_Sheet.html)

| Caller and action | Expected protected API result |
| --- | --- |
| Anonymous caller reads a private account | 401. Browser navigation may separately initiate sign-in. |
| Owner lists their sessions or revokes one with a valid CSRF token | List only their own entries. After revocation the next protected request with that session gets 401. Use opaque display handles. |
| Another signed-in user requests or revokes that session | Return the same 404 as an unknown handle. Verify the owner's session still works. |
| Anonymous caller or regular user calls an enabled admin API | Return 401 for an anonymous caller and 403 for a signed-in caller without the admin role. |
| Lab admin lists a user's sessions, revokes one, or deletes a dummy account | Scope the action to the selected user. Require a valid CSRF token for writes. Only explicitly marked dummy accounts can be deleted. |
| Production LoginGuard admin deletes another account | With production administration explicitly enabled, permanently delete the account and its stored sessions in the same transaction. Require CSRF and protect the configured admin account. |
| Ordinary user reads the restricted audit view (follow-up) | 403. An explicitly authorized audit reader can read redacted entries. This role grants no cross-account revocation. |
| API client has a valid token with read scope (JWT follow-up) | Read succeeds. A write requiring a different scope gets 403. Ownership rules still apply to user-owned records. |
| A role is removed (role-based access follow-up) | Document and test when the change takes effect for stored sessions and already-issued tokens. Record the maximum stale-permission interval for the chosen configuration. |

Use isolated owner and second-user identities for the first release. Add a separate audit-reader identity when building the audit view. Test at both the HTTP and service/repository boundaries. Record privileged changes and outcomes using safe references. Define retention and who may read the audit trail.

## Session security follow-ups

Complete single-process and Redis-backed login rate limiting in milestone 2. Keep public registration disabled until email verification and registration abuse controls are in place. Add a verified password recovery flow before offering self-service recovery. Cover MFA in the [enterprise identity phase](#authentication-and-identity-curriculum). Rerun the HTTP integration and browser checks when changing the session flow.

**Future login abuse controls.** Validate a realistic threat model for distributed guessing, shared networks and targeted denial of service. Evaluate layered per-account and per-IP limits, bounded progressive delays and whether successful attempts should consume allowance. Measure both protection and lockout risk before changing the five-attempt, one-minute default.

## Architecture and security decisions

The demo uses a React SPA and a Spring MVC modular monolith. Use Vite to proxy local API calls and Flyway to manage schemas. CloudFront serves the catalog and S3 stores versioned starter artifacts. The generator runs on ECS Fargate and remains stateless. Generated apps build and run in isolation. Bind all local-only controls to the demo configuration.

- **Browser.** Use HttpOnly cookies, Secure over HTTPS, an explicit SameSite policy, bounded idle and absolute lifetimes, session rotation on authentication and server-side revocation. Keep cookie-authenticated writes CSRF-protected. Use adaptive password hashing and generic failures for local credentials.
- **Tokens and SSO.** Use Spring Security for signature and protocol validation. Pin issuer and intended recipient, distinguish ID tokens from API access tokens, and test signing-key rotation. Keep client secrets server-side. Validate state and nonce as applicable. Document refresh and revocation support for the chosen provider. [OAuth security best current practice](https://www.rfc-editor.org/rfc/rfc9700) · [OIDC Core](https://openid.net/specs/openid-connect-core-1_0.html) · [Spring resource-server JWT reference](https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/jwt.html)
- **Frontend.** Use strict TypeScript and accessible forms. Separate input state from server state, clear private caches on logout, and provide a text equivalent for each diagram. Label illustrative steps and observed outcomes. A replay reads recorded, redacted events. Exclude raw tokens, credentials, cookies and session identifiers from the UI, logs and traces.
- **Delivery.** Use Maven verification, frontend lint/type/build checks, real PostgreSQL/Redis integration tests where used, a controlled issuer and browser tests. Promote the tested image digests. Use encrypted, versioned Terraform state with locking, restricted access and a teardown runbook. Document the source and rotation of secrets, the owner of each recipe, how to report issues, and the supported upgrade window before publishing.
- **Observability.** Track route-level request counts, denials, throttles, dependency failures and latency. Use low-cardinality metric labels and redact logs. Connect WAF, ALB and app observations during a drill. Capture assumptions, measurements and limitations under `docs/experiments/`.

## Operational observability

In the private evaluation environment, record the committed application and infrastructure revisions for each deployment. Use a disposable account through Nginx to check sign-in, protected account access, and denial after logout. Start by measuring the fraction of synthetic sign-ins that succeed. Observe a baseline before setting a service-level objective and alert threshold. Document what health checks cover and verify runtime recovery and rollback separately.

Use Micrometer and Prometheus for application metrics and Grafana to display the synthetic sign-in success rate alongside request and dependency metrics with bounded labels. Exercise one alert under a controlled lab failure. Correlate structured, redacted logs with the deployed revision. Add OpenTelemetry traces where a request crosses components and tracing helps isolate failures. Exclude credentials, session identifiers, and personal data from telemetry.

Runbook Search can later use scoped, read-only telemetry to compare incident recommendations with known lab observations. Keep this experiment in the private evaluation scope.

## Scope decisions after the core release

| Candidate | When it earns a place |
| --- | --- |
| Redis-backed sessions | A consumer needs Redis for session storage. Run the same ownership and revocation suite as PostgreSQL. |
| Cognito user pool | Repeat the SSO or JWT consumer checks with a managed issuer and document provider differences. Add client credentials when a machine caller has its own requirement. |
| Additional identity and defense studies | Compare WorkOS AuthKit/Radar, Auth0, Cognito and Keycloak against implemented behavior. Study managed recovery, provider MFA capabilities, bot protection, pricing and operating responsibility before adding integrations. The phased MFA and machine-identity exercises are defined in the authentication and identity curriculum. |
