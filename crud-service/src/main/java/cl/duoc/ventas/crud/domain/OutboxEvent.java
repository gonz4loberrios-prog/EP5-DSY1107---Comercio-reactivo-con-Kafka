package cl.duoc.ventas.crud.domain;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

/** Fila del patrón Transactional Outbox: se inserta en la MISMA transacción que la venta PENDING. */
@Entity
@Table(name = "outbox")
public class OutboxEvent {
    @Id
    private UUID id;
    @Column(name = "aggregate_id", nullable = false)
    private UUID aggregateId;
    @Column(nullable = false)
    private String topic;
    @Column(name = "msg_key", nullable = false)
    private String msgKey;
    @Column(name = "correlation_id", nullable = false)
    private String correlationId;
    @Column(nullable = false, columnDefinition = "text")
    private String payload;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "published_at")
    private Instant publishedAt;
    private int attempts;
    @Column(name = "last_error")
    private String lastError;

    protected OutboxEvent() { }

    public OutboxEvent(UUID aggregateId, String topic, String msgKey, String correlationId, String payload) {
        this.id = UUID.randomUUID();
        this.aggregateId = aggregateId;
        this.topic = topic;
        this.msgKey = msgKey;
        this.correlationId = correlationId;
        this.payload = payload;
        this.createdAt = Instant.now();
    }

    public void marcarPublicado() { this.publishedAt = Instant.now(); this.lastError = null; }

    public void registrarFallo(String error) {
        this.attempts++;
        this.lastError = error == null ? null : error.substring(0, Math.min(error.length(), 500));
    }

    public UUID getId() { return id; }
    public UUID getAggregateId() { return aggregateId; }
    public String getTopic() { return topic; }
    public String getMsgKey() { return msgKey; }
    public String getCorrelationId() { return correlationId; }
    public String getPayload() { return payload; }
    public Instant getPublishedAt() { return publishedAt; }
    public int getAttempts() { return attempts; }
}
