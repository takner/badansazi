# Deployment and recovery

Run one instance behind one TLS-terminating Traefik proxy. Only the proxy
should be able to reach the container. It must append the peer address to
X-Forwarded-For. Keep request headers, cookies and bodies out of proxy logs.
Use a private, local filesystem for the named volume.

## Build from a clean checkout

Start in the repository root. Use JDK 21, the project's Android SDK, Node 26
with npm, Python 3 and Docker. The Gradle task produces both required local
artifacts. The image build uses only these two files from build directories.
The Python stage generates the Persian text, theme, icons, font and licensed
media from checked-in Android assets. The Node stage builds the production
app and precaches the hashed WebAssembly URL in the service worker.

```sh
export JAVA_HOME="$HOME/.local/opt/jdk-21" ANDROID_HOME="$HOME/Android/Sdk"
./gradlew :web:core:browserBundle
test -s web/core/build/dist/core.mjs
test -s web/core/build/dist/sql-wasm-browser.wasm
bash web/deploy/build.sh -t body-w4:test
node web/server/test/image.mjs
```

The build script streams the allowlist in `web/deploy/Dockerfile.dockerignore` on both builders. BuildKit also reads it directly for Compose builds.
The smoke test uses a disposable Compose project with no network. It checks
the production shell and compiles the shipped WebAssembly module, tests
hidden password entry, login and sync, restores a snapshot and removes its
test volume. A missing frontend or core is a build failure.

## Configure the service

From `web/deploy` copy `.env.example` to `.env` and fill in the four values.
Use the DNS host alone, without a scheme or trailing slash.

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
