# LoginGuard

LoginGuard starts as a Spring Boot security lab and grows into a platform that generates runnable Spring Boot starter apps. The first public release serves the Sessions + Rate limiting starter and supports validated custom generation in one AWS region. JWT-protected APIs and company SSO follow.

The React app shows backend health and lets a local demo user sign in, view their account, and sign out. PostgreSQL stores users and sessions, and Flyway applies the schema migrations.

## Getting started

The local setup runs the React frontend, a Spring Boot backend, and PostgreSQL. These commands assume Bash in WSL, Git, [mise](https://mise.jdx.dev/), [direnv](https://direnv.net/), and Docker with Compose.

Clone the project and install the locked Java 25 and Node.js 26 toolchains:

```bash
git clone https://github.com/jasonkwtan/loginguard.git
cd loginguard
mise install --locked
cp -n .env.example .env
```

On first setup, edit `.env` and replace the example password with a private local value. Review `.envrc`, which loads these variables for the backend. Then start the database and application:

```bash
direnv allow
docker compose up -d --wait postgres
direnv exec . mise exec -- ./backend/mvnw -f backend/pom.xml spring-boot:run
```

In a second terminal, run the following from the repository root, then open [http://localhost:15173](http://localhost:15173):

```bash
mise exec -- npm --prefix frontend ci
mise exec -- npm --prefix frontend run dev
```

The landing page reads `/api/health` through Vite, which forwards `/api` requests to Spring Boot on port `8080`.

### Sign up locally

Choose **Sign up** on the sign-in form. Use a disposable email address and a unique test password with at least 12 characters and at most 72 UTF-8 bytes. Confirm the password, then sign in separately. Email matching is case-sensitive. Registering an existing email leaves the original password unchanged.

Registration persists in PostgreSQL. Use only local or private test environments until email verification and abuse controls are in place. The `prod` profile disables registration.

### Create a local demo account

With PostgreSQL running, stop the backend and start it with the `local-demo` profile. Enter a private demo password of at least 12 characters and at most 72 UTF-8 bytes when prompted.

```bash
read -rsp 'Demo password: ' demo_password
printf '\n'
SPRING_PROFILES_ACTIVE=local-demo SERVER_ADDRESS=127.0.0.1 \
  LOGINGUARD_DEMO_EMAIL=demo@example.test LOGINGUARD_DEMO_PASSWORD="$demo_password" \
  direnv exec . mise exec -- ./backend/mvnw -f backend/pom.xml spring-boot:run
unset demo_password
```

Sign in with `demo@example.test` and the password you entered. Provisioning the same email again keeps the original password. To create a second user, repeat the command with another `.test` email.

Demo accounts persist in PostgreSQL and can still sign in after you disable the profile. Create them only in a database dedicated to local development or testing, separate from staging and production data. The provisioning profile is disabled when `prod` is active.

## Configuration

Compose reads `.env` directly. The `direnv exec .` commands above and below load the same settings for Spring Boot.

| Variable | Purpose |
| --- | --- |
| `POSTGRES_DB` | Database name (default in the example: `loginguard`) |
| `POSTGRES_USER` | Database user (default in the example: `loginguard`) |
| `POSTGRES_PASSWORD` | Password used when PostgreSQL initializes the data volume |
| `POSTGRES_PORT` | Optional local PostgreSQL host port (defaults to `15432`) |

LoginGuard uses `15432` for PostgreSQL and `15173` for Vite so it can run on Windows setups where the default ports (`5432` and `5173`) fall within excluded TCP port ranges.

Spring and local database clients connect to `localhost:15432` by default. Compose publishes the container’s port `5432` on the host’s IPv4 loopback address (`127.0.0.1`) using the configured host port. The named volume preserves data between restarts, including the database credentials set at initialization.

Set `SPRING_PROFILES_ACTIVE=prod` for production deployments. The profile always adds `Secure` to session cookies, including when a proxy terminates HTTPS before forwarding requests to Spring Boot. Use the default profile for local HTTP development.

Sessions expire after 30 minutes of inactivity or eight hours from creation, whichever comes first. Sign-in rotates the session identifier and preserves its original creation time. Set `LOGINGUARD_SESSION_MAX_AGE` to a positive duration such as `4h` to change the absolute limit. The browser fetches a CSRF token before each sign-up, sign-in and sign-out. Successful sign-out invalidates the server session and expires the browser cookie.

### Manage active sessions

After signing in, select **View sessions** to see your active sessions. Select **Revoke session** to end another session, or **Revoke current session** to sign out here. A revoked browser loses access on its next protected request.

The API exposes `GET /api/sessions` and CSRF-protected `DELETE /api/sessions/{handle}`. Handles are opaque display identifiers. The server returns 404 for unknown and other users' handles.

## Development

Run checks from the repository root. For routine backend changes, start local PostgreSQL and run Maven verification:

```bash
direnv exec . mise exec -- ./backend/mvnw -f backend/pom.xml verify
```

Frontend verification checks formatting, runs type-aware lint and component tests with coverage, and checks types while building for production. Run it after installing frontend dependencies.

```bash
mise exec -- npm --prefix frontend run verify
```

Run browser and accessibility tests with PostgreSQL running and port `8080` free. Playwright serves the production build with Vite preview on loopback port `15174` and starts its own Spring Boot process on loopback port `8080`. The test process provisions a generated demo account and registers a disposable account in the configured database.

```bash
mise exec -- npm --prefix frontend exec -- playwright install --with-deps chromium
mise exec -- npm --prefix frontend run build
direnv exec . mise exec -- npm --prefix frontend run test:e2e
```

For security scan commands, reports, and CI setup, see [development tooling](docs/development-tooling.md).

Stop the frontend and backend with Ctrl+C in their terminals. Run `docker compose stop postgres` to stop the database. If you use [just](https://just.systems/), run `just --list` for shortcuts.

### Format code

Run these commands from the repository root to apply Java and TypeScript formatting:

```bash
mise exec -- ./backend/mvnw -f backend/pom.xml spotless:apply
mise exec -- npm --prefix frontend run format
```

Use `spotless:check` or `npm run format:check` to check formatting on its own. The backend and frontend verification commands also run these checks.

### Local Git checks

Install [pre-commit](https://pre-commit.com/#installation) in WSL. If you use [uv](https://docs.astral.sh/uv/guides/tools/#installing-tools), run `uv tool install pre-commit`. From the repository root, enable the hook for this checkout and run it once across tracked files:

```bash
pre-commit install
pre-commit run --all-files
```

Git then checks staged YAML and looks for leftover merge conflict markers before each commit. If a check fails, fix the file, stage it again, and retry the commit. The first run downloads the hook environment. GitHub Actions runs the build and PR title checks separately.

### Isolated migration check

For schema changes, run Maven verification against a fresh PostgreSQL instance. This command creates a separate Compose project and volume, asks Docker for an available loopback port, and passes that port to Spring. It removes the test project and its volume when the check finishes.

```bash
direnv exec . bash -eu -c '
  export COMPOSE_PROJECT_NAME="loginguard-migration-$(cat /proc/sys/kernel/random/uuid)"
  export POSTGRES_PORT=0
  trap "docker compose down --volumes" EXIT
  docker compose up -d --wait postgres
  endpoint=$(docker compose port postgres 5432)
  POSTGRES_PORT="${endpoint##*:}" mise exec -- ./backend/mvnw -f backend/pom.xml verify
'
```

## Architecture

The React 19 and TypeScript frontend lives in [frontend/](frontend/). The Java 25 backend in [backend/](backend/) uses Spring Boot 4.2, Spring Security, and Spring Data JPA. PostgreSQL 17 stores application data. Flyway applies [versioned migrations](backend/src/main/resources/db/migration/), and Hibernate validates entity mappings at startup.

The lab is a modular monolith. The browser authentication flow uses server-side sessions and CSRF protection.

## Project plan

Use the [roadmap](docs/ROADMAP.md) for the delivery milestones, authorization contract, starter release checks and Runbook Search adoption plan. The [API protection exercise](docs/API-PROTECTION.md) covers single-process limits, Redis, AWS WAF and DDoS readiness. Start with the [current handoff](docs/ROADMAP.md#current-handoff) for the latest verified state and next task.
