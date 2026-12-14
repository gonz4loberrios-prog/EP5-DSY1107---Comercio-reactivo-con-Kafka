package cl.duoc.ventas.negocio;

import io.micrometer.core.instrument.MeterRegistry;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.StreamsBuilder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafkaStreams;
import org.springframework.kafka.annotation.KafkaStreamsDefaultConfiguration;
import org.springframework.kafka.config.KafkaStreamsConfiguration;
import org.springframework.kafka.config.StreamsBuilderFactoryBeanConfigurer;
import org.springframework.kafka.streams.KafkaStreamsMicrometerListener;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;

import static org.apache.kafka.streams.StreamsConfig.*;

@Configuration
@EnableKafkaStreams
public class KafkaStreamsSetup {

    @Bean(name = KafkaStreamsDefaultConfiguration.DEFAULT_STREAMS_CONFIG_BEAN_NAME)
    KafkaStreamsConfiguration kStreamsConfig(@Value("${KAFKA_BOOTSTRAP:localhost:9092}") String bootstrap,
                                             @Value("${ventas.streams.replication-factor:2}") int rf,
                                             @Value("${ventas.streams.processing-guarantee:exactly_once_v2}") String guarantee,
                                             @Value("${ventas.streams.state-dir:/tmp/kafka-streams}") String stateDir) {
        Map<String, Object> p = new HashMap<>();
        p.put(APPLICATION_ID_CONFIG, "ms-procesamiento");
        p.put(BOOTSTRAP_SERVERS_CONFIG, bootstrap);
        p.put(DEFAULT_KEY_SERDE_CLASS_CONFIG, Serdes.StringSerde.class);
        p.put(DEFAULT_VALUE_SERDE_CLASS_CONFIG, Serdes.StringSerde.class);
        p.put(DEFAULT_TIMESTAMP_EXTRACTOR_CLASS_CONFIG, EventTimeExtractor.class);
        p.put(REPLICATION_FACTOR_CONFIG, rf);                    // topics internos (repartition/changelog) con RF=2
        p.put(topicPrefix("min.insync.replicas"), 1);            // con 2 brokers: tolera la caída de uno
        p.put(PROCESSING_GUARANTEE_CONFIG, guarantee);
        p.put(STATE_DIR_CONFIG, stateDir);
        p.put(producerPrefix("acks"), "all");
        return new KafkaStreamsConfiguration(p);
    }

    @Bean
    StreamsBuilderFactoryBeanConfigurer micrometer(MeterRegistry registry) {
        return fb -> fb.addListener(new KafkaStreamsMicrometerListener(registry));
    }

    /**
     * La topología va en una clase de configuración APARTE: si estuviera en esta misma clase, Spring tendría
     * que crear el StreamsBuilder (que depende de esta clase) mientras esta clase aún se está creando (ciclo).
     */
    @Configuration
    static class Topologia {
        @Autowired
        void construir(StreamsBuilder builder, MeterRegistry metrics,
                       @Value("${ventas.topics.validadas}") String validadas,
                       @Value("${ventas.topics.procesadas}") String procesadas,
                       @Value("${ventas.topics.rechazadas}") String rechazadas,
                       @Value("${ventas.topics.agregadas}") String agregadas,
                       @Value("${ventas.ventana.tamano:PT1M}") Duration tamano,
                       @Value("${ventas.ventana.gracia:PT30S}") Duration gracia,
                       @Value("${ventas.dedup.retencion:PT24H}") Duration retencion) {
            NegocioTopology.construir(builder,
                    new NegocioTopology.Config(validadas, procesadas, rechazadas, agregadas, tamano, gracia, retencion), metrics);
        }
    }
}
