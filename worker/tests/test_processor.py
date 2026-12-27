import json
import uuid

import pytest

from app.config import Settings
from app.processor import IdempotencyCache, RequestProcessor
from app.triage import TriageEngine


class FakePublisher:
    def __init__(self) -> None:
        self.messages: list[tuple[str, str | None, bytes, list | None]] = []

    async def publish(self, topic, key, value, headers=None) -> None:
        self.messages.append((topic, key, value, headers))


def make_processor():
    publisher = FakePublisher()
    processor = RequestProcessor(
        engine=TriageEngine(Settings(llm_api_key="")),
        publisher=publisher,
        results_topic="triage.results",
        dlt_topic="triage.requests.dlt",
        cache=IdempotencyCache(max_size=3),
    )
    return processor, publisher


def request_payload(**overrides) -> bytes:
    data = {
        "requestId": str(uuid.uuid4()),
        "ticketId": str(uuid.uuid4()),
        "source": "TICKET",
        "subject": "Charged twice",
        "body": "Invoice INV-77 was charged twice",
        "attempt": 1,
    }
    data.update(overrides)
    return json.dumps(data).encode()


@pytest.mark.asyncio
async def test_valid_request_publishes_result():
    processor, publisher = make_processor()
    payload = request_payload()

    outcome = await processor.handle("k", payload)

    assert outcome.action == "published"
    topic, key, value, _ = publisher.messages[0]
    result = json.loads(value)
    assert topic == "triage.results"
    assert result["requestId"] == json.loads(payload)["requestId"]
    assert result["status"] == "TRIAGED"
    assert result["category"] == "BILLING"
    assert result["engine"] == "rules"
    assert key == result["ticketId"]


@pytest.mark.asyncio
async def test_duplicate_request_republishes_stored_result_without_reprocessing():
    processor, publisher = make_processor()
    payload = request_payload()

    await processor.handle("k", payload)
    second = await processor.handle("k", payload)

    assert second.action == "duplicate"
    assert len(publisher.messages) == 2
    assert json.loads(publisher.messages[0][2])["processedAt"] == json.loads(publisher.messages[1][2])["processedAt"]
    assert processor.processed == 1
    assert processor.duplicates == 1


@pytest.mark.asyncio
@pytest.mark.parametrize(
    "payload",
    [
        b"not json",
        b"",
        b"[1, 2]",
        json.dumps({"subject": "missing ids"}).encode(),
        request_payload(requestId="not-a-uuid"),
        request_payload(subject=""),
    ],
)
async def test_poison_messages_go_to_requests_dlt(payload):
    processor, publisher = make_processor()

    outcome = await processor.handle("poison-key", payload)

    assert outcome.action == "dead_lettered"
    topic, key, value, headers = publisher.messages[0]
    assert topic == "triage.requests.dlt"
    assert key == "poison-key"
    assert value == payload
    assert any(name == "x-dlt-reason" for name, _ in headers)


def test_idempotency_cache_evicts_oldest_entry():
    cache = IdempotencyCache(max_size=2)
    from app.schemas import TriageResult

    results = [
        TriageResult(requestId=uuid.uuid4(), ticketId=uuid.uuid4(), status="TRIAGED", priority="LOW")
        for _ in range(3)
    ]
    for index, result in enumerate(results):
        cache.put(f"r{index}", result)

    assert len(cache) == 2
    assert cache.get("r0") is None
    assert cache.get("r2") is results[2]
