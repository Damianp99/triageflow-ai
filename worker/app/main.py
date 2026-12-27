import logging
from contextlib import asynccontextmanager

from fastapi import FastAPI

from app.config import load_settings
from app.consumer import WorkerConsumer
from app.processor import IdempotencyCache, RequestProcessor
from app.schemas import PreviewRequest, TriageOutcome
from app.triage import TriageEngine

logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s %(message)s")

settings = load_settings()
engine = TriageEngine(settings)
cache = IdempotencyCache(settings.idempotency_cache_size)


def _processor_factory(publisher) -> RequestProcessor:
    return RequestProcessor(
        engine=engine,
        publisher=publisher,
        results_topic=settings.results_topic,
        dlt_topic=settings.requests_dlt_topic,
        cache=cache,
    )


consumer = WorkerConsumer(settings, _processor_factory)


@asynccontextmanager
async def lifespan(app: FastAPI):
    if settings.consumer_enabled:
        await consumer.start()
    yield
    if settings.consumer_enabled:
        await consumer.stop()


app = FastAPI(title="triageflow-ai worker", version="0.1.0", lifespan=lifespan)


@app.get("/health")
async def health() -> dict:
    processor = consumer.processor
    return {
        "status": "UP" if (consumer.running or not settings.consumer_enabled) else "STARTING",
        "consumerEnabled": settings.consumer_enabled,
        "consumerRunning": consumer.running,
        "llmEnabled": settings.llm_enabled,
        "processed": processor.processed if processor else 0,
        "duplicates": processor.duplicates if processor else 0,
        "deadLettered": processor.dead_lettered if processor else 0,
    }


@app.post("/api/v1/triage/preview", response_model=TriageOutcome)
async def preview(request: PreviewRequest) -> TriageOutcome:
    return await engine.triage(request.subject, request.body, request.customerEmail)
