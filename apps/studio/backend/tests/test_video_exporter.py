import subprocess
from pathlib import Path

import numpy as np
import pytest
from fastapi.testclient import TestClient

from app.dsp.ffmpeg_tools import decode_audio_stereo, resolve_binary
from app.dsp.video_exporter import export_youtube_video, generate_youtube_copy, probe_video_file
from app.main import create_app
from tests.conftest import run_alembic
from tests.test_batch_and_metadata import _make_synthetic_png, _make_tagged_audio_with_cover
from tests.test_dsp_pipeline import _make_sine_wav


def _make_animated_gif(output_path: Path) -> Path:
    """Gera um GIF animado curto (2 frames = 0.4s) via FFmpeg para testar loop em MP4."""
    ffmpeg = resolve_binary("ffmpeg")
    subprocess.run(
        [
            ffmpeg,
            "-y",
            "-f",
            "lavfi",
            "-i",
            "color=c=0x8B5CF6:s=160x160:r=5:d=0.4,geq=r='if(mod(T*5,2),220,90)':g='60':b='246'",
            "-loop",
            "0",
            str(output_path),
        ],
        capture_output=True,
        encoding="utf-8",
        check=True,
    )
    return output_path


def test_generate_youtube_copy_formats_title_credits_and_limits_length() -> None:
    copy_slowed = generate_youtube_copy(
        title="Midnight Drive",
        artist="SlowCore Lab",
        preset_id="slowed-reverb",
        speed=0.84,
    )
    assert copy_slowed.suggested_title == "SlowCore Lab - Midnight Drive (Slowed + Reverb)"
    assert "Créditos da obra original:" in copy_slowed.suggested_description
    assert "SlowCore Lab" in copy_slowed.suggested_description
    assert "0.84x" in copy_slowed.suggested_description
    assert "#slowed" in copy_slowed.suggested_description

    no_dup = generate_youtube_copy(
        title="Aura (Slowed + Reverb)",
        artist=None,
        preset_id="slowed-reverb",
    )
    assert no_dup.suggested_title == "Aura (Slowed + Reverb)"

    long_copy = generate_youtube_copy(
        title="X" * 110,
        artist="Artista Muito Longo",
        preset_id="nightcore",
        include_hashtags=True,
    )
    assert len(long_copy.suggested_title) <= 100
    assert "#nightcore" in long_copy.suggested_description


def test_export_youtube_mp4_1080p_with_png_cover_and_waveform(tmp_path: Path) -> None:
    audio_path = _make_sine_wav(tmp_path / "audio.wav", freq=440.0, duration=2.0, amplitude=0.30)
    cover_path = _make_synthetic_png(tmp_path / "capa.png", width=256, height=256)
    out_mp4 = tmp_path / "video-png-1080p.mp4"

    result = export_youtube_video(
        audio_path=audio_path,
        output_path=out_mp4,
        visual_path=cover_path,
        title="Horizonte (Teste)",
        artist="SlowCore Lab",
        preset_id="slowed-reverb",
        wave_style="cline",
        wave_color="#8B5CF6",
        blur_sigma=20.0,
        show_waveform=True,
        fps=30,
    )

    assert out_mp4.is_file() and result.file_size_bytes > 0
    assert result.used_cover_source == "uploaded"
    assert result.width == 1920
    assert result.height == 1080
    assert result.fps == 30
    assert result.video_codec == "h264"
    assert result.pixel_format == "yuv420p"
    assert result.audio_codec == "aac"
    assert result.audio_bitrate_kbps is not None and result.audio_bitrate_kbps >= 250
    assert abs(result.duration_seconds - 2.0) <= 0.15

    probed = probe_video_file(out_mp4)
    assert probed["width"] == 1920
    assert probed["height"] == 1080
    assert probed["video_codec"] == "h264"
    assert probed["audio_codec"] == "aac"


def test_export_youtube_mp4_1080p_loops_short_animated_gif(tmp_path: Path) -> None:
    audio_path = _make_sine_wav(tmp_path / "audio-2s.wav", freq=330.0, duration=2.0, amplitude=0.25)
    gif_path = _make_animated_gif(tmp_path / "loop.gif")
    out_mp4 = tmp_path / "video-gif-1080p.mp4"

    result = export_youtube_video(
        audio_path=audio_path,
        output_path=out_mp4,
        visual_path=gif_path,
        title="Loop Nightcore",
        artist="Lab",
        preset_id="nightcore",
        wave_style="line",
        wave_color="#06B6D4",
        show_waveform=True,
        fps=24,
    )

    assert out_mp4.is_file()
    assert result.used_cover_source == "uploaded"
    assert result.width == 1920
    assert result.height == 1080
    assert result.video_codec == "h264"
    assert result.audio_codec == "aac"
    # Garante que o loop do GIF (0.4s) cobriu toda a duração do áudio (~2.0s)
    assert result.duration_seconds >= 1.85


def test_export_youtube_mp4_uses_embedded_mp3_cover_and_dark_fallback(tmp_path: Path) -> None:
    mp3_with_cover = _make_tagged_audio_with_cover(
        tmp_path / "com-capa.mp3",
        fmt="mp3",
        title="Com Capa MP3",
        artist="Artista Capa",
        album="Album",
        duration=1.5,
    )
    out_embedded = tmp_path / "embedded.mp4"
    res_embedded = export_youtube_video(
        audio_path=mp3_with_cover,
        output_path=out_embedded,
        preset_id="slowed-reverb",
    )
    assert res_embedded.used_cover_source == "embedded"
    assert res_embedded.width == 1920 and res_embedded.height == 1080

    wav_no_cover = _make_sine_wav(tmp_path / "sem-capa.wav", duration=1.5)
    out_fallback = tmp_path / "fallback.mp4"
    res_fallback = export_youtube_video(
        audio_path=wav_no_cover,
        output_path=out_fallback,
        title="Sem Capa WAV",
        preset_id="daycore",
        show_waveform=False,
    )
    assert res_fallback.used_cover_source == "fallback"
    assert res_fallback.width == 1920 and res_fallback.height == 1080
    assert res_fallback.video_codec == "h264"
    assert res_fallback.audio_codec == "aac"


def test_video_rest_endpoints_upload_copy_export_and_errors(
    tmp_path: Path,
    monkeypatch: pytest.MonkeyPatch,
) -> None:
    uploads_dir = tmp_path / "uploads"
    outputs_dir = tmp_path / "outputs"
    db_file = tmp_path / "video.sqlite"
    db_url = f"sqlite:///{db_file.as_posix()}"

    monkeypatch.setenv("SLOWCORE_UPLOADS_DIR", str(uploads_dir))
    monkeypatch.setenv("SLOWCORE_OUTPUTS_DIR", str(outputs_dir))
    run_alembic(db_url, "head")

    source_wav = _make_sine_wav(tmp_path / "faixa-video.wav", duration=1.6)
    cover_png = _make_synthetic_png(tmp_path / "visual.png")

    app = create_app(database_url=db_url)
    with TestClient(app) as client:
        copy_resp = client.post(
            "/api/video/metadata-copy",
            json={
                "title": "Sunset Echo",
                "artist": "SlowCore",
                "presetId": "slowed-reverb",
                "speed": 0.85,
            },
        )
        assert copy_resp.status_code == 200
        assert copy_resp.json()["suggestedTitle"] == "SlowCore - Sunset Echo (Slowed + Reverb)"

        bad_visual = client.post(
            "/api/video/upload-visual",
            files={"file": ("virus.exe", b"nope", "application/octet-stream")},
        )
        assert bad_visual.status_code == 422

        with cover_png.open("rb") as vh:
            vis_resp = client.post(
                "/api/video/upload-visual",
                files={"file": ("visual.png", vh, "image/png")},
            )
        assert vis_resp.status_code == 201
        visual = vis_resp.json()
        assert visual["isGif"] is False
        assert client.get(visual["previewUrl"]).status_code == 200

        with source_wav.open("rb") as ah:
            up_resp = client.post(
                "/api/tracks/upload",
                files={"file": ("faixa-video.wav", ah, "audio/wav")},
            )
        assert up_resp.status_code == 201
        track_id = up_resp.json()["id"]

        missing_resp = client.post(
            "/api/video/export",
            json={"trackId": "nao-existe", "presetId": "slowed-reverb"},
        )
        assert missing_resp.status_code == 404

        export_resp = client.post(
            "/api/video/export",
            json={
                "trackId": track_id,
                "visualPath": visual["visualPath"],
                "title": "Sunset Echo",
                "artist": "SlowCore",
                "presetId": "slowed-reverb",
                "waveStyle": "cline",
                "waveColor": "#8B5CF6",
                "blurSigma": 24,
                "showWaveform": True,
                "fps": 30,
            },
        )
        assert export_resp.status_code == 200
        exported = export_resp.json()
        assert exported["width"] == 1920
        assert exported["height"] == 1080
        assert exported["videoCodec"] == "h264"
        assert exported["audioCodec"] == "aac"
        assert exported["usedCoverSource"] == "uploaded"
        assert Path(exported["outputPath"]).parent == outputs_dir
        assert Path(exported["outputPath"]).is_file()

        dl_resp = client.get(exported["downloadUrl"])
        assert dl_resp.status_code == 200
        assert dl_resp.headers["content-type"] == "video/mp4"
        assert "attachment" in dl_resp.headers["content-disposition"]

        jobs = client.get(f"/api/jobs?track_id={track_id}").json()
        assert any(j["outputFormat"] == "mp4" and j["status"] == "completed" for j in jobs)


def test_video_exporter_normalizes_hot_audio_to_prevent_aac_clipping(tmp_path: Path) -> None:
    hot_audio = _make_sine_wav(tmp_path / "hot-video.wav", freq=440.0, duration=1.5, amplitude=0.98)
    mp4_out = tmp_path / "safe-video.mp4"

    res = export_youtube_video(
        audio_path=hot_audio,
        output_path=mp4_out,
        title="Hot Track",
        artist="Tester",
        preset_id="normal",
        normalize_audio=True,
        show_waveform=False,
        fps=24,
    )
    assert mp4_out.is_file()
    assert res.audio_codec == "aac"
    decoded, _ = decode_audio_stereo(mp4_out)
    assert float(np.max(np.abs(decoded))) <= 0.96
