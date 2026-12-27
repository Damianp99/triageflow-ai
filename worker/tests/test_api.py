from fastapi.testclient import TestClient

from app.main import app


def test_health_reports_rules_mode_when_consumer_disabled():
    with TestClient(app) as client:
        response = client.get("/health")

    assert response.status_code == 200
    body = response.json()
    assert body["status"] == "UP"
    assert body["consumerEnabled"] is False
    assert body["llmEnabled"] is False


def test_preview_returns_rule_based_triage():
    with TestClient(app) as client:
        response = client.post(
            "/api/v1/triage/preview",
            json={"subject": "Charged twice", "body": "Invoice INV-2041 was charged twice", "customerEmail": "m@example.com"},
        )

    assert response.status_code == 200
    body = response.json()
    assert body["engine"] == "rules"
    assert body["priority"] == "HIGH"
    assert body["category"] == "BILLING"
    assert body["extractedFields"]["invoiceNumber"] == "INV-2041"
    assert body["extractedFields"]["customerEmail"] == "m@example.com"


def test_preview_validates_input():
    with TestClient(app) as client:
        response = client.post("/api/v1/triage/preview", json={"subject": "", "body": "x"})

    assert response.status_code == 422
