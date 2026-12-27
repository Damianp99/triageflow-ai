from datetime import datetime, timezone
from typing import Any, Literal
from uuid import UUID

from pydantic import BaseModel, ConfigDict, Field, field_validator

Priority = Literal["LOW", "MEDIUM", "HIGH", "URGENT"]
CATEGORIES = ("BILLING", "TECHNICAL", "ACCOUNT", "SHIPPING", "GENERAL")


class TriageRequest(BaseModel):
    model_config = ConfigDict(extra="ignore")

    requestId: UUID
    ticketId: UUID
    source: str = "TICKET"
    subject: str = Field(min_length=1, max_length=255)
    body: str = Field(min_length=1)
    customerEmail: str | None = None
    attempt: int = 1


class PreviewRequest(BaseModel):
    source: str = "TICKET"
    subject: str = Field(min_length=1, max_length=255)
    body: str = Field(min_length=1)
    customerEmail: str | None = None


class TriageOutcome(BaseModel):
    priority: Priority
    category: str
    summary: str
    extractedFields: dict[str, Any] = Field(default_factory=dict)
    engine: Literal["llm", "rules"]

    @field_validator("category")
    @classmethod
    def normalize_category(cls, value: str) -> str:
        upper = value.strip().upper()
        return upper if upper in CATEGORIES else "GENERAL"


class TriageResult(BaseModel):
    requestId: UUID
    ticketId: UUID
    status: Literal["TRIAGED", "FAILED"]
    priority: str | None = None
    category: str | None = None
    summary: str | None = None
    extractedFields: dict[str, Any] | None = None
    engine: str | None = None
    error: str | None = None
    processedAt: datetime = Field(default_factory=lambda: datetime.now(timezone.utc))

    @classmethod
    def from_outcome(cls, request: TriageRequest, outcome: TriageOutcome) -> "TriageResult":
        return cls(
            requestId=request.requestId,
            ticketId=request.ticketId,
            status="TRIAGED",
            priority=outcome.priority,
            category=outcome.category,
            summary=outcome.summary,
            extractedFields=outcome.extractedFields,
            engine=outcome.engine,
        )
