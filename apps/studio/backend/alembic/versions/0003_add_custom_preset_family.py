"""Adiciona coluna opcional family em custom_presets para categorização.

Revision ID: 0003_add_custom_preset_family
Revises: 0002_add_track_metadata_and_job_batch_id
Create Date: 2026-12-08 13:30:00
"""

from collections.abc import Sequence

import sqlalchemy as sa

from alembic import op

revision: str = "0003_add_custom_preset_family"
down_revision: str | Sequence[str] | None = "0002_add_track_metadata_and_job_batch_id"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    """Adiciona coluna family em custom_presets."""
    with op.batch_alter_table("custom_presets") as batch_op:
        batch_op.add_column(sa.Column("family", sa.String(length=20), nullable=True))


def downgrade() -> None:
    """Remove coluna family de custom_presets."""
    with op.batch_alter_table("custom_presets") as batch_op:
        batch_op.drop_column("family")
