# LoginGuard SRE lab

## Architecture

DEV stays on macOS with the existing Git checkout and toolchain. EVAL is the persistent Multipass instance `eval-01`, running Ubuntu 26.04 LTS ARM64 with 4 vCPUs, 8 GiB RAM and a 60 GiB virtual disk. Multipass uses the private host network and hardware-accelerated virtualization on Apple Silicon. No host directory is mounted.

Nginx runs as a non-root user, serves the built React app, and proxies `/api/` to Spring Boot. It refreshes the backend address through Docker DNS so it can reconnect after a backend container is replaced. PostgreSQL 17 is reachable only on the Compose network. Its named volume `loginguard-sre_postgres_data` persists across restarts. Compose publishes port 8088 on the guest network. This is a private HTTP lab with a local demo account.

## Provision

Install Multipass from the [official installer](https://canonical.com/multipass/install) or run `brew install --cask multipass` and approve the macOS installer. From the repository root run

```bash
bash infrastructure/sre/provision.sh
```

The script refuses to replace an existing instance. Cloud-init installs Docker, Compose, SSH and troubleshooting tools and creates the sudo-capable `sre` user with a dedicated SSH key. The script configures `ssh eval-01`. If the private IP changes, run `bash infrastructure/sre/ssh-config.sh` to refresh the alias.

```bash
multipass info eval-01
ssh eval-01
```

## Deploy and manage

From macOS, deploy committed application and infrastructure revisions with

```bash
bash infrastructure/sre/deploy.sh HEAD
bash infrastructure/sre/service.sh status
bash infrastructure/sre/service.sh logs
bash infrastructure/sre/service.sh stop
bash infrastructure/sre/service.sh start
```

The deploy script archives the selected application revision and takes Compose, Dockerfiles, Nginx configuration, and the guest deployment script from the infrastructure revision. The infrastructure revision defaults to `HEAD` and must include `infrastructure/sre`. For example, `bash infrastructure/sre/deploy.sh c00b6c6 HEAD` pairs the verified application revision with the current committed infrastructure. Releases under `/opt/loginguard/releases` record both `GIT_REVISION` and `INFRASTRUCTURE_REVISION`. The active release is linked at `/opt/loginguard/current`. The private environment file lives at `/opt/loginguard/shared/.env`, outside the release. Keep it with database backups. Rebuilding uses public container registries and Maven/npm downloads.

Open LoginGuard on port 8088 at the private IPv4 address shown by `multipass info eval-01`. Use the local demo account configured in Compose. Its password is stored in the private guest environment file.

For direct service commands inside the guest

```bash
sudo docker compose --env-file /opt/loginguard/shared/.env \\
  -f /opt/loginguard/current/infrastructure/sre/compose.yaml ps
sudo docker compose --env-file /opt/loginguard/shared/.env \\
  -f /opt/loginguard/current/infrastructure/sre/compose.yaml logs -f backend
```

Docker stores container logs in its local logging driver. Use Compose logs for application and database output, and `sudo journalctl -u docker -u ssh` for service logs.

## Recovery

```bash
multipass stop eval-01
multipass start eval-01
bash infrastructure/sre/ssh-config.sh
ssh eval-01
bash infrastructure/sre/service.sh status
```

Containers use `restart: unless-stopped`. If explicitly stopped, start them with `service.sh start`. For a failed deployment, inspect Compose status and logs. The revision files in `/opt/loginguard/current` identify the last release whose health wait succeeded. A later failed deployment may already have replaced containers. Before redeploying an older build, verify that the actual artifact can use the current database schema and authenticate every stored hash format against an isolated database. After Argon2id writes, this requires an Argon2id-capable artifact with Bouncy Castle. Defer rollback if compatibility is unverified. See the [password hashing and rollback guidance](README.md#password-hashing-and-rollback). Back up PostgreSQL before risky migrations using `docker compose exec -T postgres pg_dump -U loginguard loginguard` with the Compose arguments above. Never use `down --volumes` for routine recovery.

## Tools and limitations

`curl`, `wget`, and `jq` inspect HTTP and JSON. `git`, `vim`, and `tmux` support remote work. `htop`, `sar` (sysstat), and `iotop` inspect resource use. `ip`, `dig` (bind9-dnsutils), `tcpdump`, `traceroute`, and `nc` diagnose networking. `lsof` and `strace` inspect processes and system calls. Some diagnostics require sudo.

The guest uses NAT and is reachable from the Mac. Do not forward its ports to the internet. HTTP and the demo profile are for private EVAL use. IP addresses can change after a restart. Performance measurements include virtualization and host contention. The lab has no monitoring stack or automated backups.

## Verified deployment

The initial deployment uses Git revision `c00b6c67325abd3b93d6cfafb3c3e7f03c44e798`. ARM64 images, SSH, browser health, sign-in, account access and sign-out were verified. The same database user ID survived a Multipass stop/start cycle, and the application recovered without a manual service start.

The SSH deployment transport, backend HTTP health check, and PostgreSQL → backend → frontend startup gates were subsequently verified on `eval-01` with application revision `c00b6c6`. That deployment used the lab files from the working tree, so the evidence identifies the application revision only. The revised deployment script records both revisions on future releases.

For a fresh browser smoke test, open the deployed frontend, sign in, reload the protected account view, sign out, and confirm the account view requires sign-in again. The following separate HTTP smoke check exercises the same Nginx ingress from inside the guest.

```bash
ssh eval-01 'sudo python3 -' < infrastructure/sre/verify.py
```

The original UTM lab was shut down and retained when Multipass became the target. Its data remains in UTM. Multipass and UTM can consume substantial RAM if both run. The earlier setup also installed QEMU through Homebrew for disk conversion.
