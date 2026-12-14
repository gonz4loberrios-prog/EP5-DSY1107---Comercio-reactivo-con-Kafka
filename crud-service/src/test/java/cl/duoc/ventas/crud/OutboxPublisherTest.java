package cl.duoc.ventas.crud;

import cl.duoc.ventas.crud.domain.OutboxEvent;
import cl.duoc.ventas.crud.repo.OutboxRepository;
import cl.duoc.ventas.crud.service.OutboxPublisher;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.junit.jupiter.api.Test;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Si Kafka falla, la fila queda pendiente (no se pierde) y se reintenta en el siguiente ciclo. */
class OutboxPublisherTest {

    @Test
    @SuppressWarnings("unchecked")
    void kafkaCaidoNoMarcaPublicadoYReintenta() {
        OutboxRepository repo = mock(OutboxRepository.class);
        KafkaTemplate<String, String> kafka = mock(KafkaTemplate.class);
        OutboxEvent ev = new OutboxEvent(UUID.randomUUID(), "ventas-raw", "k", "corr", "{}");
        when(repo.bloquearPendientes(100)).thenReturn(List.of(ev));
        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.failedFuture(new RuntimeException("broker caído")));

        OutboxPublisher pub = new OutboxPublisher(repo, kafka, new SimpleMeterRegistry());
        pub.publicarPendientes();
        assertThat(ev.getPublishedAt()).isNull();
        assertThat(ev.getAttempts()).isEqualTo(1);

        when(kafka.send(any(ProducerRecord.class)))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));
        pub.publicarPendientes();
        assertThat(ev.getPublishedAt()).isNotNull();
    }
}
