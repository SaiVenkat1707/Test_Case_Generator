from fastapi import FastAPI, UploadFile, File, HTTPException
from fastapi.responses import FileResponse, JSONResponse
from fastapi.middleware.cors import CORSMiddleware
from uuid import uuid4
from pathlib import Path

from .config import settings


app = FastAPI(title=settings.project_name)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)


@app.get("/health")
async def health_check():
    return {"status": "ok"}


@app.post("/upload-spec")
async def upload_spec(file: UploadFile = File(...)):
    """
    Upload an OpenAPI JSON/YAML specification file.
    Returns a specId that will be used in later calls.
    """
    if not file.filename.lower().endswith((".json", ".yaml", ".yml")):
        raise HTTPException(status_code=400, detail="Only JSON or YAML files are supported")

    spec_id = str(uuid4())
    dest_path = settings.uploaded_specs_dir / f"{spec_id}_{file.filename}"

    content = await file.read()
    dest_path.write_bytes(content)

    return {"specId": spec_id, "status": "UPLOADED"}


@app.post("/generate-tests")
async def generate_tests(specId: str):
    """
    Orchestrates parsing, test generation, validation, artifact creation, and coverage.
    Currently a stub that only checks the spec file exists and returns placeholder data.
    """
    spec_files = list(settings.uploaded_specs_dir.glob(f"{specId}_*"))
    if not spec_files:
        raise HTTPException(status_code=404, detail="Specification not found")

    # TODO: implement full pipeline
    return {
        "specId": specId,
        "testCount": 0,
        "artifactLinks": {
            "download": f"/download-tests/{specId}",
        },
    }


@app.get("/coverage/{specId}")
async def get_coverage(specId: str):
    """
    Return coverage metrics for a given specId.
    Currently returns a placeholder structure.
    """
    report_path_json = settings.coverage_reports_dir / f"{specId}_coverage.json"
    if report_path_json.exists():
        return JSONResponse(report_path_json.read_text())

    # Placeholder coverage response
    return {
        "endpointCoverage": 0,
        "responseCodeCoverage": 0,
        "totalEndpoints": 0,
        "testedEndpoints": 0,
    }


@app.get("/download-tests/{specId}")
async def download_tests(specId: str):
    """
    Download a zip file with generated test artifacts.
    Currently returns 404 until generation is implemented.
    """
    zip_path = settings.generated_tests_dir / f"{specId}_tests.zip"
    if not zip_path.exists():
        raise HTTPException(status_code=404, detail="No generated tests available yet")

    return FileResponse(
        path=zip_path,
        filename=zip_path.name,
        media_type="application/zip",
    )

