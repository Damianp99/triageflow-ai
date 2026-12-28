import logging

from app.config import Settings
from app.llm import LlmClient, LlmError
from app.rules import triage_with_rules
from app.schemas import TriageOutcome

log = logging.getLogger(__name__)


class TriageEngine:
    def __init__(self, settings: Settings, llm_client: LlmClient | None = None) -> None:
        self._settings = settings
        self._llm = llm_client or LlmClient(settings)

    async def triage(self, subject: str, body: str, customer_email: str | None = None) -> TriageOutcome:
        if self._settings.llm_enabled:
            try:
                return await self._llm.triage(subject, body, customer_email)
            except LlmError as ex:
                log.warning("LLM triage failed, falling back to rules: %s", ex)
            except Exception as ex:  # noqa: BLE001 - defensive: never drop a ticket because of the LLM path
                log.warning("Unexpected LLM error, falling back to rules: %s", ex)
        return triage_with_rules(subject, body, customer_email)
