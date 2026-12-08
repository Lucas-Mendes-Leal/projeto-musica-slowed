import json
import math
import subprocess
import wave
from pathlib import Path

import numpy as np
import soundfile as sf
from fastapi.testclient import TestClient

from app.dsp.analyzer import analyze_audio
from app.dsp.auto_bpm import compute_auto_settings
from app.dsp.ffmpeg_tools import decode_audio_stereo, has_rubberband_filter, probe_audio_file
from app.dsp.pipeline import process_audio_file
from app.schemas.audio_presets import AudioSettings, PresetId, load_official_presets
from tests.conftest import REPO_ROOT


def _write_stereo_wav(path: Path, samples_l: np.ndarray, sample_rate: int = 44100) -> Path:
    stereo = np.column_stack([samples_l, samples_l]).astype(np.float32)
    sf.write(str(path), stereo, sample_rate, subtype="PCM_16", format="WAV")
    return path


def _make_sine_wav(
    path: Path,
    freq: float = 440.0,
    duration: float = 2.0,
    sr: int = 44100,
    amplitude: float = 0.35,
) -> Path:
    t = np.arange(int(duration * sr), dtype=np.float32) / float(sr)
    signal = amplitude * np.sin(2.0 * math.pi * freq * t)
    return _write_stereo_wav(path, signal, sample_rate=sr)


def _make_silence_wav(path: Path, duration: float = 2.0, sr: int = 44100) -> Path:
    signal = np.zeros(int(duration * sr), dtype=np.float32)
    return _write_stereo_wav(path, signal, sample_rate=sr)


def _make_beat_track_wav(
    path: Path,
    bpm: float = 120.0,
    duration: float = 8.0,
    sr: int = 44100,
) -> Path:
    total_samples = int(duration * sr)
    signal = np.zeros(total_samples, dtype=np.float32)
    beat_interval = 60.0 / bpm
    pulse_len = int(0.18 * sr)
    t_pulse = np.arange(pulse_len, dtype=np.float32) / float(sr)

    # Bumbo percussivo com decaimento exponencial e clique nítido no ataque
    kick = (
        0.70 * np.sin(2.0 * math.pi * 65.0 * t_pulse) * np.exp(-26.0 * t_pulse)
        + 0.25 * np.sin(2.0 * math.pi * 1200.0 * t_pulse) * np.exp(-75.0 * t_pulse)
    )

    beat_time = 0.05
    while beat_time + 0.18 < duration:
        idx = int(beat_time * sr)
        end = min(total_samples, idx + pulse_len)
        signal[idx:end] += kick[: end - idx]
        beat_time += beat_interval

    # Base harmônica suave para manter corpo contínuo entre os bumbos
    t_all = np.arange(total_samples, dtype=np.float32) / float(sr)
    signal += 0.06 * np.sin(2.0 * math.pi * 220.0 * t_all)
    signal = np.clip(signal, -0.95, 0.95).astype(np.float32)
    return _write_stereo_wav(path, signal, sample_rate=sr)


def _preset_settings(preset_id: PresetId, **overrides: object) -> AudioSettings:
    presets = {item.id: item.settings for item in load_official_presets()}
    base = presets["normal"] if preset_id == "custom" else presets[preset_id]
    data = base.model_dump(by_alias=True)
    data["presetId"] = preset_id
    if preset_id == "custom":
        data["enabled"] = True
    data.update(overrides)
    return AudioSettings.model_validate(data)


def test_analyze_detects_bpm_on_synthetic_beat_track_and_none_on_silence(tmp_path: Path) -> None:
    beat_path = _make_beat_track_wav(tmp_path / "beat-120.wav", bpm=120.0, duration=8.0)
    beat_audio, sr = decode_audio_stereo(beat_path)
    beat_analysis = analyze_audio(beat_audio, sr)

    assert beat_analysis.detected_bpm is not None
    assert 115.0 <= beat_analysis.detected_bpm <= 125.0
    assert beat_analysis.energy_rms > 0.01
    assert beat_analysis.brightness_hz > 0.0
    assert beat_analysis.integrated_lufs is not None

    sine_path = _make_sine_wav(tmp_path / "sine-440.wav", freq=440.0, duration=2.0)
    sine_audio, sine_sr = decode_audio_stereo(sine_path)
    sine_analysis = analyze_audio(sine_audio, sine_sr)
    assert sine_analysis.detected_bpm is None

    silence_path = _make_silence_wav(tmp_path / "silence.wav", duration=2.0)
    silence_audio, silence_sr = decode_audio_stereo(silence_path)
    silence_analysis = analyze_audio(silence_audio, silence_sr)
    assert silence_analysis.detected_bpm is None
    assert silence_analysis.energy_label == "calma"
    assert silence_analysis.integrated_lufs is None


def test_auto_bpm_parity_cross_runtime_typescript_and_python() -> None:
    preset_ids: list[PresetId] = [
        "normal",
        "slowed-reverb",
        "super-slowed",
        "ultra-slowed",
        "daycore",
        "nightcore",
        "sped-up",
        "lofi",
        "8d-audio",
    ]
    test_bpms: list[float | None] = [None, 72, 105, 130, 160]

    ts_cases = [{"presetId": pid, "bpm": bpm} for pid in preset_ids for bpm in test_bpms]
    node_script = """
import { computeAutoSettings } from './packages/audio-presets/dist/index.js';
const chunks = [];
for await (const chunk of process.stdin) chunks.push(chunk);
const cases = JSON.parse(Buffer.concat(chunks).toString('utf8'));
const results = cases.map((item) => computeAutoSettings(item.presetId, item.bpm));
console.log(JSON.stringify(results));
""".strip()

    node_proc = subprocess.run(
        ["node", "--input-type=module", "-e", node_script],
        cwd=REPO_ROOT,
        input=json.dumps(ts_cases),
        capture_output=True,
        text=True,
        check=True,
    )
    ts_results = json.loads(node_proc.stdout)

    for case, ts_rec in zip(ts_cases, ts_results, strict=True):
        py_rec = compute_auto_settings(case["presetId"], case["bpm"]).model_dump(by_alias=True)
        assert py_rec == ts_rec


def test_bypass_preserves_wav_header_duration_and_signal(tmp_path: Path) -> None:
    source = _make_sine_wav(tmp_path / "source.wav", freq=440.0, duration=2.0, amplitude=0.35)
    out = tmp_path / "bypass.wav"
    settings = _preset_settings("normal")

    result = process_audio_file(source, out, settings, output_format="wav", mode="manual")
    assert result.time_pitch_engine == "bypass"
    assert result.tail_seconds == 0.0
    assert abs(result.output_duration_seconds - 2.0) < 0.02
    assert result.output_peak <= 1.0
    assert result.clipped is False

    with wave.open(str(out), "rb") as wav_file:
        assert wav_file.getnchannels() == 2
        assert wav_file.getframerate() == 44100
        assert wav_file.getsampwidth() == 2

    in_audio, _ = decode_audio_stereo(source)
    out_audio, _ = decode_audio_stereo(out)
    correlation = float(np.corrcoef(in_audio[0], out_audio[0])[0, 1])
    assert correlation > 0.999


def test_slowed_reverb_varispeed_duration_lufs_and_no_clipping(tmp_path: Path) -> None:
    source = _make_sine_wav(tmp_path / "source.wav", freq=440.0, duration=2.0, amplitude=0.20)
    out = tmp_path / "slowed.wav"
    settings = _preset_settings(
        "slowed-reverb",
        speed=0.80,
        preservePitch=False,
        reverbRoom="hall",
        reverbWet=0.36,
    )

    result = process_audio_file(
        source,
        out,
        settings,
        output_format="wav",
        mode="manual",
        target_lufs=-14.0,
    )
    assert result.time_pitch_engine == "ffmpeg-varispeed"
    assert result.tail_seconds == 1.8
    expected_duration = (2.0 / 0.80) + 1.8
    assert abs(result.output_duration_seconds - expected_duration) <= 0.15
    assert result.output_peak <= 1.0
    assert result.clipped is False
    assert result.output_lufs is not None
    assert -16.5 <= result.output_lufs <= -11.5


def test_independent_time_and_pitch_uses_rubberband(tmp_path: Path) -> None:
    source = _make_sine_wav(tmp_path / "pitch-in.wav", freq=440.0, duration=2.0, amplitude=0.25)
    out = tmp_path / "pitch-out.wav"
    settings = _preset_settings(
        "custom",
        enabled=True,
        speed=1.20,
        preservePitch=True,
        pitchSemitones=2.0,
        reverbRoom="none",
        reverbWet=0.0,
        lowPassHz=20000,
    )

    result = process_audio_file(source, out, settings, output_format="wav", mode="manual")
    expected_engine = (
        "ffmpeg-rubberband" if has_rubberband_filter() else "pedalboard-rubberband"
    )
    assert result.time_pitch_engine == expected_engine
    assert abs(result.output_duration_seconds - (2.0 / 1.20)) <= 0.15
    assert result.output_peak <= 1.0

    # Confirma por FFT na região central que o tom subiu +2 semitons (~493.88 Hz)
    rendered, sr = decode_audio_stereo(out)
    center = rendered[0, int(0.4 * sr) : int(1.2 * sr)]
    windowed = center * np.hanning(center.size)
    spectrum = np.abs(np.fft.rfft(windowed))
    freqs = np.fft.rfftfreq(windowed.size, d=1.0 / sr)
    peak_freq = float(freqs[int(np.argmax(spectrum))])
    expected_freq = 440.0 * (2.0 ** (2.0 / 12.0))
    assert abs(peak_freq - expected_freq) <= 12.0


def test_nightcore_auto_mode_on_beat_track_applies_anti_aliasing(tmp_path: Path) -> None:
    source = _make_beat_track_wav(tmp_path / "beat-120.wav", bpm=120.0, duration=6.0)
    out = tmp_path / "nightcore-auto.wav"
    settings = _preset_settings("nightcore")

    result = process_audio_file(source, out, settings, output_format="wav", mode="auto")
    assert result.auto_recommendation is not None
    assert result.auto_recommendation.recommended_speed > 1.15
    assert result.effective_settings.low_pass_hz <= 16000.0
    assert result.output_peak <= 1.0
    assert result.clipped is False


def test_bass_boost_limiter_prevents_clipping_on_hot_signal(tmp_path: Path) -> None:
    source = _make_sine_wav(tmp_path / "hot-bass.wav", freq=100.0, duration=2.0, amplitude=0.95)
    out = tmp_path / "bass-limited.wav"
    settings = _preset_settings(
        "bass-boost",
        bassBoostDb=10.0,
        saturation=0.2,
    )

    result = process_audio_file(source, out, settings, output_format="wav", mode="manual")
    assert result.output_peak <= 1.0
    assert result.clipped is False


def test_8d_audio_creates_stereo_separation(tmp_path: Path) -> None:
    source = _make_sine_wav(tmp_path / "mono-like.wav", freq=440.0, duration=4.0, amplitude=0.25)
    out = tmp_path / "8d.wav"
    settings = _preset_settings("8d-audio", pan8dEnabled=True, pan8dRateHz=0.25)

    result = process_audio_file(source, out, settings, output_format="wav", mode="manual")
    rendered, _ = decode_audio_stereo(out)
    max_channel_diff = float(np.max(np.abs(rendered[0] - rendered[1])))
    assert max_channel_diff > 0.05
    assert result.output_peak <= 1.0


def test_export_flac_and_mp3_320kbps(tmp_path: Path) -> None:
    source = _make_sine_wav(tmp_path / "master.wav", freq=330.0, duration=2.0, amplitude=0.25)
    settings = _preset_settings("sped-up")

    flac_out = tmp_path / "exportado.flac"
    flac_result = process_audio_file(source, flac_out, settings, output_format="flac")
    assert flac_out.is_file() and flac_out.stat().st_size > 0
    flac_info = probe_audio_file(flac_out)
    assert flac_result.output_format == "flac"
    assert flac_info["sample_rate"] == 44100
    assert flac_info["channels"] == 2

    mp3_out = tmp_path / "exportado.mp3"
    mp3_result = process_audio_file(source, mp3_out, settings, output_format="mp3")
    assert mp3_out.is_file() and mp3_out.stat().st_size > 0
    mp3_info = probe_audio_file(mp3_out)
    assert mp3_result.output_format == "mp3"
    assert mp3_info["sample_rate"] == 44100
    assert mp3_info["channels"] == 2


def test_dsp_rest_endpoints_happy_path_and_404(client: TestClient, tmp_path: Path) -> None:
    caps = client.get("/api/dsp/capabilities")
    assert caps.status_code == 200
    caps_data = caps.json()
    assert caps_data["ffmpegAvailable"] is True
    assert caps_data["ffprobeAvailable"] is True
    assert caps_data["rubberbandAvailable"] is True
    assert caps_data["targetLufsDefault"] == -14.0
    assert {"wav", "flac", "mp3"} <= set(caps_data["supportedFormats"])

    missing_analyze = client.post(
        "/api/dsp/analyze",
        json={"sourcePath": str(tmp_path / "nao-existe.wav")},
    )
    assert missing_analyze.status_code == 404

    beat_path = _make_beat_track_wav(tmp_path / "api-beat.wav", bpm=120.0, duration=6.0)
    analyze_resp = client.post("/api/dsp/analyze", json={"sourcePath": str(beat_path)})
    assert analyze_resp.status_code == 200
    analyzed = analyze_resp.json()
    assert 115.0 <= analyzed["detectedBpm"] <= 125.0

    auto_resp = client.post(
        "/api/dsp/auto-settings",
        json={"presetId": "slowed-reverb", "detectedBpm": analyzed["detectedBpm"]},
    )
    assert auto_resp.status_code == 200
    auto_data = auto_resp.json()
    assert auto_data["settings"]["presetId"] == "slowed-reverb"
    assert 0.78 <= auto_data["recommendedSpeed"] <= 0.90

    render_out = tmp_path / "api-rendered.wav"
    render_resp = client.post(
        "/api/dsp/render",
        json={
            "sourcePath": str(beat_path),
            "outputPath": str(render_out),
            "mode": "auto",
            "settings": _preset_settings("slowed-reverb").model_dump(by_alias=True),
            "outputFormat": "wav",
            "targetLufs": -14.0,
        },
    )
    assert render_resp.status_code == 200
    rendered = render_resp.json()
    assert rendered["outputFormat"] == "wav"
    assert rendered["clipped"] is False
    assert render_out.is_file()
