package cl.duoc.ventas.crud.service;

import cl.duoc.ventas.crud.domain.OutboxEvent;
import cl.duoc.ventas.crud.repo.OutboxRepository;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Relay del Outbox: lee filas no publicadas y las envía a ventas-raw (acks=all, producer idempotente).
 * Garantía: al-menos-una-vez. Si se cae después de enviar y antes del commit, la fila se reenvía;
 * por eso ms-procesamiento deduplica por eventId y el CRUD aplica transiciones idempotentes.
 */
@Component
public class OutboxPublisher {
    private static final Logger log = LoggerFactory.getLogger(OutboxPublisher.class);
    private final OutboxRepository outbox;
    private final KafkaTemplate<String, String> kafka;
    private final MeterRegistry metrics;

    public OutboxPublisher(OutboxRepository outbox, KafkaTemplate<String, String> kafka, MeterRegistry metrics) {
        this.outbox = outbox; this.kafka = kafka; this.metrics = metrics;
        Gauge.builder("crud.outbox.pendientes", outbox, OutboxRepository::countByPublishedAtIsNull).register(metrics);
    }

    @Scheduled(fixedDelayString = "${ventas.outbox.poll-ms:1000}")
    @Transactional
    public void publicarPendientes() {
        List<OutboxEvent> pendientes = outbox.bloquearPendientes(100);
        for (OutboxEvent ev : pendientes) {
            try {
                ProducerRecord<String, String> rec = new ProducerRecord<>(ev.getTopic(), ev.getMsgKey(), ev.getPayload());
                rec.headers().add("correlationId", ev.getCorrelationId().getBytes(StandardCharsets.UTF_8));
                kafka.send(rec).get(10, TimeUnit.SECONDS);
                ev.marcarPublicado();
                metrics.counter("crud.outbox.publicados").increment();
                log.info("Outbox publicado topic={} key={} correlationId={}", ev.getTopic(), ev.getMsgKey(), ev.getCorrelationId());
            } catch (Exception e) {
                ev.registrarFallo(e.getMessage());
                metrics.counter("crud.outbox.fallos").increment();
                log.warn("Kafka no disponible, se reintentará outboxId={} intentos={} error={}", ev.getId(), ev.getAttempts(), e.toString());
                break; // conserva el orden: no se salta eventos más antiguos
            }
        }
    }
}
