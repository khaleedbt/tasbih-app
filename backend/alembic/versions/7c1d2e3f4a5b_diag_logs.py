"""diag logs

Revision ID: 7c1d2e3f4a5b
Revises: 5eac7dbf0a92
Create Date: 2026-12-23 07:00:00.000000

"""
from typing import Sequence, Union

from alembic import op
import sqlalchemy as sa


revision: str = '7c1d2e3f4a5b'
down_revision: Union[str, Sequence[str], None] = '5eac7dbf0a92'
branch_labels: Union[str, Sequence[str], None] = None
depends_on: Union[str, Sequence[str], None] = None


def upgrade() -> None:
    op.create_table(
        'diag_log',
        sa.Column('id', sa.Integer(), nullable=False),
        sa.Column('user_id', sa.Integer(), nullable=False),
        sa.Column('received_at', sa.BigInteger(), nullable=False),
        sa.Column('from_ms', sa.BigInteger(), nullable=True),
        sa.Column('to_ms', sa.BigInteger(), nullable=True),
        sa.Column('device', sa.String(length=100), nullable=True),
        sa.Column('app_version', sa.String(length=32), nullable=True),
        sa.Column('lines', sa.Integer(), nullable=False),
        sa.Column('size', sa.Integer(), nullable=False),
        sa.Column('data', sa.LargeBinary(), nullable=False),
        sa.ForeignKeyConstraint(['user_id'], ['user.id'], ondelete='CASCADE'),
        sa.PrimaryKeyConstraint('id'),
    )
    with op.batch_alter_table('diag_log', schema=None) as batch_op:
        batch_op.create_index(batch_op.f('ix_diag_log_user_id'), ['user_id'], unique=False)
        batch_op.create_index(batch_op.f('ix_diag_log_received_at'), ['received_at'], unique=False)


def downgrade() -> None:
    with op.batch_alter_table('diag_log', schema=None) as batch_op:
        batch_op.drop_index(batch_op.f('ix_diag_log_received_at'))
        batch_op.drop_index(batch_op.f('ix_diag_log_user_id'))
    op.drop_table('diag_log')
