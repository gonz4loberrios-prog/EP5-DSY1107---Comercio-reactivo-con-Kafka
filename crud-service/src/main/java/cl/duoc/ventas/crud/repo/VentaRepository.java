package cl.duoc.ventas.crud.repo;

import cl.duoc.ventas.crud.domain.EstadoVenta;
import cl.duoc.ventas.crud.domain.Venta;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface VentaRepository extends JpaRepository<Venta, UUID> {
    Optional<Venta> findByEventId(String eventId);
    List<Venta> findByStatusOrderByUpdatedAtDesc(EstadoVenta status);
    List<Venta> findTop50ByClienteIdOrderByCreatedAtDesc(String clienteId);
}
