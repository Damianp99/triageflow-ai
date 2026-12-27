import os

os.environ["WORKER_CONSUMER_ENABLED"] = "false"
os.environ.pop("LLM_API_KEY", None)
