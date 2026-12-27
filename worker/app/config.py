import os
from dataclasses import dataclass


def _float(name: str, default: float) -> float:
    raw = os.getenv(name)
    return float(raw) if raw else default


def _bool(name: str, default: bool) -> bool:
    raw = os.getenv(name)
    if raw is None:
        return default
    return raw.strip().lower() in {"1", "true", "yes", "on"}


@dataclass(frozen=True)
class Settings:
    kafka_bootstrap_servers: str = "localhost:9094"
    kafka_group_id: str = "triageflow-worker"
    requests_topic: str = "triage.requests"
    results_topic: str = "triage.results"
    requests_dlt_topic: str = "triage.requests.dlt"
    consumer_enabled: bool = True
    llm_api_url: str = "https://api.openai.com/v1"
    llm_api_key: str = ""
    llm_model: str = "gpt-4o-mini"
    llm_timeout_seconds: float = 8.0
    idempotency_cache_size: int = 10000

    @property
    def llm_enabled(self) -> bool:
        return bool(self.llm_api_key.strip())


def load_settings() -> Settings:
    return Settings(
        kafka_bootstrap_servers=os.getenv("KAFKA_BOOTSTRAP_SERVERS", "localhost:9094"),
        kafka_group_id=os.getenv("KAFKA_GROUP_ID", "triageflow-worker"),
        requests_topic=os.getenv("TRIAGE_REQUESTS_TOPIC", "triage.requests"),
        results_topic=os.getenv("TRIAGE_RESULTS_TOPIC", "triage.results"),
        requests_dlt_topic=os.getenv("TRIAGE_REQUESTS_DLT_TOPIC", "triage.requests.dlt"),
        consumer_enabled=_bool("WORKER_CONSUMER_ENABLED", True),
        llm_api_url=os.getenv("LLM_API_URL", "https://api.openai.com/v1").rstrip("/"),
        llm_api_key=os.getenv("LLM_API_KEY", ""),
        llm_model=os.getenv("LLM_MODEL", "gpt-4o-mini"),
        llm_timeout_seconds=_float("LLM_TIMEOUT_SECONDS", 8.0),
    )
