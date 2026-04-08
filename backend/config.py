from pathlib import Path
from pydantic import BaseModel
import os


class Settings(BaseModel):
    project_name: str = "Test Case Generator for REST APIs"
    base_dir: Path = Path(__file__).resolve().parents[1]

    storage_dir: Path = base_dir / "storage"
    uploaded_specs_dir: Path = storage_dir / "uploaded_specs"
    generated_tests_dir: Path = storage_dir / "generated_tests"
    coverage_reports_dir: Path = storage_dir / "coverage_reports"

    openai_api_key: str | None = os.getenv("OPENAI_API_KEY")
    llm_model: str = os.getenv("LLM_MODEL", "gpt-4o")
    max_llm_tests: int = int(os.getenv("MAX_LLM_TESTS", "20"))


settings = Settings()

# Ensure storage directories exist at startup
settings.uploaded_specs_dir.mkdir(parents=True, exist_ok=True)
settings.generated_tests_dir.mkdir(parents=True, exist_ok=True)
settings.coverage_reports_dir.mkdir(parents=True, exist_ok=True)

