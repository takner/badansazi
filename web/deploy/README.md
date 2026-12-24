# Deployment and recovery

Run one instance behind one TLS-terminating Traefik proxy. Only the proxy
should be able to reach the container. It must append the peer address to
X-Forwarded-For. Keep request headers, cookies and bodies out of proxy logs.
Use a private, local filesystem for the named volume.

From this directory copy `.env.example` to `.env` and fill in the four values.
Use the DNS host alone, without a scheme or trailing slash. Use BuildKit so
the Dockerfile-specific context exclusions apply. Supply prebuilt Kotlin/JS
output in `web/core` before building the client. When `web/app/package.json`
exists the frontend stage runs its locked install and build. Until then the
image serves a Persian placeholder.

```sh
docker compose config -q
docker compose up -d --build --wait
docker compose exec -it body node dist/set-password.js
```

Type the password twice at the hidden prompts. Setting it ends every login.
No password belongs in the environment, a command line or a file.

## Restore a server snapshot

This replaces all synced rows and transaction history. Export current data
first if needed. Pause sync on all devices. List snapshots and choose a real
filename in place of YYYY-MM-DD.sqlite. Stop the server before restoring.

```sh
docker compose exec body ls /data/backups
docker compose stop body
docker compose run --rm body node dist/restore.js YYYY-MM-DD.sqlite
docker compose start body
```

Check that restore succeeded before restarting. An invalid file or failed
transaction leaves the previous database intact. The current password and
VAPID keys stay in place. A new volume needs password setup. Sign in again,
rebuild local state from cursor zero and review pending outboxes before sync.

## Isolated image check

From the repository root with BuildKit and Compose, build the image and run
the smoke test. It uses a disposable project with no network, verifies the
health check, interactive login and sync, then stops the service, runs the
restore command and removes the test volume.

```sh
docker build -f web/deploy/Dockerfile -t body-w2:test .
node web/server/test/image.mjs
```
