package cl.duoc.ventas.crud;

import cl.duoc.ventas.crud.domain.EstadoVenta;
import cl.duoc.ventas.crud.domain.Venta;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** Tabla de transición: PENDING -> PROCESSED | REJECTED; los estados finales no cambian. */
class EstadoVentaTest {

    private Venta nueva() {
        return Venta.pendiente("ev-1", "corr-1", "cli", "T1", "[]", Instant.now());
    }

    @Test
    void pendingPasaAProcessed() {
        Venta v = nueva();
        assertThat(v.marcarProcesada(BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.TEN)).isTrue();
        assertThat(v.getStatus()).isEqualTo(EstadoVenta.PROCESSED);
    }

    @Test
    void resultadoRepetidoNoCambiaNada() {
        Venta v = nueva();
        v.marcarProcesada(BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.TEN);
        assertThat(v.marcarProcesada(new BigDecimal("999"), BigDecimal.ZERO, new BigDecimal("999"))).isFalse();
        assertThat(v.getTotal()).isEqualByComparingTo("10");
    }

    @Test
    void procesadaNoPuedeVolverARechazada() {
        Venta v = nueva();
        v.marcarProcesada(BigDecimal.TEN, BigDecimal.ZERO, BigDecimal.TEN);
        assertThat(v.marcarRechazada("VALIDACION", "x")).isFalse();
        assertThat(v.getStatus()).isEqualTo(EstadoVenta.PROCESSED);
    }

    @Test
    void pendingPasaARejected() {
        Venta v = nueva();
        assertThat(v.marcarRechazada("VALIDACION", "cantidad<=0")).isTrue();
        assertThat(v.getStatus()).isEqualTo(EstadoVenta.REJECTED);
        assertThat(v.marcarProcesada(BigDecimal.ONE, BigDecimal.ZERO, BigDecimal.ONE)).isFalse();
    }
}
