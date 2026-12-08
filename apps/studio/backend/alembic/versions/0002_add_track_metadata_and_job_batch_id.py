"""Adiciona metadados de faixa (album, has_cover_art) e batch_id em jobs.

Revision ID: 0002_add_track_metadata_and_job_batch_id
Revises: 0001_initial_studio_tables
Create Date: 2026-12-07 21:05:00
"""

from collections.abc import Sequence

import sqlalchemy as sa

from alembic import op

revision: str = "0002_add_track_metadata_and_job_batch_id"
down_revision: str | Sequence[str] | None = "0001_initial_studio_tables"
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    """Adiciona colunas de metadados em tracks e agrupamento por lote em jobs."""
    with op.batch_alter_table("tracks") as batch_op:
        batch_op.add_column(sa.Column("album", sa.String(length=200), nullable=True))
        batch_op.add_column(
            sa.Column(
                "has_cover_art",
                sa.Boolean(),
                nullable=False,
                server_default=sa.false(),
            )
        )

    with op.batch_alter_table("processing_jobs") as batch_op:
        batch_op.add_column(sa.Column("batch_id", sa.String(length=36), nullable=True))
        batch_op.create_index("ix_processing_jobs_batch_id", ["batch_id"], unique=False)


def downgrade() -> None:
    """Remove as colunas e índice adicionados nesta revisão."""
    with op.batch_alter_table("processing_jobs") as batch_op:
        batch_op.drop_index("ix_processing_jobs_batch_id")
        batch_op.drop_column("batch_id")

    with op.batch_alter_table("tracks") as batch_op:
        batch_op.drop_column("has_cover_art")
        batch_op.drop_column("album")
