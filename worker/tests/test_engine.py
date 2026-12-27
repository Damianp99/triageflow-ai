import json

import httpx
import pytest

from app.config import Settings
from app.llm import LlmClient, LlmError
from app.triage import TriageEngine


def llm_response(content: dict) -> httpx.Response:
    return httpx.Response(200, json={"choices": [{"message": {"content": json.dumps(content)}}]})


@pytest.mark.asyncio
async def test_without_api_key_uses_rules_and_never_calls_network():
    def handler(request: httpx.Request) -> httpx.Response:
        raise AssertionError("network must not be called without an API key")

    settings = Settings(llm_api_key="")
    engine = TriageEngine(settings, LlmClient(settings, transport=httpx.MockTransport(handler)))

    outcome = await engine.triage("Refund", "Please refund invoice INV-100")

    assert outcome.engine == "rules"
    assert outcome.category == "BILLING"


@pytest.mark.asyncio
async def test_llm_result_is_used_when_configured():
    def handler(request: httpx.Request) -> httpx.Response:
        assert request.headers["Authorization"] == "Bearer test-key"
        assert request.url.path.endswith("/chat/completions")
        return llm_response({
            "priority": "urgent",
            "category": "technical",
            "summary": "Checkout is down",
            "extractedFields": {"errorCode": "500"},
        })

    settings = Settings(llm_api_key="test-key", llm_api_url="http://llm.local/v1")
    engine = TriageEngine(settings, LlmClient(settings, transport=httpx.MockTransport(handler)))

    outcome = await engine.triage("Checkout", "Checkout fails")

    assert outcome.engine == "llm"
    assert outcome.priority == "URGENT"
    assert outcome.category == "TECHNICAL"
    assert outcome.extractedFields == {"errorCode": "500"}


@pytest.mark.asyncio
async def test_llm_timeout_falls_back_to_rules():
    def handler(request: httpx.Request) -> httpx.Response:
        raise httpx.ReadTimeout("slow", request=request)

    settings = Settings(llm_api_key="test-key")
    engine = TriageEngine(settings, LlmClient(settings, transport=httpx.MockTransport(handler)))

    outcome = await engine.triage("Locked out", "My account is locked")

    assert outcome.engine == "rules"
    assert outcome.category == "ACCOUNT"


@pytest.mark.asyncio
async def test_llm_server_error_falls_back_to_rules():
    settings = Settings(llm_api_key="test-key")
    transport = httpx.MockTransport(lambda request: httpx.Response(503, json={"error": "unavailable"}))
    engine = TriageEngine(settings, LlmClient(settings, transport=transport))

    outcome = await engine.triage("Delivery late", "My parcel has not arrived")

    assert outcome.engine == "rules"
    assert outcome.category == "SHIPPING"


@pytest.mark.asyncio
async def test_invalid_llm_payload_raises_llm_error():
    settings = Settings(llm_api_key="test-key")
    transport = httpx.MockTransport(lambda request: llm_response({"priority": "WHENEVER"}))
    client = LlmClient(settings, transport=transport)

    with pytest.raises(LlmError):
        await client.triage("x", "y", None)


@pytest.mark.asyncio
async def test_unknown_llm_category_is_normalized_to_general():
    settings = Settings(llm_api_key="test-key")
    transport = httpx.MockTransport(
        lambda request: llm_response({"priority": "LOW", "category": "SALES", "summary": "s"})
    )
    engine = TriageEngine(settings, LlmClient(settings, transport=transport))

    outcome = await engine.triage("Hi", "Hello")

    assert outcome.category == "GENERAL"
