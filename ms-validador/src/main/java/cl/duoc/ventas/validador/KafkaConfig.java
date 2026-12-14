package cl.duoc.ventas.validador;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;

import java.time.Clock;

@Configuration
public class KafkaConfig {

    @Bean
    VentaValidator ventaValidator(ObjectMapper om) { return new VentaValidator(om, Clock.systemUTC()); }

    /**
     * Errores de infraestructura (p. ej. no se pudo escribir en ventas-validadas): 3 reintentos y,
     * si persiste, el mensaje original va a la DLQ para que el pipeline no quede bloqueado.
     * Spring Boot asocia este bean al listener container automáticamente.
     */
    @Bean
    DefaultErrorHandler errorHandler(KafkaTemplate<Object, Object> template, @Value("${ventas.topics.dlq}") String dlq) {
        var recoverer = new DeadLetterPublishingRecoverer(template, (rec, ex) -> new TopicPartition(dlq, -1));
        return new DefaultErrorHandler(recoverer, new FixedBackOff(2000L, 3));
    }
}
