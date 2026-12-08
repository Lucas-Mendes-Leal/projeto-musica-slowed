import struct
import subprocess
import time
import wave
import zlib
from pathlib import Path

from fastapi.testclient import TestClient

from app.dsp.ffmpeg_tools import resolve_binary
from app.dsp.metadata import extract_metadata_and_cover
from app.dsp.pipeline import process_audio_file
from tests.test_dsp_pipeline import _make_beat_track_wav, _make_sine_wav, _preset_settings


def _png_chunk(tag: bytes, data: bytes) -> bytes:
    chunk = tag + data
    return struct.pack(">I", len(data)) + chunk + struct.pack(">I", zlib.crc32(chunk))


def _make_synthetic_png(path: Path, width: int = 32, height: int = 32) -> Path:
    row = b"\x00" + (b"\x4c\x1d\x95\xff" * width)
    raw = row * height
    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    png_bytes = (
        b"\x89PNG\r\n\x1a\n"
        + _png_chunk(b"IHDR", ihdr)
        + _png_chunk(b"IDAT", zlib.compress(raw))
        + _png_chunk(b"IEND", b"")
    )
    path.write_bytes(png_bytes)
    return path


def _make_tagged_audio_with_cover(
    output_path: Path,
    *,
    fmt: str,
    title: str,
    artist: str,
    album: str,
    date: str = "2026",
    genre: str = "Synthwave",
    track_number: str = "1",
    duration: float = 2.0,
) -> Path:
    tmp_wav = output_path.with_suffix(".src.wav")
    tmp_png = output_path.with_suffix(".cover.png")
    _make_sine_wav(tmp_wav, freq=330.0, duration=duration, amplitude=0.28)
    _make_synthetic_png(tmp_png)

    ffmpeg = resolve_binary("ffmpeg")
    cmd = [
        ffmpeg,
        "-y",
        "-i",
        str(tmp_wav),
        "-i",
        str(tmp_png),
        "-map",
        "0:a:0",
        "-map",
        "1:v:0",
        "-c:v",
        "copy",
        "-disposition:v:0",
        "attached_pic",
    ]
    if fmt == "mp3":
        cmd.extend(["-codec:a", "libmp3lame", "-b:a", "192k", "-id3v2_version", "3"])
    elif fmt == "flac":
        cmd.extend(["-codec:a", "flac"])
    else:
        raise ValueError(f"Formato de teste não suportado: {fmt}")

    cmd.extend(
        [
            "-metadata",
            f"title={title}",
            "-metadata",
            f"artist={artist}",
            "-metadata",
            f"album={album}",
            "-metadata",
            f"date={date}",
            "-metadata",
            f"genre={genre}",
            "-metadata",
            f"track={track_number}",
            str(output_path),
        ]
    )
    subprocess.run(cmd, capture_output=True, text=True, check=True)
    tmp_wav.unlink(missing_ok=True)
    tmp_png.unlink(missing_ok=True)
    return output_path


def _poll_batch_until_done(client: TestClient, batch_id: str, timeout: float = 30.0) -> dict:
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        resp = client.get(f"/api/batch/{batch_id}")
        assert resp.status_code == 200
        data = resp.json()
        if data["isDone"]:
            return data
        time.sleep(0.1)
    raise AssertionError(f"Lote {batch_id} não finalizou em {timeout}s.")


def test_extract_metadata_and_cover_from_mp3_and_flac(tmp_path: Path) -> None:
    mp3_file = _make_tagged_audio_with_cover(
        tmp_path / "faixa.mp3",
        fmt="mp3",
        title="Noite Sintética",
        artist="SlowCore Lab",
        album="Sessões Noturnas",
        track_number="2",
    )
    flac_file = _make_tagged_audio_with_cover(
        tmp_path / "faixa.flac",
        fmt="flac",
        title="Aurora Slowed",
        artist="Estúdio Local",
        album="Master FLAC",
        track_number="4",
    )

    mp3_meta, mp3_cover = extract_metadata_and_cover(mp3_file)
    assert mp3_meta.title == "Noite Sintética"
    assert mp3_meta.artist == "SlowCore Lab"
    assert mp3_meta.album == "Sessões Noturnas"
    assert mp3_meta.genre == "Synthwave"
    assert mp3_meta.has_cover_art is True
    assert mp3_cover is not None and len(mp3_cover.data) > 0

    flac_meta, flac_cover = extract_metadata_and_cover(flac_file)
    assert flac_meta.title == "Aurora Slowed"
    assert flac_meta.artist == "Estúdio Local"
    assert flac_meta.album == "Master FLAC"
    assert flac_meta.track_number == "4"
    assert flac_meta.has_cover_art is True
    assert flac_cover is not None and len(flac_cover.data) > 0


def test_preserve_metadata_and_cover_across_mp3_flac_and_wav(tmp_path: Path) -> None:
    source_mp3 = _make_tagged_audio_with_cover(
        tmp_path / "origem.mp3",
        fmt="mp3",
        title="Brisa Lunar",
        artist="Projeto Slowed",
        album="Disco Zero",
        date="2026",
        genre="Lo-Fi",
        track_number="3",
    )
    settings = _preset_settings("slowed-reverb")

    out_mp3 = tmp_path / "export.mp3"
    res_mp3 = process_audio_file(source_mp3, out_mp3, settings, output_format="mp3")
    assert res_mp3.cover_art_preserved is True
    assert res_mp3.output_peak <= 1.0
    mp3_meta_out, mp3_cover_out = extract_metadata_and_cover(out_mp3)
    assert mp3_meta_out.title == "Brisa Lunar"
    assert mp3_meta_out.artist == "Projeto Slowed"
    assert mp3_meta_out.album == "Disco Zero"
    assert mp3_meta_out.has_cover_art is True
    assert mp3_cover_out is not None and len(mp3_cover_out.data) > 0

    out_flac = tmp_path / "export.flac"
    res_flac = process_audio_file(source_mp3, out_flac, settings, output_format="flac")
    assert res_flac.cover_art_preserved is True
    assert res_flac.output_peak <= 1.0
    flac_meta_out, flac_cover_out = extract_metadata_and_cover(out_flac)
    assert flac_meta_out.title == "Brisa Lunar"
    assert flac_meta_out.artist == "Projeto Slowed"
    assert flac_meta_out.album == "Disco Zero"
    assert flac_meta_out.has_cover_art is True
    assert flac_cover_out is not None and len(flac_cover_out.data) > 0

    out_wav = tmp_path / "export.wav"
    res_wav = process_audio_file(source_mp3, out_wav, settings, output_format="wav")
    assert res_wav.cover_art_preserved is False
    assert res_wav.output_peak <= 1.0
    with wave.open(str(out_wav), "rb") as wav_file:
        assert wav_file.getnchannels() == 2
        assert wav_file.getsampwidth() == 2
    wav_meta_out, _ = extract_metadata_and_cover(out_wav)
    assert wav_meta_out.title == "Brisa Lunar"
    assert wav_meta_out.artist == "Projeto Slowed"


def test_batch_scan_filters_supported_files_and_recursion(
    client: TestClient,
    tmp_path: Path,
) -> None:
    missing_resp = client.post(
        "/api/batch/scan",
        json={"sourceDir": str(tmp_path / "pasta-inexistente")},
    )
    assert missing_resp.status_code == 404

    root_dir = tmp_path / "musicas"
    sub_dir = root_dir / "extras"
    sub_dir.mkdir(parents=True)
    _make_sine_wav(root_dir / "01-base.wav", duration=1.5)
    (root_dir / "leia-me.txt").write_text("ignorar", encoding="utf-8")
    _make_tagged_audio_with_cover(
        sub_dir / "02-extra.mp3",
        fmt="mp3",
        title="Faixa Subpasta",
        artist="Lab",
        album="Sub",
    )

    shallow = client.post(
        "/api/batch/scan",
        json={"sourceDir": str(root_dir), "recursive": False},
    )
    assert shallow.status_code == 200
    assert shallow.json()["totalFiles"] == 1
    assert shallow.json()["files"][0]["filename"] == "01-base.wav"

    deep = client.post(
        "/api/batch/scan",
        json={"sourceDir": str(root_dir), "recursive": True},
    )
    assert deep.status_code == 200
    assert deep.json()["totalFiles"] == 2
    names = {item["filename"] for item in deep.json()["files"]}
    assert names == {"01-base.wav", "02-extra.mp3"}


def test_batch_jobs_process_folder_async_and_preserve_metadata(
    client: TestClient,
    tmp_path: Path,
) -> None:
    in_dir = tmp_path / "entrada"
    out_dir = tmp_path / "saida"
    in_dir.mkdir()

    _make_tagged_audio_with_cover(
        in_dir / "01-noite.mp3",
        fmt="mp3",
        title="Faixa MP3",
        artist="Artista A",
        album="Album A",
    )
    _make_tagged_audio_with_cover(
        in_dir / "02-aurora.flac",
        fmt="flac",
        title="Faixa FLAC",
        artist="Artista B",
        album="Album B",
    )
    _make_beat_track_wav(in_dir / "03-batida.wav", bpm=120.0, duration=4.0)

    settings_dict = _preset_settings("slowed-reverb").model_dump(by_alias=True)
    create_resp = client.post(
        "/api/batch/jobs",
        json={
            "sourceDir": str(in_dir),
            "outputDir": str(out_dir),
            "mode": "auto",
            "settings": settings_dict,
            "outputFormat": "mp3",
            "preserveMetadata": True,
            "startImmediately": True,
        },
    )
    assert create_resp.status_code == 202
    batch_data = create_resp.json()
    batch_id = batch_data["batchId"]
    assert batch_data["total"] == 3

    finished = _poll_batch_until_done(client, batch_id)
    assert finished["completed"] == 3
    assert finished["failed"] == 0
    assert finished["cancelled"] == 0
    assert finished["overallProgress"] == 100

    out_paths = {Path(job["outputPath"]).name: Path(job["outputPath"]) for job in finished["jobs"]}
    assert set(out_paths) == {
        "01-noite__slowed-reverb.mp3",
        "02-aurora__slowed-reverb.mp3",
        "03-batida__slowed-reverb.mp3",
    }

    mp3_out_meta, mp3_out_cover = extract_metadata_and_cover(
        out_paths["01-noite__slowed-reverb.mp3"]
    )
    assert mp3_out_meta.title == "Faixa MP3"
    assert mp3_out_meta.artist == "Artista A"
    assert mp3_out_meta.has_cover_art is True
    assert mp3_out_cover is not None

    flac_out_meta, flac_out_cover = extract_metadata_and_cover(
        out_paths["02-aurora__slowed-reverb.mp3"]
    )
    assert flac_out_meta.title == "Faixa FLAC"
    assert flac_out_meta.artist == "Artista B"
    assert flac_out_meta.has_cover_art is True
    assert flac_out_cover is not None

    tracks = client.get("/api/tracks").json()
    beat_track = next(t for t in tracks if t["originalFilename"] == "03-batida.wav")
    assert beat_track["detectedBpm"] is not None
    assert 115.0 <= beat_track["detectedBpm"] <= 125.0


def test_batch_failure_isolation_cancel_and_single_job_run(
    client: TestClient,
    tmp_path: Path,
) -> None:
    mixed_dir = tmp_path / "misto"
    out_dir = tmp_path / "saida-misto"
    mixed_dir.mkdir()

    (mixed_dir / "01-corrompido.mp3").write_bytes(b"nao e um audio valido")
    _make_sine_wav(mixed_dir / "02-valido.wav", duration=1.5)

    settings_dict = _preset_settings("sped-up").model_dump(by_alias=True)
    mixed_resp = client.post(
        "/api/batch/jobs",
        json={
            "sourceDir": str(mixed_dir),
            "outputDir": str(out_dir),
            "mode": "manual",
            "settings": settings_dict,
            "outputFormat": "wav",
            "startImmediately": True,
        },
    )
    assert mixed_resp.status_code == 202
    mixed_done = _poll_batch_until_done(client, mixed_resp.json()["batchId"])
    assert mixed_done["completed"] == 1
    assert mixed_done["failed"] == 1
    failed_job = next(j for j in mixed_done["jobs"] if j["status"] == "failed")
    assert failed_job["errorMessage"]
    assert "ffmpeg version" not in failed_job["errorMessage"].lower()
    assert "built with" not in failed_job["errorMessage"].lower()
    assert len(failed_job["errorMessage"]) < 360

    # Testa fila pausada (startImmediately=False), disparo individual e cancelamento em lote
    queued_dir = tmp_path / "pendente"
    queued_out = tmp_path / "saida-pendente"
    queued_dir.mkdir()
    _make_sine_wav(queued_dir / "a.wav", duration=1.5)
    _make_sine_wav(queued_dir / "b.wav", duration=1.5)

    paused_resp = client.post(
        "/api/batch/jobs",
        json={
            "sourceDir": str(queued_dir),
            "outputDir": str(queued_out),
            "mode": "manual",
            "settings": settings_dict,
            "outputFormat": "wav",
            "startImmediately": False,
        },
    )
    assert paused_resp.status_code == 202
    paused_data = paused_resp.json()
    paused_batch_id = paused_data["batchId"]
    assert paused_data["pending"] == 2

    first_job_id = paused_data["jobs"][0]["id"]
    run_one = client.post(f"/api/jobs/{first_job_id}/run")
    assert run_one.status_code == 202

    deadline = time.monotonic() + 20.0
    while time.monotonic() < deadline:
        current = client.get(f"/api/jobs/{first_job_id}").json()
        if current["status"] == "completed":
            break
        time.sleep(0.1)
    assert client.get(f"/api/jobs/{first_job_id}").json()["status"] == "completed"

    cancel_resp = client.post(f"/api/batch/{paused_batch_id}/cancel")
    assert cancel_resp.status_code == 200
    cancel_data = cancel_resp.json()
    assert cancel_data["completed"] == 1
    assert cancel_data["cancelled"] == 1
    assert cancel_data["isDone"] is True
