"""
SHOPIVO ML Pipeline — Dataset Loader
Downloads historical fraud dataset from SHOPIVO backend API or loads from local CSV.
"""

import os
import requests
import pandas as pd
from pathlib import Path

from src.utils.config_loader import load_config, get_api_token
from src.utils.logging_utils import setup_logging

logger = setup_logging("shopivo_ml.data.loader")


def download_dataset(config: dict = None, output_path: str = None) -> str:
    """
    Download the historical fraud dataset CSV from SHOPIVO's admin API.

    Args:
        config: Pipeline configuration dict. Loaded from config.yaml if None.
        output_path: Where to save the CSV. Uses config default if None.

    Returns:
        Path to the saved CSV file.
    """
    if config is None:
        config = load_config()

    if output_path is None:
        output_path = config["paths"]["raw_dataset"]

    base_url = config["api"]["base_url"]
    endpoint = config["api"]["dataset_export_endpoint"]
    include_unlabeled = config["dataset"].get("include_unlabeled", False)

    url = f"{base_url}{endpoint}?includeUnlabeled={str(include_unlabeled).lower()}"

    token = get_api_token()
    headers = {
        "Authorization": f"Bearer {token}",
        "Accept": "text/csv",
    }

    logger.info("Downloading dataset from %s", url)

    response = requests.get(url, headers=headers, timeout=60)
    response.raise_for_status()

    output = Path(output_path)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(response.text, encoding="utf-8")

    logger.info("Dataset saved to %s (%d bytes)", output_path, len(response.text))
    return str(output)


def load_dataset(file_path: str = None, config: dict = None) -> pd.DataFrame:
    """
    Load the fraud dataset CSV into a pandas DataFrame.

    Handles the metadata comment line (# schema_version=...) by skipping it.

    Args:
        file_path: Path to CSV file. Uses config default if None.
        config: Pipeline configuration dict.

    Returns:
        DataFrame with the loaded dataset.
    """
    if config is None:
        config = load_config()

    if file_path is None:
        file_path = config["paths"]["raw_dataset"]

    if not Path(file_path).exists():
        raise FileNotFoundError(
            f"Dataset file not found: {file_path}. "
            f"Run download_dataset() first or place the CSV manually."
        )

    logger.info("Loading dataset from %s", file_path)

    # Read the first line to check for schema comment
    with open(file_path, "r", encoding="utf-8") as f:
        first_line = f.readline()

    skip_rows = 1 if first_line.startswith("#") else 0

    df = pd.read_csv(file_path, skiprows=skip_rows)

    logger.info(
        "Dataset loaded: %d rows, %d columns", len(df), len(df.columns)
    )
    return df


def parse_schema_version(file_path: str) -> str:
    """
    Extract the schema_version from the CSV metadata comment line.

    Returns:
        Schema version string, or 'unknown' if not found.
    """
    with open(file_path, "r", encoding="utf-8") as f:
        first_line = f.readline().strip()

    if not first_line.startswith("#"):
        return "unknown"

    # Parse "# schema_version=1.0.0,generated_at=...,exported_by=..."
    for part in first_line.lstrip("# ").split(","):
        if part.strip().startswith("schema_version="):
            return part.strip().split("=", 1)[1]

    return "unknown"
