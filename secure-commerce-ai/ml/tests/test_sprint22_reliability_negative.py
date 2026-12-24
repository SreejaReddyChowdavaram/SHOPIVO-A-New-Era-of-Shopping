"""
SHOPIVO Sprint 22 — Offline Python ML Pipeline Reliability & Negative Tests.
Strictly offline; never modifies live data or activates ML scoring.
"""

import sys
from pathlib import Path

import pandas as pd
import pytest

ML_ROOT = Path(__file__).resolve().parent.parent
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.data.dataset_loader import load_dataset
from src.data.dataset_validator import validate_dataset


def test_missing_dataset_file_raises_safely(tmp_path):
    missing_path = tmp_path / "does_not_exist.csv"
    with pytest.raises(FileNotFoundError):
        load_dataset(str(missing_path))


def test_empty_dataset_rejected_by_validator():
    empty_df = pd.DataFrame()
    result = validate_dataset(empty_df)
    assert result.passed is False
    assert len(result.errors) > 0


def test_corrupted_missing_required_columns_rejected():
    bad_df = pd.DataFrame({"unexpected_col": [1, 2, 3]})
    result = validate_dataset(bad_df)
    assert result.passed is False
    assert len(result.errors) > 0
