"""Deterministic keyword and regex triage used when the LLM is not configured or fails."""

import re
from typing import Any

from app.schemas import TriageOutcome

CATEGORY_KEYWORDS: dict[str, tuple[str, ...]] = {
    "BILLING": ("invoice", "refund", "charge", "charged", "payment", "billing", "subscription", "receipt", "fattura", "rimborso"),
    "TECHNICAL": ("error", "crash", "bug", "timeout", "not working", "broken", "500", "exception", "upload", "outage"),
    "ACCOUNT": ("login", "log in", "password", "account", "sign in", "locked", "2fa", "verification"),
    "SHIPPING": ("delivery", "shipping", "shipment", "parcel", "tracking", "courier", "delivered", "spedizione"),
}

URGENT_KEYWORDS = ("urgent", "asap", "immediately", "outage", "production down", "cannot work", "data loss", "security breach")
HIGH_KEYWORDS = ("charged twice", "double charge", "not working", "crash", "locked", "refund", "broken", "failed payment")
LOW_KEYWORDS = ("question", "how do i", "feature request", "suggestion", "feedback", "wondering")

ORDER_RE = re.compile(r"\b(?:order|ordine)\s*(?:id|number|no\.?|#)?\s*[:#-]?\s*([A-Z]{0,4}-?\d{3,})", re.IGNORECASE)
INVOICE_RE = re.compile(r"\b(?:invoice|fattura)\s*(?:number|no\.?|#)?\s*[:#-]?\s*([A-Z]{0,4}-?\d{3,})", re.IGNORECASE)
EMAIL_RE = re.compile(r"[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}")
AMOUNT_RE = re.compile(r"(?:€|\$|EUR|USD)\s?(\d+(?:[.,]\d{2})?)|(\d+(?:[.,]\d{2})?)\s?(?:€|EUR|USD)", re.IGNORECASE)
ERROR_CODE_RE = re.compile(r"\b(?:error|code|status)\s*[:#-]?\s*([45]\d{2})\b", re.IGNORECASE)
TRACKING_RE = re.compile(r"\btracking\s*(?:number|code|no\.?|#)?\s*[:#-]?\s*([A-Z0-9]{8,})", re.IGNORECASE)


def _contains(text: str, keyword: str) -> bool:
    if keyword.isalnum():
        return re.search(rf"\b{re.escape(keyword)}\b", text) is not None
    return keyword in text


def classify_category(text: str) -> str:
    scores = {
        category: sum(1 for keyword in keywords if _contains(text, keyword))
        for category, keywords in CATEGORY_KEYWORDS.items()
    }
    best = max(scores, key=lambda c: scores[c])
    return best if scores[best] > 0 else "GENERAL"


def classify_priority(text: str) -> str:
    if any(_contains(text, k) for k in URGENT_KEYWORDS):
        return "URGENT"
    if any(_contains(text, k) for k in HIGH_KEYWORDS):
        return "HIGH"
    if any(_contains(text, k) for k in LOW_KEYWORDS):
        return "LOW"
    return "MEDIUM"


def extract_fields(subject: str, body: str, customer_email: str | None) -> dict[str, Any]:
    text = f"{subject}\n{body}"
    fields: dict[str, Any] = {}
    if match := ORDER_RE.search(text):
        fields["orderId"] = match.group(1).upper()
    if match := INVOICE_RE.search(text):
        fields["invoiceNumber"] = match.group(1).upper()
    emails = EMAIL_RE.findall(text)
    if customer_email:
        fields["customerEmail"] = customer_email
    elif emails:
        fields["customerEmail"] = emails[0]
    if match := AMOUNT_RE.search(text):
        fields["amount"] = (match.group(1) or match.group(2)).replace(",", ".")
    if match := ERROR_CODE_RE.search(text):
        fields["errorCode"] = match.group(1)
    if match := TRACKING_RE.search(text):
        fields["trackingNumber"] = match.group(1).upper()
    return fields


def summarize(subject: str, body: str) -> str:
    first_sentence = re.split(r"(?<=[.!?])\s+", body.strip(), maxsplit=1)[0]
    summary = f"{subject.strip()}: {first_sentence}".strip()
    return summary if len(summary) <= 200 else summary[:197].rstrip() + "..."


def triage_with_rules(subject: str, body: str, customer_email: str | None = None) -> TriageOutcome:
    text = f"{subject}\n{body}".lower()
    return TriageOutcome(
        priority=classify_priority(text),
        category=classify_category(text),
        summary=summarize(subject, body),
        extractedFields=extract_fields(subject, body, customer_email),
        engine="rules",
    )
