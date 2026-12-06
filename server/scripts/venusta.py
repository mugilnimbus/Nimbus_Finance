#!/usr/bin/env python3
# /// script
# requires-python = ">=3.10"
# ///
"""Set up and run the Venusta server on Windows or Linux.

Run from the `server` folder:

    uv run scripts/venusta.py setup --tailscale            first setup, phone access over Tailscale
    uv run scripts/venusta.py setup --tailscale --inference  also start server AI (NVIDIA GPU)
    uv run scripts/venusta.py status                        containers, API, AI, address, backups
    uv run scripts/venusta.py address                       the phone server address
    uv run scripts/venusta.py dashboard                     open the owner dashboard
    uv run scripts/venusta.py add-model FILE.gguf           make a local model file selectable
    uv run scripts/venusta.py backup                        make a verified encrypted backup now
    uv run scripts/venusta.py copy-backup --to DIR          copy the latest verified backup off this computer
    uv run scripts/venusta.py restore-drill                 restore the latest backup into a throwaway database
    uv run scripts/venusta.py restore --from FILE           replace the live database with a backup, after a safety backup

Uses only the Python standard library.
"""

from __future__ import annotations

import argparse
import datetime
import getpass
import hashlib
import json
import os
import platform
import re
import secrets
import shlex
import shutil
import subprocess
import sys
import time
import urllib.error
import urllib.request
import uuid
import webbrowser
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
ENV_PATH = ROOT / ".env"
SECRETS = ROOT / ".secrets"
BACKUPS = ROOT / "data" / "backups"
WINDOWS = platform.system() == "Windows"

# Pinned images. setup writes them into .env, so a rerun after an update uses the new pins.
PINNED_IMAGES = {
    "POSTGRES_BASE_IMAGE": "alpine:3.23.3@sha256:25109184c71bdad752c8312a8623239686a9a2071e8825f20acb8f2198c3f659",
    "BACKUP_BASE_IMAGE": "alpine:3.23.3@sha256:25109184c71bdad752c8312a8623239686a9a2071e8825f20acb8f2198c3f659",
    "SERVER_BASE_IMAGE": "eclipse-temurin:17-jre-jammy@sha256:e17d77fb030dd4b642dc078d048a5fb9efcb3676ee20305d905949105a6ccd5a",
    "TAILSCALE_IMAGE": "tailscale/tailscale:stable@sha256:8c42c4574ab066384fcb72f69e086a2ff1dd3652eb6f56856cee34bcf0d2f680",
    "INFERENCE_IMAGE": "ghcr.io/ggml-org/llama.cpp:server-cuda-b10666@sha256:a2d04d1d1c2b2abe287fef9a22a3700a7fa20aec4c4ab56135e0099f38119848",
}
# Builds the server when this computer has no JDK 17.
BUILD_IMAGE = "eclipse-temurin:17-jdk-jammy@sha256:8fa8154a51eb54bcc7d2579576ed1003beeb81e1efd6b9b2e2bee92d3e42ece3"

# User IDs inside the containers that write to mounted folders (see docker-compose.yml and server/Dockerfile).
API_UID = 10001
INFERENCE_UID = 65532


class SetupError(Exception):
    """A problem the owner can fix; printed without a stack trace."""


# ---------- small helpers ----------

def say(text: str = "") -> None:
    print(text, flush=True)


def run(args: list[str], check: bool = True, capture: bool = False, env: dict | None = None) -> subprocess.CompletedProcess:
    result = subprocess.run(args, cwd=ROOT, text=True, capture_output=capture, env=env)
    if check and result.returncode != 0:
        # Docker ends errors with "Run 'docker … --help'"; the useful line is the one before it.
        lines = [line for line in (result.stderr or "").strip().splitlines() if line.strip() and not line.startswith("Run '")] if capture else []
        detail = lines[-1:]
        raise SetupError(f"Command failed: {' '.join(args[:4])} …" + (f"\n  {detail[0]}" if detail else ""))
    return result


def read_env() -> dict[str, str]:
    values: dict[str, str] = {}
    if ENV_PATH.exists():
        for line in ENV_PATH.read_text(encoding="utf-8").splitlines():
            if "=" in line and not line.lstrip().startswith("#"):
                key, value = line.split("=", 1)
                values[key.strip()] = value.strip()
    return values


def set_env_value(name: str, value: str) -> bool:
    """Sets NAME=value in .env, keeping every other line. Returns True when the file changed."""
    lines = ENV_PATH.read_text(encoding="utf-8").splitlines() if ENV_PATH.exists() else []
    replacement = f"{name}={value}"
    for index, line in enumerate(lines):
        if line.startswith(f"{name}="):
            if line == replacement:
                return False
            lines[index] = replacement
            break
    else:
        lines.append(replacement)
    ENV_PATH.write_text("\n".join(lines) + "\n", encoding="utf-8")
    return True


def use_docker_context() -> None:
    """Docker and Compose read DOCKER_CONTEXT, so every command goes to the engine chosen at setup."""
    context = read_env().get("VENUSTA_DOCKER_CONTEXT", "")
    if context:
        os.environ["DOCKER_CONTEXT"] = context


def api_port() -> int:
    return int(read_env().get("FINANCE_API_PORT", "8080") or "8080")


def api_url(path: str) -> str:
    return f"http://127.0.0.1:{api_port()}{path}"


def http_json(url: str, method: str = "GET", body: dict | None = None, headers: dict | None = None, timeout: float = 5) -> dict:
    data = json.dumps(body).encode() if body is not None else None
    request = urllib.request.Request(url, data=data, method=method, headers={"Content-Type": "application/json", **(headers or {})})
    with urllib.request.urlopen(request, timeout=timeout) as response:
        return json.loads(response.read().decode() or "{}")


def wait_for_api(seconds: int = 60) -> bool:
    for _ in range(seconds):
        try:
            if http_json(api_url("/health/ready"), timeout=2).get("status") == "ready":
                return True
        except (urllib.error.URLError, OSError, ValueError):
            pass
        time.sleep(1)
    return False


def compose(*args: str, profiles: list[str] | None = None, check: bool = True, capture: bool = False) -> subprocess.CompletedProcess:
    profile_args = [part for name in (profiles or []) for part in ("--profile", name)]
    return run(["docker", "compose", *profile_args, *args], check=check, capture=capture)


def sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for block in iter(lambda: handle.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()


def verified_backups() -> list[Path]:
    """Encrypted backups whose checksum file matches and that the backup service marked verified, newest first."""
    found = []
    for path in BACKUPS.glob("venusta-*.dump.gpg"):
        checksum = Path(f"{path}.sha256")
        if Path(f"{path}.verified").exists() and checksum.exists():
            expected = checksum.read_text().split()[0].lower() if checksum.read_text().split() else ""
            if expected and sha256(path) == expected:
                found.append(path)
    return sorted(found, key=lambda p: p.stat().st_mtime, reverse=True)


# ---------- prerequisites ----------

def check_docker(need_gpu: bool) -> None:
    if not shutil.which("docker"):
        raise SetupError("Install Docker, then run setup again. Windows: Docker Desktop. Linux: Docker Engine (docs.docker.com/engine/install).")
    info = run(["docker", "info", "--format", "{{json .}}"], check=False, capture=True)
    if info.returncode != 0:
        message = info.stderr.strip()
        if "permission denied" in message.lower():
            raise SetupError(
                "Your user cannot use Docker. Add it to the docker group, then log out and back in:\n"
                "  sudo usermod -aG docker $USER"
            )
        raise SetupError("Docker is not running. Start Docker Desktop (Windows) or the docker service (Linux), then run setup again.")
    details = json.loads(info.stdout)
    if details.get("OSType") != "linux":
        raise SetupError("Switch Docker to Linux containers, then run setup again.")
    if run(["docker", "compose", "version"], check=False, capture=True).returncode != 0:
        raise SetupError("Install the Docker Compose plugin, then run setup again.")
    if need_gpu and not WINDOWS:
        runtimes = details.get("Runtimes") or {}
        cdi = " ".join(device.get("ID", "") if isinstance(device, dict) else str(device) for device in details.get("DiscoveredDevices") or [])
        if "nvidia" not in runtimes and "nvidia.com/gpu" not in cdi:
            raise SetupError(
                "This Docker engine cannot give containers the NVIDIA GPU.\n"
                "  1. Install the NVIDIA Container Toolkit:  sudo apt-get install -y nvidia-container-toolkit\n"
                "  2. Register it with Docker:              sudo nvidia-ctk runtime configure --runtime=docker\n"
                "  3. Restart Docker:                       sudo systemctl restart docker\n"
                "Docker Desktop and the Docker snap cannot use NVIDIA GPUs on Linux. If you have Docker Engine as well,\n"
                "rerun setup with --docker-context default."
            )


def find_jdk17() -> Path | None:
    """A local JDK 17 home, or None. The server's Gradle build needs exactly Java 17."""
    exe = "java.exe" if WINDOWS else "java"
    candidates: list[Path] = []
    for root in (ROOT / ".tooling" / "jdk", ROOT.parent / ".tooling" / "jdk"):
        if root.is_dir():
            candidates += sorted(root.glob("jdk-17*"), reverse=True)
    if os.environ.get("JAVA_HOME"):
        candidates.append(Path(os.environ["JAVA_HOME"]))
    if WINDOWS:
        for base in (Path(os.environ.get("ProgramFiles", r"C:\Program Files")) / "Eclipse Adoptium", Path(os.environ.get("ProgramFiles", r"C:\Program Files")) / "Java"):
            if base.is_dir():
                candidates += sorted(base.glob("jdk-17*"), reverse=True)
    else:
        candidates += sorted(Path("/usr/lib/jvm").glob("*17*"), reverse=True)
    for home in candidates:
        java = home / "bin" / exe
        javac = home / "bin" / ("javac.exe" if WINDOWS else "javac")
        if not (java.exists() and javac.exists()):
            continue
        version = subprocess.run([str(java), "-version"], capture_output=True, text=True).stderr
        if re.search(r'version\s+"17[."]', version):
            return home
    return None


# ---------- setup steps ----------

def write_private(path: Path, value: str) -> None:
    path.write_text(value, encoding="utf-8")
    if not WINDOWS:
        # The folder is private to you; the file itself must be readable inside the containers.
        path.chmod(0o644)


def ensure_secrets(tailscale: bool, replace_tailscale_key: bool, tailscale_key: str) -> None:
    SECRETS.mkdir(exist_ok=True)
    if not WINDOWS:
        SECRETS.chmod(0o700)
    for name in ("postgres_password", "finance_admin_key", "backup_passphrase"):
        path = SECRETS / name
        if not path.exists() or not path.read_text().strip():
            write_private(path, secrets.token_urlsafe(32))
    key_path = SECRETS / "tailscale_auth_key"
    if tailscale_key:
        write_private(key_path, tailscale_key.strip())
    elif not key_path.exists():
        write_private(key_path, "")
    if tailscale and (replace_tailscale_key or not key_path.read_text().strip()):
        key = getpass.getpass("Paste the one-time Tailscale auth key (hidden): ").strip()
        if not key:
            raise SetupError("A Tailscale auth key is required for phone access.")
        write_private(key_path, key)


def prepare_env(docker_context: str | None) -> None:
    if not ENV_PATH.exists():
        shutil.copyfile(ROOT / ".env.example", ENV_PATH)
    for name, value in PINNED_IMAGES.items():
        set_env_value(name, value)
    if docker_context is not None:
        set_env_value("VENUSTA_DOCKER_CONTEXT", docker_context)
    revision = run(["git", "rev-parse", "--short=12", "HEAD"], check=False, capture=True).stdout.strip() if shutil.which("git") else ""
    if not revision:
        revision = "working-tree"
    elif run(["git", "status", "--porcelain"], check=False, capture=True).stdout.strip():
        revision += "-dirty"
    set_env_value("BUILD_REVISION", revision)
    set_env_value("BUILD_TIME", datetime.datetime.now(datetime.timezone.utc).isoformat(timespec="seconds"))


def prepare_folders() -> None:
    folders = [BACKUPS, ROOT / "models", ROOT / "data" / "inference", ROOT / "data" / "model-cache"]
    for folder in folders:
        folder.mkdir(parents=True, exist_ok=True)
    if WINDOWS:
        return
    # On Linux the containers see real file owners. The API writes the model settings, the engine
    # writes its cache, and the backup service (root without the capability to bypass file
    # permissions) writes backups, so each owns its folder. A short root container sets this without sudo.
    owners = {ROOT / "data" / "inference": API_UID, ROOT / "data" / "model-cache": INFERENCE_UID, BACKUPS: 0}
    for folder, uid in owners.items():
        if folder.stat().st_uid != uid:
            run(["docker", "run", "--rm", "-v", f"{folder}:/folder", PINNED_IMAGES["POSTGRES_BASE_IMAGE"],
                 "chown", f"{uid}:{uid}", "/folder"])


def build_server(skip_tests: bool) -> None:
    tasks = [":server:buildFatJar"] if skip_tests else [":server:test", ":server:buildFatJar"]
    jdk = find_jdk17()
    if jdk:
        say(f"Building the server with the JDK 17 at {jdk} …")
        env = {**os.environ, "JAVA_HOME": str(jdk), "PATH": str(jdk / "bin") + os.pathsep + os.environ["PATH"]}
        gradlew = ROOT / ("gradlew.bat" if WINDOWS else "gradlew")
        run([str(gradlew), *tasks, "--dependency-verification=strict"], env=env)
        return
    say("No JDK 17 found on this computer; building the server inside a JDK 17 container …")
    gradle_home = ROOT / "data" / "gradle-home"
    gradle_home.mkdir(parents=True, exist_ok=True)
    user = [] if WINDOWS else ["--user", f"{os.getuid()}:{os.getgid()}"]
    run(["docker", "run", "--rm", *user, "-v", f"{ROOT}:/work", "-v", f"{gradle_home}:/gradle-home",
         "-e", "GRADLE_USER_HOME=/gradle-home", "-e", "HOME=/gradle-home", "-w", "/work", BUILD_IMAGE,
         "sh", "./gradlew", *tasks, "--dependency-verification=strict", "--no-daemon"])


def server_address() -> str:
    """The phone address from the Tailscale sidecar; raises SetupError with the reason when not ready."""
    running = compose("ps", "--status", "running", "-q", "tailscale", profiles=["tailscale"], check=False, capture=True).stdout.strip()
    if not running:
        raise SetupError("The Tailscale server is not running. Run: uv run scripts/venusta.py setup --tailscale")
    # The sidecar's filesystem is read-only, so address its userspace socket directly.
    socket = ["tailscale", "--socket=/tmp/tailscaled.sock"]
    raw = compose("exec", "-T", "tailscale", *socket, "status", "--json", profiles=["tailscale"], check=False, capture=True).stdout.strip()
    if not raw:
        raise SetupError("Tailscale is starting or not signed in yet. Wait a few seconds and try again.")
    status = json.loads(raw)
    if status.get("BackendState") != "Running":
        raise SetupError(f"Tailscale is not ready (state: {status.get('BackendState')}). Check the auth key and the container logs.")
    dns_name = str((status.get("Self") or {}).get("DNSName", "")).strip().rstrip(".")
    if not dns_name:
        raise SetupError("Tailscale reported no MagicDNS name. Turn on MagicDNS and HTTPS certificates in the Tailscale admin console.")
    serve = compose("exec", "-T", "tailscale", *socket, "serve", "status", "--json", profiles=["tailscale"], check=False, capture=True).stdout.strip()
    if not serve or not json.loads(serve):
        raise SetupError("Tailscale is connected, but HTTPS is not ready. Turn on HTTPS certificates at "
                         "https://login.tailscale.com/admin/dns, then run setup --tailscale again.")
    return f"https://{dns_name}"


# ---------- commands ----------

def cmd_setup(args: argparse.Namespace) -> None:
    if args.docker_context is not None:
        os.environ["DOCKER_CONTEXT"] = args.docker_context
    else:
        use_docker_context()
    check_docker(need_gpu=args.inference)
    ensure_secrets(args.tailscale, args.replace_tailscale_key, args.tailscale_key)
    prepare_env(args.docker_context)
    prepare_folders()
    build_server(args.skip_tests)

    profiles = (["tailscale"] if args.tailscale else []) + (["inference"] if args.inference else [])
    say("Starting the containers …")
    compose("up", "-d", "--build", profiles=profiles)
    if args.tailscale:
        # Restart so a newly enabled HTTPS certificate setting applies even when nothing else changed.
        compose("restart", "tailscale", profiles=profiles)
    if not wait_for_api():
        raise SetupError("The containers started, but the API did not become ready. See: docker compose logs finance-api")

    say("")
    say("Venusta server setup completed.")
    say(f"API on this computer: {api_url('')}")
    if args.tailscale:
        address, reason = None, ""
        for _ in range(30):
            try:
                address = server_address()
                break
            except SetupError as error:
                reason = str(error)
                time.sleep(2)
        if not address:
            raise SetupError(f"The server runs on this computer, but phone HTTPS is not ready. {reason}")
        if set_env_value("PUBLIC_SERVER_URL", address):
            compose("up", "-d", "--force-recreate", "finance-api", profiles=profiles)
            if not wait_for_api():
                raise SetupError("The server address was found, but the API did not come back after the restart.")
        say(f"Phone server address: {address}")
    else:
        say("For phone access, run: uv run scripts/venusta.py setup --tailscale")
    say("Owner dashboard: uv run scripts/venusta.py dashboard")
    if args.inference:
        say("Server AI started. Choose a model in the dashboard (Models and inference); phone AI is ready once it loads.")
    else:
        say("For server AI (NVIDIA GPU), run setup again with --inference.")


def cmd_status(_: argparse.Namespace) -> None:
    use_docker_context()
    say("Venusta server containers")
    compose("ps", profiles=["tailscale", "inference"], check=False)
    say("")
    try:
        health = http_json(api_url("/health/ready"))
        say(f"API: {health.get('status')} (version {health.get('version')})")
    except (urllib.error.URLError, OSError, ValueError):
        say("API: unavailable")
    services = compose("ps", "--status", "running", "--services", profiles=["inference"], check=False, capture=True).stdout.split()
    if "venusta-inference" in services:
        raw = compose("exec", "-T", "finance-api", "wget", "-q", "-O", "-", "http://venusta-inference:8080/health", check=False, capture=True).stdout
        ready = '"ok"' in raw.replace(" ", "")
        say("Server AI: model engine ready" if ready else "Server AI: running; no model loaded yet")
    else:
        say("Server AI: not started (setup --inference)")
    try:
        say(f"Phone server address: {server_address()}")
    except SetupError as error:
        say(f"Phone server address: not available\n  {error}")
    latest = verified_backups()
    if latest:
        hours = (time.time() - latest[0].stat().st_mtime) / 3600
        say(f"Latest verified encrypted backup: {latest[0].name} ({latest[0].stat().st_size} bytes, {hours:.1f} hours old)")
    else:
        say("Latest verified encrypted backup: none")
    last_error = BACKUPS / ".last-error"
    if last_error.exists():
        say(f"Backup alert: the last automatic backup failed at {last_error.read_text().strip()}")


def cmd_address(_: argparse.Namespace) -> None:
    use_docker_context()
    say(server_address())


def cmd_dashboard(_: argparse.Namespace) -> None:
    key_path = SECRETS / "finance_admin_key"
    if not key_path.exists() or not key_path.read_text().strip():
        raise SetupError("Run setup first: uv run scripts/venusta.py setup")
    try:
        launch = http_json(api_url("/v1/dashboard/admin/launch"), "POST", {}, {"X-Admin-Key": key_path.read_text().strip()}, timeout=10)
    except (urllib.error.URLError, OSError) as error:
        raise SetupError(f"The API is not reachable on this computer ({error}). Check: uv run scripts/venusta.py status") from None
    # The one-use login token goes straight to the browser and is never printed.
    webbrowser.open(api_url(f"/dashboard#owner={urllib.request.quote(launch['token'], safe='')}"))
    say("The owner dashboard opened in your browser. Its one-use login link expires in 60 seconds.")


def cmd_add_model(args: argparse.Namespace) -> None:
    source = Path(args.file).expanduser().resolve()
    if not source.is_file() or source.suffix.lower() != ".gguf":
        raise SetupError("Give the path of a .gguf model file.")
    target = ROOT / "models" / source.name
    target.parent.mkdir(parents=True, exist_ok=True)
    if target.exists():
        say(f"{target.name} is already in the model library.")
        return
    try:
        os.link(source, target)  # A hard link uses no extra disk space; the original file stays where it is.
        say(f"Linked {source.name} into the model library (no copy).")
    except OSError:
        say(f"Copying {source.name} into the model library …")
        shutil.copy2(source, target)
    say("Select it in the dashboard: Models and inference.")


def cmd_backup(_: argparse.Namespace) -> None:
    use_docker_context()
    compose("run", "--rm", "--no-deps", "finance-backup", "--once")


def cmd_copy_backup(args: argparse.Namespace) -> None:
    destination = Path(args.to).expanduser().resolve() if args.to else None
    if destination is None:
        one_drive = os.environ.get("OneDrive")
        if not one_drive:
            raise SetupError("Pass --to with a protected folder on another device or an encrypted cloud drive.")
        destination = Path(one_drive) / "Venusta verified backups"
    if destination.is_relative_to(ROOT.parent):
        raise SetupError("The copy must be outside the Venusta repository.")
    latest = verified_backups()
    if not latest:
        raise SetupError("No verified backup is available to copy. Run: uv run scripts/venusta.py backup")
    source = latest[0]
    destination.mkdir(parents=True, exist_ok=True)
    for path in (source, Path(f"{source}.sha256"), Path(f"{source}.verified")):
        shutil.copy2(path, destination / path.name)
    if sha256(destination / source.name) != sha256(source):
        raise SetupError("The copied backup's checksum does not match.")
    say(f"Copied the verified encrypted backup to {destination / source.name}")
    say("The backup passphrase was not copied. Keep it separately.")


def cmd_restore_drill(_: argparse.Namespace) -> None:
    use_docker_context()
    candidates = list(BACKUPS.glob("venusta-*.dump.gpg"))
    candidates = [p for p in candidates if Path(f"{p}.verified").exists()]
    candidates += [p for p in BACKUPS.glob("venusta-*.dump.gz.enc") if p.stat().st_size > 1024]
    if not candidates:
        raise SetupError(f"No encrypted backup exists in {BACKUPS}")
    latest = max(candidates, key=lambda p: p.stat().st_mtime)
    database = compose("ps", "-q", "finance-db", capture=True).stdout.strip()
    if not database:
        raise SetupError("The Finance database container is not running.")
    network = run(["docker", "inspect", database, "--format", "{{range $name, $_ := .NetworkSettings.Networks}}{{$name}}{{end}}"], capture=True).stdout.strip()
    name = f"venusta-restore-drill-{uuid.uuid4().hex[:8]}"
    password = secrets.token_hex(32)
    try:
        # The project's own database image: already on this computer, and the same PostgreSQL as the live database.
        start = ('umask 077; printf %s "$DRILL_PASSWORD" > /tmp/drill-password; chown postgres /tmp/drill-password; '
                 'exec venusta-postgres-entrypoint postgres')
        run(["docker", "run", "--detach", "--rm", "--name", name, "--network", network,
             "--env", f"DRILL_PASSWORD={password}", "--env", "POSTGRES_USER=postgres", "--env", "POSTGRES_DB=postgres",
             "--env", "POSTGRES_PASSWORD_FILE=/tmp/drill-password", "--entrypoint", "sh", "venusta-postgres:17", "-c", start], capture=True)
        # Over TCP: the first start runs a socket-only setup server that would look ready too early.
        for _ in range(60):
            if run(["docker", "exec", name, "pg_isready", "-h", "127.0.0.1", "-U", "postgres"], check=False, capture=True).returncode == 0:
                break
            time.sleep(0.5)
        else:
            raise SetupError("The throwaway restore database did not start.")
        if latest.name.endswith(".gpg"):
            decrypt = ("export GNUPGHOME=/tmp/gnupg; mkdir -p -m 0700 $GNUPGHOME; gpg --batch --yes --pinentry-mode loopback "
                       f"--passphrase-file /run/secrets/backup_passphrase --decrypt /backups/{latest.name}")
        else:
            decrypt = f"openssl enc -d -aes-256-cbc -pbkdf2 -pass file:/run/secrets/backup_passphrase -in /backups/{latest.name} | gzip -d"
        restore = (f"export PGPASSWORD='{password}'; createdb -h {name} -U postgres venusta_restore && "
                   f"{decrypt} | pg_restore -h {name} -U postgres -d venusta_restore --no-owner --exit-on-error")
        compose("run", "--rm", "--no-deps", "--entrypoint", "sh", "finance-backup", "-c", restore)
        counts = run(["docker", "exec", name, "psql", "-U", "postgres", "-d", "venusta_restore", "-Atc",
                      "SELECT 'users='||count(*) FROM users UNION ALL SELECT 'groups='||count(*) FROM finance_groups "
                      "UNION ALL SELECT 'changes='||count(*) FROM change_log;"], capture=True).stdout
        say(f"Restore drill passed using {latest.name}")
        say(counts.strip())
    finally:
        run(["docker", "rm", "-f", name], check=False, capture=True)


def cmd_restore(args: argparse.Namespace) -> None:
    """Replaces the live database with a verified backup, after a safety backup of the live database."""
    use_docker_context()
    if args.source:
        source = Path(args.source).expanduser().resolve()
        if not source.is_file() or not source.name.endswith(".dump.gpg"):
            raise SetupError(f"{source} is not an encrypted Venusta backup (venusta-*.dump.gpg).")
        checksum = Path(f"{source}.sha256")
        if checksum.exists() and checksum.read_text().split()[0].lower() != sha256(source):
            raise SetupError(f"{source.name} does not match its checksum file. Use another copy.")
    else:
        latest = verified_backups()
        if not latest:
            raise SetupError("No verified backup exists. Pass --from with a backup file.")
        source = latest[0]
    if not compose("ps", "-q", "finance-db", capture=True).stdout.strip():
        raise SetupError("The Finance database container is not running. Start the server first: uv run scripts/venusta.py setup")

    say(f"This replaces every account, group and record on this server with the backup {source.name}.")
    say("Phones keep their own records and sync again after the restore. Changes made after that backup are lost from the server.")
    say("A safety backup of the live database is saved first.")
    answer = args.confirm if args.confirm is not None else (input("Type RESTORE to continue: ") if sys.stdin.isatty() else "")
    if answer.strip() != "RESTORE":
        say("Nothing changed.")
        return

    say("\nSaving a safety backup of the live database …")
    before = set(BACKUPS.glob("venusta-*.dump.gpg"))
    cmd_backup(args)
    safety = sorted(set(BACKUPS.glob("venusta-*.dump.gpg")) - before)
    if not safety:
        raise SetupError("The safety backup was not saved, so nothing was restored.")
    say(f"Safety backup: {safety[-1].name}")

    say("Stopping the API so nothing writes during the restore …")
    compose("stop", "finance-api")
    try:
        # A file outside the backup folder is mounted read-only; that folder belongs to the backup container.
        inside = source.parent == BACKUPS.resolve()
        mount = [] if inside else ["-v", f"{source}:/restore/{source.name}:ro"]
        container_path = f"/backups/{source.name}" if inside else f"/restore/{source.name}"
        decrypt = ("export GNUPGHOME=/tmp/gnupg; mkdir -p -m 0700 $GNUPGHOME; gpg --batch --yes --pinentry-mode loopback "
                   f"--passphrase-file /run/secrets/backup_passphrase --decrypt {shlex.quote(container_path)}")
        # One transaction: a failed restore leaves the live database as it was.
        # Streamed: the container's /tmp is too small to hold a large dump.
        restore = ('set -o pipefail; export PGPASSWORD="$(cat "$POSTGRES_PASSWORD_FILE")"; '
                   f"{decrypt} | pg_restore --clean --if-exists --no-owner --single-transaction --exit-on-error -d \"$PGDATABASE\"")
        result = compose("run", "--rm", "--no-deps", *mount, "--entrypoint", "sh", "finance-backup", "-c", restore, check=False)
        if result.returncode != 0:
            raise SetupError(f"The restore failed, so the live database was left as it was. The safety backup is {safety[-1].name}.")
    finally:
        say("Starting the API again …")
        compose("start", "finance-api", check=False)
        if not wait_for_api(120):
            say("The API did not become ready. Check: docker compose logs finance-api")
    counts = compose("exec", "-T", "finance-db", "psql", "-U", "venusta", "-d", "venusta", "-Atc",
                     "SELECT 'users='||count(*) FROM users UNION ALL SELECT 'groups='||count(*) FROM finance_groups "
                     "UNION ALL SELECT 'changes='||count(*) FROM change_log;", capture=True).stdout
    say(f"Restored {source.name}.")
    say(counts.strip())


def main() -> int:
    parser = argparse.ArgumentParser(prog="venusta.py", description="Set up and run the Venusta server on Windows or Linux.")
    commands = parser.add_subparsers(dest="command", required=True)

    setup = commands.add_parser("setup", help="create credentials, build, and start the server")
    setup.add_argument("--tailscale", action="store_true", help="start private phone access over Tailscale HTTPS")
    setup.add_argument("--inference", action="store_true", help="start the server AI engine (NVIDIA GPU)")
    setup.add_argument("--replace-tailscale-key", action="store_true", help="ask for a new Tailscale auth key")
    setup.add_argument("--tailscale-key", default="", help=argparse.SUPPRESS)
    setup.add_argument("--docker-context", help="Docker engine to use and remember, for example 'default' for Docker Engine on Linux")
    setup.add_argument("--skip-tests", action="store_true", help="build without running the server tests")
    setup.set_defaults(handler=cmd_setup)

    commands.add_parser("status", help="show containers, API, server AI, address and backups").set_defaults(handler=cmd_status)
    commands.add_parser("address", help="print the phone server address").set_defaults(handler=cmd_address)
    commands.add_parser("dashboard", help="open the owner dashboard").set_defaults(handler=cmd_dashboard)
    add_model = commands.add_parser("add-model", help="add a local .gguf model file to the model library")
    add_model.add_argument("file")
    add_model.set_defaults(handler=cmd_add_model)
    commands.add_parser("backup", help="make a verified encrypted backup now").set_defaults(handler=cmd_backup)
    copy_backup = commands.add_parser("copy-backup", help="copy the latest verified backup to another place")
    copy_backup.add_argument("--to", help="destination folder outside this repository")
    copy_backup.set_defaults(handler=cmd_copy_backup)
    commands.add_parser("restore-drill", help="restore the latest backup into a throwaway database").set_defaults(handler=cmd_restore_drill)
    restore = commands.add_parser("restore", help="replace the live database with a backup, after a safety backup")
    restore.add_argument("--from", dest="source", help="a venusta-*.dump.gpg file; the latest verified backup when left out")
    restore.add_argument("--confirm", help=argparse.SUPPRESS)
    restore.set_defaults(handler=cmd_restore)

    args = parser.parse_args()
    try:
        args.handler(args)
    except SetupError as error:
        print(f"\n{error}", file=sys.stderr)
        return 1
    except KeyboardInterrupt:
        return 130
    return 0


if __name__ == "__main__":
    sys.exit(main())
