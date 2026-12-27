"""Client for any OpenAI-compatible chat completions endpoint."""

import json
import logging
from typing import Any

import httpx

from app.config import Settings
from app.schemas import TriageOutcome

log = logging.getLogger(__name__)

SYSTEM_PROMPT = (
    "You triage customer support tickets and documents. Reply with a single JSON object and nothing else, "
    "with keys: priority (one of LOW, MEDIUM, HIGH, URGENT), category (one of BILLING, TECHNICAL, ACCOUNT, "
    "SHIPPING, GENERAL), summary (one sentence), extractedFields (object with any identifiers found, such as "
    "orderId, invoiceNumber, customerEmail, amount, errorCode, trackingNumber)."
)


class LlmError(Exception):
    pass


class LlmClient:
    def __init__(self, settings: Settings, transport: httpx.AsyncBaseTransport | None = None) -> None:
        self._settings = settings
        self._transport = transport

    async def triage(self, subject: str, body: str, customer_email: str | None) -> TriageOutcome:
        payload = {
            "model": self._settings.llm_model,
            "temperature": 0,
            "response_format": {"type": "json_object"},
            "messages": [
                {"role": "system", "content": SYSTEM_PROMPT},
                {
                    "role": "user",
                    "content": json.dumps({"subject": subject, "body": body, "customerEmail": customer_email}),
                },
            ],
        }
        headers = {"Authorization": f"Bearer {self._settings.llm_api_key}"}
        try:
            async with httpx.AsyncClient(
                timeout=self._settings.llm_timeout_seconds, transport=self._transport
            ) as client:
                response = await client.post(
                    f"{self._settings.llm_api_url}/chat/completions", json=payload, headers=headers
                )
                response.raise_for_status()
                data = response.json()
        except httpx.TimeoutException as ex:
            raise LlmError(f"LLM request timed out after {self._settings.llm_timeout_seconds}s") from ex
        except httpx.HTTPError as ex:
            raise LlmError(f"LLM request failed: {ex}") from ex
        except ValueError as ex:
            raise LlmError("LLM response is not valid JSON") from ex

        return self._parse(data)

    @staticmethod
    def _parse(data: dict[str, Any]) -> TriageOutcome:
        try:
            content = data["choices"][0]["message"]["content"]
            parsed = json.loads(content) if isinstance(content, str) else content
            fields = parsed.get("extractedFields") or {}
            if not isinstance(fields, dict):
                fields = {}
            return TriageOutcome(
                priority=str(parsed["priority"]).strip().upper(),
                category=str(parsed.get("category", "GENERAL")),
                summary=str(parsed.get("summary", ""))[:500],
                extractedFields=fields,
                engine="llm",
            )
        except (KeyError, IndexError, TypeError, ValueError) as ex:
            raise LlmError(f"LLM response has an unexpected shape: {ex}") from ex
