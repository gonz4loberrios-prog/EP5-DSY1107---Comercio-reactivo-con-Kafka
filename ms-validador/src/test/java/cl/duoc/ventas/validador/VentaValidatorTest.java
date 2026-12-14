package cl.duoc.ventas.validador;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class VentaValidatorTest {
    private static final Instant AHORA = Instant.parse("2026-12-14T15:00:00Z");
    private final VentaValidator v = new VentaValidator(new ObjectMapper(), Clock.fixed(AHORA, ZoneOffset.UTC));

    private String evento(String eventTime, String items) {
        return """
            {"schemaVersion":1,"eventId":"ev-1","ventaId":"3f1c2b9e-0d1a-4c55-9f3e-1a2b3c4d5e6f",
             "correlationId":"c-1","clienteId":"u-1","tiendaId":" t-01 ","eventTime":"%s","items":%s}
            """.formatted(eventTime, items);
    }

    @Test
    void ventaCorrectaSeNormaliza() {
        var r = v.validar(evento("2026-12-14T14:59:00Z", "[{\"productoId\":\"P-001\",\"cantidad\":2,\"precioUnitario\":29990}]"));
        assertThat(r.valido()).isTrue();
        assertThat(r.normalizado().path("tiendaId").asText()).isEqualTo("T-01");
        assertThat(r.normalizado().path("eventType").asText()).isEqualTo("VentaValidada");
    }

    @Test
    void jsonMalformado() {
        assertThat(v.validar("{no es json").motivo()).isEqualTo("JSON_MALFORMADO");
    }

    @Test
    void cantidadCeroSeRechaza() {
        var r = v.validar(evento("2026-12-14T14:59:00Z", "[{\"productoId\":\"P-001\",\"cantidad\":0,\"precioUnitario\":100}]"));
        assertThat(r.valido()).isFalse();
        assertThat(r.motivo()).isEqualTo("CANTIDAD_MENOR_O_IGUAL_A_CERO");
    }

    @Test
    void productoSinPrecioSeRechaza() {
        var r = v.validar(evento("2026-12-14T14:59:00Z", "[{\"productoId\":\"X\",\"cantidad\":1,\"precioUnitario\":null}]"));
        assertThat(r.motivo()).isEqualTo("PRECIO_AUSENTE_O_PRODUCTO_DESCONOCIDO");
    }

    @Test
    void eventTimeFuturoSeRechazaPeroAtrasadoEsValido() {
        assertThat(v.validar(evento("2026-12-14T16:00:00Z", "[{\"productoId\":\"P\",\"cantidad\":1,\"precioUnitario\":1}]")).motivo())
                .isEqualTo("EVENT_TIME_EN_EL_FUTURO");
        // Un evento TARDÍO es válido: el validador no decide ventanas; eso lo hace ms-procesamiento.
        assertThat(v.validar(evento("2026-12-14T10:00:00Z", "[{\"productoId\":\"P\",\"cantidad\":1,\"precioUnitario\":1}]")).valido())
                .isTrue();
    }

    @Test
    void faltaCampoRequerido() {
        var r = v.validar("{\"schemaVersion\":1,\"eventId\":\"e\"}");
        assertThat(r.motivo()).startsWith("CAMPO_REQUERIDO_");
    }
}
