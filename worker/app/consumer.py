import asyncio
import logging

from aiokafka import AIOKafkaConsumer, AIOKafkaProducer

from app.config import Settings
from app.processor import RequestProcessor

log = logging.getLogger(__name__)


class KafkaPublisher:
    def __init__(self, producer: AIOKafkaProducer) -> None:
        self._producer = producer

    async def publish(self, topic: str, key: str | None, value: bytes, headers: list[tuple[str, bytes]] | None = None) -> None:
        await self._producer.send_and_wait(
            topic,
            value=value,
            key=key.encode("utf-8") if key else None,
            headers=headers,
        )


class WorkerConsumer:
    def __init__(self, settings: Settings, processor_factory) -> None:
        self._settings = settings
        self._processor_factory = processor_factory
        self._task: asyncio.Task | None = None
        self._consumer: AIOKafkaConsumer | None = None
        self._producer: AIOKafkaProducer | None = None
        self.running = False
        self.processor: RequestProcessor | None = None

    async def start(self) -> None:
        self._task = asyncio.create_task(self._run(), name="triage-worker-consumer")

    async def stop(self) -> None:
        if self._task:
            self._task.cancel()
            try:
                await self._task
            except asyncio.CancelledError:
                pass
        await self._close()

    async def _close(self) -> None:
        self.running = False
        for client in (self._consumer, self._producer):
            if client is not None:
                try:
                    await client.stop()
                except Exception as ex:  # noqa: BLE001 - shutdown must not fail on client errors
                    log.debug("Error while stopping Kafka client: %s", ex)
        self._consumer = None
        self._producer = None

    async def _run(self) -> None:
        backoff = 1.0
        while True:
            try:
                await self._connect_and_consume()
                backoff = 1.0
            except asyncio.CancelledError:
                raise
            except Exception as ex:  # noqa: BLE001 - keep the consumer alive and reconnect
                log.warning("Kafka consumer loop failed, reconnecting in %.0fs: %s", backoff, ex)
                await self._close()
                await asyncio.sleep(backoff)
                backoff = min(backoff * 2, 30.0)

    async def _connect_and_consume(self) -> None:
        servers = self._settings.kafka_bootstrap_servers
        self._producer = AIOKafkaProducer(bootstrap_servers=servers, acks="all")
        await self._producer.start()
        self._consumer = AIOKafkaConsumer(
            self._settings.requests_topic,
            bootstrap_servers=servers,
            group_id=self._settings.kafka_group_id,
            enable_auto_commit=False,
            auto_offset_reset="earliest",
        )
        await self._consumer.start()
        self.processor = self._processor_factory(KafkaPublisher(self._producer))
        self.running = True
        log.info("Consuming %s from %s", self._settings.requests_topic, servers)
        async for message in self._consumer:
            key = message.key.decode("utf-8", errors="replace") if message.key else None
            # Offsets are committed only after the result or DLT record is acknowledged by the broker.
            await self.processor.handle(key, message.value)
            await self._consumer.commit()
