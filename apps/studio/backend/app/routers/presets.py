from datetime import UTC, datetime
from pathlib import Path
from typing import Annotated, cast
from uuid import uuid4

from fastapi import APIRouter, Depends, HTTPException, Request, Response, status
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.db import get_db
from app.models import CustomPresetRecord, utcnow
from app.schemas.audio_presets import (
    APP_IDENTIFIER,
    CUSTOM_PRESET_FAMILIES,
    SCHEMA_VERSION,
    AudioSettings,
    CustomPresetFamily,
    CustomPresetSchema,
    OfficialPresetDefinition,
    PresetExportEnvelope,
    ensure_utc_datetime,
    load_official_presets,
)
from app.schemas.studio import CustomPresetCreate, CustomPresetUpdate, PresetImportResponse

router = APIRouter(prefix="/api/presets", tags=["presets"])
DbSession = Annotated[Session, Depends(get_db)]


def _record_to_schema(record: CustomPresetRecord) -> CustomPresetSchema:
    settings = AudioSettings.model_validate_json(record.settings_json)
    family: CustomPresetFamily | None = (
        cast(CustomPresetFamily, record.family)
        if record.family in CUSTOM_PRESET_FAMILIES
        else None
    )
    return CustomPresetSchema(
        id=record.id,
        name=record.name,
        family=family,
        createdAt=ensure_utc_datetime(record.created_at),
        settings=settings,
    )


@router.get("/official", response_model=list[OfficialPresetDefinition])
def list_official_presets(request: Request) -> list[OfficialPresetDefinition]:
    """Lista os 13 presets oficiais lidos da fonte única packages/audio-presets."""
    schema_dir: Path = request.app.state.presets_schema_dir
    return load_official_presets(schema_dir)


@router.get(
    "/custom",
    response_model=list[CustomPresetSchema],
    response_model_exclude_none=True,
)
def list_custom_presets(db: DbSession) -> list[CustomPresetSchema]:
    """Lista todos os presets personalizados armazenados localmente."""
    records = db.scalars(
        select(CustomPresetRecord).order_by(CustomPresetRecord.created_at.desc())
    ).all()
    return [_record_to_schema(record) for record in records]


@router.post(
    "/custom",
    response_model=CustomPresetSchema,
    response_model_exclude_none=True,
    status_code=status.HTTP_201_CREATED,
)
def create_custom_preset(payload: CustomPresetCreate, db: DbSession) -> CustomPresetSchema:
    """Cria um novo preset personalizado no banco SQLite local."""
    preset_id = payload.id or str(uuid4())
    existing = db.get(CustomPresetRecord, preset_id)
    if existing is not None:
        raise HTTPException(
            status_code=status.HTTP_409_CONFLICT,
            detail=f'Já existe um preset personalizado com id "{preset_id}".',
        )

    now = utcnow()
    record = CustomPresetRecord(
        id=preset_id,
        name=payload.name,
        family=payload.family,
        settings_json=payload.settings.model_dump_json(by_alias=True),
        created_at=now,
        updated_at=now,
    )
    db.add(record)
    db.commit()
    db.refresh(record)
    return _record_to_schema(record)


@router.get(
    "/custom/{preset_id}",
    response_model=CustomPresetSchema,
    response_model_exclude_none=True,
)
def get_custom_preset(preset_id: str, db: DbSession) -> CustomPresetSchema:
    """Busca um preset personalizado pelo identificador."""
    record = db.get(CustomPresetRecord, preset_id)
    if record is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail=f'Preset personalizado "{preset_id}" não encontrado.',
        )
    return _record_to_schema(record)


@router.put(
    "/custom/{preset_id}",
    response_model=CustomPresetSchema,
    response_model_exclude_none=True,
)
def update_custom_preset(
    preset_id: str,
    payload: CustomPresetUpdate,
    db: DbSession,
) -> CustomPresetSchema:
    """Atualiza nome, categoria e ajustes de um preset personalizado existente."""
    record = db.get(CustomPresetRecord, preset_id)
    if record is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail=f'Preset personalizado "{preset_id}" não encontrado.',
        )
    record.name = payload.name
    record.family = payload.family
    record.settings_json = payload.settings.model_dump_json(by_alias=True)
    record.updated_at = utcnow()
    db.commit()
    db.refresh(record)
    return _record_to_schema(record)


@router.delete("/custom/{preset_id}", status_code=status.HTTP_204_NO_CONTENT)
def delete_custom_preset(preset_id: str, db: DbSession) -> Response:
    """Remove um preset personalizado pelo identificador."""
    record = db.get(CustomPresetRecord, preset_id)
    if record is None:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail=f'Preset personalizado "{preset_id}" não encontrado.',
        )
    db.delete(record)
    db.commit()
    return Response(status_code=status.HTTP_204_NO_CONTENT)


@router.post(
    "/import",
    response_model=PresetImportResponse,
    response_model_exclude_none=True,
)
def import_presets_envelope(
    envelope: PresetExportEnvelope,
    db: DbSession,
) -> PresetImportResponse:
    """Importa presets no formato JSON compartilhado com a Extensão V1/V2."""
    created_count = 0
    updated_count = 0
    saved_ids: list[str] = []

    for preset in envelope.presets:
        serialized_settings = preset.settings.model_dump_json(by_alias=True)
        existing = db.get(CustomPresetRecord, preset.id)
        if existing is None:
            record = CustomPresetRecord(
                id=preset.id,
                name=preset.name,
                family=preset.family,
                settings_json=serialized_settings,
                created_at=ensure_utc_datetime(preset.created_at),
                updated_at=utcnow(),
            )
            db.add(record)
            db.flush()
            created_count += 1
        else:
            existing.name = preset.name
            existing.family = preset.family
            existing.settings_json = serialized_settings
            existing.created_at = ensure_utc_datetime(preset.created_at)
            existing.updated_at = utcnow()
            updated_count += 1
        saved_ids.append(preset.id)

    db.commit()

    unique_ids = list(dict.fromkeys(saved_ids))
    saved_records = [
        db.get(CustomPresetRecord, pid) for pid in unique_ids
    ]
    presets_out = [
        _record_to_schema(record) for record in saved_records if record is not None
    ]

    return PresetImportResponse(
        importedCount=len(envelope.presets),
        createdCount=created_count,
        updatedCount=updated_count,
        presets=presets_out,
    )


@router.get(
    "/export",
    response_model=PresetExportEnvelope,
    response_model_exclude_none=True,
)
def export_presets_envelope(db: DbSession) -> PresetExportEnvelope:
    """Exporta presets personalizados no formato compatível com a Extensão V1/V2."""
    records = db.scalars(
        select(CustomPresetRecord).order_by(CustomPresetRecord.created_at.asc())
    ).all()
    if not records:
        raise HTTPException(
            status_code=status.HTTP_404_NOT_FOUND,
            detail="Nenhum preset personalizado salvo para exportar.",
        )

    return PresetExportEnvelope(
        schemaVersion=SCHEMA_VERSION,
        app=APP_IDENTIFIER,
        exportedAt=datetime.now(UTC),
        presets=[_record_to_schema(record) for record in records],
    )
