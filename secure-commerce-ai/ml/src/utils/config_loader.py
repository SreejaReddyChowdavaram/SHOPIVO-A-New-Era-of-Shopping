"""
SHOPIVO ML Pipeline — Configuration Loader
Loads and validates pipeline configuration from config.yaml.
"""

import os
import yaml
from pathlib import Path
from typing import Any, Dict


def get_project_root() -> Path:
    """Return the ml/ project root directory."""
    return Path(__file__).resolve().parent.parent.parent


def load_config(config_path: str = None) -> Dict[str, Any]:
    """
    Load pipeline configuration from YAML.

    Args:
        config_path: Optional explicit path to config.yaml.
                     Defaults to ml/config.yaml.

    Returns:
        Parsed configuration dictionary.
    """
    if config_path is None:
        config_path = get_project_root() / "config.yaml"

    config_path = Path(config_path)
    if not config_path.exists():
        raise FileNotFoundError(f"Configuration file not found: {config_path}")

    with open(config_path, "r", encoding="utf-8") as f:
        config = yaml.safe_load(f)

    # Resolve relative paths against project root
    root = get_project_root()
    paths = config.get("paths", {})
    for key in ["data_dir", "models_dir", "reports_dir", "figures_dir", "raw_dataset"]:
        if key in paths and not os.path.isabs(paths[key]):
            paths[key] = str(root / paths[key])

    return config


def get_api_token() -> str:
    """
    Read the admin JWT from the environment variable.
    Never hardcoded.
    """
    env_var = "SHOPIVO_ADMIN_JWT"
    token = os.environ.get(env_var, "").strip()
    if not token:
        raise EnvironmentError(
            f"Environment variable '{env_var}' is not set. "
            f"Obtain an admin JWT from SHOPIVO and export it."
        )
    return token
