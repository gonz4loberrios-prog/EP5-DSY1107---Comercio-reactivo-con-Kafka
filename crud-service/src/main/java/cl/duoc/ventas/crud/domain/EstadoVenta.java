package cl.duoc.ventas.crud.domain;

/**
 * Ciclo de vida de una venta.
 * PENDING -> PROCESSED (ms-procesamiento publicó ventas-procesadas)
 * PENDING -> REJECTED  (ms-validador o regla de negocio publicó ventas-rechazadas)
 * PROCESSED y REJECTED son estados finales: cualquier evento posterior se ignora (idempotencia).
 */
public enum EstadoVenta {
    PENDING, PROCESSED, REJECTED;

    public boolean puedeTransicionarA(EstadoVenta destino) {
        return this == PENDING && (destino == PROCESSED || destino == REJECTED);
    }
}
