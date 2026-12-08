import gc
import importlib.util
import time
from dataclasses import dataclass
from typing import Literal
from urllib.error import URLError
from urllib.request import urlopen

from app.schemas.producer import GpuCapabilitiesResponse


@dataclass(slots=True)
class VramMonitor:
    """Mede tempo real de execução e pico de VRAM na GPU CUDA, limpando o cache ao sair."""

    device: str
    elapsed_seconds: float = 0.0
    peak_vram_mb: float | None = None
    _start: float = 0.0
    _cuda_active: bool = False

    def __enter__(self) -> "VramMonitor":
        self._start = time.perf_counter()
        self._cuda_active = self.device.startswith("cuda")
        if self._cuda_active:
            try:
                import torch

                if torch.cuda.is_available():
                    torch.cuda.synchronize()
                    torch.cuda.reset_peak_memory_stats()
                else:
                    self._cuda_active = False
            except Exception:
                self._cuda_active = False
        return self

    def __exit__(self, exc_type, exc_val, exc_tb) -> None:
        if self._cuda_active:
            try:
                import torch

                torch.cuda.synchronize()
                peak_bytes = int(torch.cuda.max_memory_allocated())
                self.peak_vram_mb = round(peak_bytes / (1024 * 1024), 1)
                torch.cuda.empty_cache()
            except Exception:
                self.peak_vram_mb = None
        gc.collect()
        self.elapsed_seconds = round(time.perf_counter() - self._start, 2)


def probe_http_endpoint(url: str, timeout_seconds: float = 0.3) -> bool:
    """Verifica rapidamente se um serviço HTTP local opcional (ex.: ACE-Step) está ativo."""
    try:
        with urlopen(url, timeout=timeout_seconds) as response:
            return 200 <= response.status < 500
    except (URLError, OSError, ValueError):
        return False


def resolve_compute_device(preferred: Literal["auto", "cuda", "cpu"] = "auto") -> str:
    """Resolve 'cuda' quando solicitado/disponível ou retorna 'cpu' com segurança."""
    if preferred == "cpu":
        return "cpu"
    try:
        import torch

        has_cuda = bool(torch.cuda.is_available())
    except Exception:
        has_cuda = False

    if preferred == "cuda" and not has_cuda:
        return "cpu"
    return "cuda" if has_cuda else "cpu"


def _has_module(module_name: str) -> bool:
    try:
        return importlib.util.find_spec(module_name) is not None
    except ModuleNotFoundError:
        return False


def detect_gpu_capabilities(
    acestep_api_url: str = "http://127.0.0.1:8001",
    *,
    acestep_model_id: str = "Runware/acestep-v15-turbo-diffusers",
    probe_acestep: bool = False,
) -> GpuCapabilitiesResponse:
    """Detecta PyTorch, placa NVIDIA CUDA, VRAM disponível e motores de IA instalados."""
    torch_available = _has_module("torch")
    demucs_available = _has_module("demucs")
    musicgen_available = _has_module("transformers") and torch_available
    acestep_diffusers_available = (
        torch_available
        and _has_module("diffusers")
        and _has_module("diffusers.pipelines.ace_step")
    )
    acestep_server_available = _has_module("acestep")
    if probe_acestep:
        acestep_server_available = acestep_server_available or (
            probe_http_endpoint(f"{acestep_api_url.rstrip('/')}/health", 0.35)
            or probe_http_endpoint(f"{acestep_api_url.rstrip('/')}/docs", 0.35)
        )
    acestep_available = acestep_diffusers_available or acestep_server_available

    cuda_available = False
    cuda_version: str | None = None
    device_name: str | None = None
    vram_total_mb: int | None = None
    vram_free_mb: int | None = None

    if torch_available:
        try:
            import torch

            cuda_version = getattr(torch.version, "cuda", None)
            cuda_available = bool(torch.cuda.is_available())
            if cuda_available:
                device_name = str(torch.cuda.get_device_name(0))
                free_bytes, total_bytes = torch.cuda.mem_get_info(0)
                vram_total_mb = int(total_bytes // (1024 * 1024))
                vram_free_mb = int(free_bytes // (1024 * 1024))
        except Exception:
            cuda_available = False

    recommended: Literal["cuda", "cpu"] = "cuda" if cuda_available else "cpu"
    return GpuCapabilitiesResponse(
        torchAvailable=torch_available,
        cudaAvailable=cuda_available,
        cudaVersion=cuda_version,
        deviceName=device_name,
        vramTotalMb=vram_total_mb,
        vramFreeMb=vram_free_mb,
        demucsAvailable=demucs_available,
        musicgenAvailable=musicgen_available,
        acestepAvailable=acestep_available,
        acestepDiffusersAvailable=acestep_diffusers_available,
        acestepServerAvailable=acestep_server_available,
        acestepModelId=acestep_model_id,
        recommendedDevice=recommended,
        supportedModels=["htdemucs", "htdemucs_ft", "htdemucs_6s"],
    )
