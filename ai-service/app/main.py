from fastapi import FastAPI

from app.api.routes import router

app = FastAPI(
    title="SchemaSentry AI Service",
    version="1.0.0",
    docs_url=None,
    redoc_url=None,
    openapi_url=None,
)

app.include_router(router)
