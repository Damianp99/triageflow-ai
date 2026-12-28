from app.rules import (
    classify_category,
    classify_priority,
    extract_fields,
    triage_with_rules,
)


def test_billing_duplicate_charge_is_high_priority():
    outcome = triage_with_rules("Charged twice", "Invoice INV-2041 was charged twice for 49.90 EUR.")
    assert outcome.category == "BILLING"
    assert outcome.priority == "HIGH"
    assert outcome.engine == "rules"
    assert outcome.extractedFields["invoiceNumber"] == "INV-2041"
    assert outcome.extractedFields["amount"] == "49.90"


def test_outage_is_urgent_and_technical():
    outcome = triage_with_rules("Production down", "Urgent: the API returns error 503 for every request.")
    assert outcome.priority == "URGENT"
    assert outcome.category == "TECHNICAL"
    assert outcome.extractedFields["errorCode"] == "503"


def test_question_is_low_priority():
    assert classify_priority("question: how do i change my avatar?") == "LOW"


def test_unknown_topic_falls_back_to_general_medium():
    outcome = triage_with_rules("Hello", "Just saying thanks for the nice service.")
    assert outcome.category == "GENERAL"
    assert outcome.priority == "MEDIUM"


def test_account_and_shipping_categories():
    assert classify_category("i forgot my password and cannot login") == "ACCOUNT"
    assert classify_category("my parcel tracking number is missing") == "SHIPPING"


def test_extracts_order_email_and_tracking():
    fields = extract_fields(
        "Where is order #A-1042?",
        "Tracking number ZX12345678 please. Contact me at luca@example.com",
        None,
    )
    assert fields["orderId"] == "A-1042"
    assert fields["trackingNumber"] == "ZX12345678"
    assert fields["customerEmail"] == "luca@example.com"


def test_customer_email_from_request_wins():
    fields = extract_fields("Hi", "write to other@example.com", "owner@example.com")
    assert fields["customerEmail"] == "owner@example.com"


def test_summary_is_bounded():
    outcome = triage_with_rules("Long", "word " * 300)
    assert len(outcome.summary) <= 200
