"""Message handling shared by the Kafka consumer loop, kept free of broker code for testing."""

import json
import logging
from collections import OrderedDict
from dataclasses import dataclass
from typing import Protocol

from pydantic import ValidationError

from app.schemas import TriageRequest, TriageResult
from app.triage import TriageEngine

log = logging.getLogger(__name__)


class Publisher(Protocol):
    async def publish(self, topic: str, key: str | None, value: bytes, headers: list[tuple[str, bytes]] | None = None) -> None:
        ...


@dataclass
class ProcessOutcome:
    action: str  # "published", "duplicate", or "dead_lettered"
    result: TriageResult | None = None


class IdempotencyCache:
    """Bounded LRU of results by requestId. Redelivered requests republish the stored result."""

    def __init__(self, max_size: int = 10000) -> None:
        self._max_size = max_size
        self._items: OrderedDict[str, TriageResult] = OrderedDict()

    def get(self, request_id: str) -> TriageResult | None:
        result = self._items.get(request_id)
        if result is not None:
            self._items.move_to_end(request_id)
        return result

    def put(self, request_id: str, result: TriageResult) -> None:
        self._items[request_id] = result
        self._items.move_to_end(request_id)
        while len(self._items) > self._max_size:
            self._items.popitem(last=False)

    def __len__(self) -> int:
        return len(self._items)


class RequestProcessor:
    def __init__(
        self,
        engine: TriageEngine,
        publisher: Publisher,
        results_topic: str,
        dlt_topic: str,
        cache: IdempotencyCache | None = None,
    ) -> None:
        self._engine = engine
        self._publisher = publisher
        self._results_topic = results_topic
        self._dlt_topic = dlt_topic
        self._cache = cache or IdempotencyCache()
        self.processed = 0
        self.duplicates = 0
        self.dead_lettered = 0

    async def handle(self, key: str | None, value: bytes | None) -> ProcessOutcome:
        try:
            request = self._parse(value)
        except ValueError as ex:
            await self._dead_letter(key, value, str(ex))
            return ProcessOutcome("dead_lettered")

        request_id = str(request.requestId)
        cached = self._cache.get(request_id)
        if cached is not None:
            self.duplicates += 1
            await self._publish_result(cached)
            log.info("Duplicate triage request requestId=%s, republished stored result", request_id)
            return ProcessOutcome("duplicate", cached)

        outcome = await self._engine.triage(request.subject, request.body, request.customerEmail)
        result = TriageResult.from_outcome(request, outcome)
        self._cache.put(request_id, result)
        await self._publish_result(result)
        self.processed += 1
        log.info(
            "Triaged requestId=%s ticketId=%s priority=%s category=%s engine=%s",
            request_id, request.ticketId, result.priority, result.category, result.engine,
        )
        return ProcessOutcome("published", result)

    @staticmethod
    def _parse(value: bytes | None) -> TriageRequest:
        if value is None or not value.strip():
            raise ValueError("Empty message")
        try:
            data = json.loads(value)
        except (json.JSONDecodeError, UnicodeDecodeError) as ex:
            raise ValueError(f"Message is not valid JSON: {ex}") from ex
        if not isinstance(data, dict):
            raise ValueError("Message must be a JSON object")  # noqa: TRY004 - caller routes ValueError to the DLT
        try:
            return TriageRequest.model_validate(data)
        except ValidationError as ex:
            errors = "; ".join(f"{'.'.join(str(p) for p in e['loc'])}: {e['msg']}" for e in ex.errors())
            raise ValueError(f"Message does not match the triage request schema: {errors}") from ex

    async def _publish_result(self, result: TriageResult) -> None:
        await self._publisher.publish(
            self._results_topic,
            str(result.ticketId),
            result.model_dump_json().encode("utf-8"),
        )

    async def _dead_letter(self, key: str | None, value: bytes | None, reason: str) -> None:
        self.dead_lettered += 1
        log.warning("Sending poison message to %s: %s", self._dlt_topic, reason)
        await self._publisher.publish(
            self._dlt_topic,
            key,
            value or b"",
            headers=[("x-dlt-reason", reason[:500].encode("utf-8")), ("x-dlt-source", b"triageflow-worker")],
        )
