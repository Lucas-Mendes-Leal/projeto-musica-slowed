"""Lançador local do SlowCore Studio (V3) para abrir Estúdio Web e Backend em 1 passo."""

from __future__ import annotations

import argparse
import os
import shutil
import socket
import subprocess
import time
import webbrowser
from datetime import datetime
from pathlib import Path
from urllib.error import URLError
from urllib.request import urlopen


def find_free_port(preferred: int, host: str = "127.0.0.1") -> int:
    """Usa a porta preferida quando livre ou solicita uma porta livre ao sistema."""
    if preferred > 0:
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as probe:
            try:
                probe.bind((host, preferred))
                return int(probe.getsockname()[1])
            except OSError:
                pass

    with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as fallback:
        fallback.bind((host, 0))
        return int(fallback.getsockname()[1])


def backup_sqlite_if_exists(
    db_path: Path,
    backup_dir: Path,
    *,
    keep_last: int = 10,
) -> Path | None:
    """Cria cópia de segurança do SQLite antes de aplicar migrações do Alembic."""
    if not db_path.is_file() or db_path.stat().st_size == 0:
        return None

    backup_dir.mkdir(parents=True, exist_ok=True)
    stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
    backup_path = backup_dir / f"studio-backup-{stamp}.sqlite"
    counter = 1
    while backup_path.exists():
        counter += 1
        backup_path = backup_dir / f"studio-backup-{stamp}-{counter}.sqlite"

    shutil.copy2(db_path, backup_path)

    existing = sorted(
        backup_dir.glob("studio-backup-*.sqlite"),
        key=lambda item: item.stat().st_mtime,
        reverse=True,
    )
    for stale in existing[keep_last:]:
        stale.unlink(missing_ok=True)

    return backup_path


def resolve_venv_python(backend_dir: Path) -> Path:
    """Retorna o executável Python da .venv do backend (Windows ou POSIX)."""
    win_py = backend_dir / ".venv" / "Scripts" / "python.exe"
    if win_py.is_file():
        return win_py
    posix_py = backend_dir / ".venv" / "bin" / "python"
    if posix_py.is_file():
        return posix_py
    raise FileNotFoundError(
        "Ambiente Python .venv do backend não encontrado em apps/studio/backend/.venv."
    )


def resolve_launch_mode(requested_mode: str, frontend_dist_dir: Path) -> str:
    """Escolhe 'prod' quando frontend/dist já está compilado no modo 'auto'."""
    if requested_mode == "auto":
        return "prod" if (frontend_dist_dir / "index.html").is_file() else "dev"
    return requested_mode


def run_migrations(venv_python: Path, backend_dir: Path, db_url: str) -> None:
    """Aplica migrações pendentes do Alembic no banco local antes de subir o servidor."""
    env = os.environ.copy()
    env["SLOWCORE_DATABASE_URL"] = db_url
    subprocess.run(
        [str(venv_python), "-m", "alembic", "upgrade", "head"],
        cwd=backend_dir,
        env=env,
        check=True,
    )


def is_studio_healthy(url: str, timeout_seconds: float = 0.8) -> bool:
    """Verifica rapidamente se uma instância anterior do SlowCore Studio já está respondendo."""
    try:
        with urlopen(url, timeout=timeout_seconds) as response:
            return response.status == 200
    except (URLError, OSError, ValueError):
        return False


def wait_for_health(url: str, timeout_seconds: float = 20.0) -> bool:
    """Aguarda a rota /api/health responder 200 antes de abrir o navegador."""
    deadline = time.monotonic() + timeout_seconds
    while time.monotonic() < deadline:
        if is_studio_healthy(url, timeout_seconds=1.5):
            return True
        time.sleep(0.25)
    return False


def parse_args(argv: list[str] | None = None) -> argparse.Namespace:
    """Interpreta parâmetros de linha de comando do lançador."""
    parser = argparse.ArgumentParser(
        description="Inicia o SlowCore Studio (Estúdio Web Local + Backend Python)."
    )
    parser.add_argument(
        "--mode",
        choices=("auto", "prod", "dev"),
        default="auto",
        help="auto usa build pronto (dist/) quando existir; dev sobe Vite com hot reload.",
    )
    parser.add_argument("--backend-port", type=int, default=8765)
    parser.add_argument("--frontend-port", type=int, default=5173)
    parser.add_argument(
        "--no-browser",
        action="store_true",
        help="Não abre o navegador automaticamente.",
    )
    parser.add_argument(
        "--reuse-running",
        action="store_true",
        help="Reutiliza instância já ativa na porta preferida e apenas abre o navegador.",
    )
    parser.add_argument(
        "--ponte-celular",
        action="store_true",
        help="Liga também a ponte do celular (gerar letra com IA no PC pela rede de casa).",
    )
    parser.add_argument(
        "--check-only",
        action="store_true",
        help="Verifica ambiente, portas e build sem iniciar os servidores.",
    )
    return parser.parse_args(argv)


def _terminate_processes(processes: list[subprocess.Popen[bytes] | subprocess.Popen[str]]) -> None:
    for proc in processes:
        if proc.poll() is None:
            proc.terminate()
    for proc in processes:
        if proc.poll() is None:
            try:
                proc.wait(timeout=5)
            except subprocess.TimeoutExpired:
                proc.kill()


def main(argv: list[str] | None = None) -> int:
    """Ponto de entrada do lançador 1-clique do SlowCore Studio."""
    args = parse_args(argv)
    repo_root = Path(__file__).resolve().parent
    backend_dir = repo_root / "apps" / "studio" / "backend"
    frontend_dir = repo_root / "apps" / "studio" / "frontend"
    frontend_dist_dir = frontend_dir / "dist"
    db_path = repo_root / "data" / "studio.sqlite"
    backup_dir = repo_root / "data" / "backups"

    try:
        venv_python = resolve_venv_python(backend_dir)
    except FileNotFoundError as exc:
        print(f"[ERRO] {exc}")
        print(
            "Crie o ambiente virtual antes com:\n"
            "  py -3.12 -m venv apps/studio/backend/.venv\n"
            '  apps\\studio\\backend\\.venv\\Scripts\\pip.exe install -e "apps/studio/backend[dev]"'
        )
        return 1

    launch_mode = resolve_launch_mode(args.mode, frontend_dist_dir)

    if args.reuse_running and not args.check_only:
        running_url = f"http://127.0.0.1:{args.backend_port}"
        if is_studio_healthy(f"{running_url}/api/health"):
            print(f"[Atalho] SlowCore Studio já está aberto em: {running_url}")
            if not args.no_browser:
                webbrowser.open(running_url)
            return 0

    backend_port = find_free_port(args.backend_port)

    if args.check_only:
        dist_ok = (frontend_dist_dir / "index.html").is_file()
        print("SlowCore Studio — Verificação do lançador:")
        print(f" - Python backend: {venv_python}")
        print(f" - Modo selecionado: {launch_mode} (dist compilado: {'sim' if dist_ok else 'não'})")
        print(f" - Porta disponível para API: {backend_port}")
        if launch_mode == "dev":
            print(f" - Porta disponível para Vite dev: {find_free_port(args.frontend_port)}")
        return 0

    backup_created = backup_sqlite_if_exists(db_path, backup_dir)
    if backup_created is not None:
        print(f"[Backup] Cópia de segurança salva em: {backup_created.relative_to(repo_root)}")

    db_url = f"sqlite:///{db_path.as_posix()}"
    print("[Banco] Verificando migrações SQLite...")
    run_migrations(venv_python, backend_dir, db_url)

    processes: list[subprocess.Popen[str]] = []
    backend_env = os.environ.copy()
    backend_env["SLOWCORE_DATABASE_URL"] = db_url

    print(f"[API] Iniciando FastAPI em http://127.0.0.1:{backend_port} ...")
    backend_proc = subprocess.Popen(
        [
            str(venv_python),
            "-m",
            "uvicorn",
            "app.main:app",
            "--host",
            "127.0.0.1",
            "--port",
            str(backend_port),
        ],
        cwd=backend_dir,
        env=backend_env,
        text=True,
    )
    processes.append(backend_proc)

    if args.ponte_celular:
        print("[Ponte] Ligando a ponte do celular (letra com IA)...")
        processes.append(
            subprocess.Popen(
                [str(venv_python), "-m", "app.lan_bridge"],
                cwd=backend_dir,
                env=backend_env,
                text=True,
            )
        )

    try:
        health_url = f"http://127.0.0.1:{backend_port}/api/health"
        if not wait_for_health(health_url):
            print("[ERRO] A API local demorou demais para responder em /api/health.")
            return 1

        studio_url = f"http://127.0.0.1:{backend_port}"

        if launch_mode == "dev":
            frontend_port = find_free_port(args.frontend_port)
            npm_exe = shutil.which("npm.cmd") or shutil.which("npm")
            if not npm_exe:
                print("[ERRO] npm não encontrado para rodar modo dev; compile com npm run build.")
                return 1
            fe_env = os.environ.copy()
            fe_env["VITE_API_TARGET"] = f"http://127.0.0.1:{backend_port}"
            print(f"[Frontend] Iniciando Vite dev em http://127.0.0.1:{frontend_port} ...")
            fe_proc = subprocess.Popen(
                [
                    npm_exe,
                    "run",
                    "dev",
                    "--",
                    "--host",
                    "127.0.0.1",
                    "--port",
                    str(frontend_port),
                    "--strictPort",
                ],
                cwd=frontend_dir,
                env=fe_env,
                text=True,
            )
            processes.append(fe_proc)
            studio_url = f"http://127.0.0.1:{frontend_port}"

        print(f"\nSlowCore Studio pronto em: {studio_url}")
        print("Pressione Ctrl+C para encerrar com segurança.\n")

        if not args.no_browser:
            webbrowser.open(studio_url)

        while True:
            for proc in processes:
                code = proc.poll()
                if code is not None:
                    return code
            time.sleep(0.5)
    except KeyboardInterrupt:
        print("\nEncerrando SlowCore Studio...")
        return 0
    finally:
        _terminate_processes(processes)


if __name__ == "__main__":
    raise SystemExit(main())
