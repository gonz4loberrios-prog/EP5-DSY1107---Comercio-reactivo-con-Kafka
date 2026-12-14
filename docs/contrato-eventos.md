# Contrato de eventos, estados y topics

Todos los eventos son JSON UTF-8 con `schemaVersion` (actual: **1**). La clave Kafka es `ventaId`, salvo en los repartition internos y en `ventas-agregadas`. El header `correlationId` viaja en cada mensaje.

**Versionado:** los cambios compatibles (agregar campos opcionales) mantienen la versión. Un cambio incompatible sube `schemaVersion` y el validador acepta la versión nueva y la anterior durante la transición. Las versiones desconocidas van a la DLQ con `SCHEMA_VERSION_NO_SOPORTADA`.

## VentaSolicitada — `ventas-raw` (productor: Outbox del crud-service)
```json
{ "schemaVersion": 1, "eventType": "VentaSolicitada",
  "eventId": "7c1e…", "ventaId": "3f1c2b9e-…", "correlationId": "a9…",
  "clienteId": "<oid Entra>", "tiendaId": "T-01", "eventTime": "2026-12-14T15:00:10Z",
  "items": [ { "productoId": "P-001", "cantidad": 2, "precioUnitario": 29990 } ] }
```
## VentaValidada — `ventas-validadas` (ms-validador)
Igual que la anterior, normalizada: `tiendaId` en mayúsculas, `eventTime` en UTC, más `validatedAt`.

## VentaProcesada — `ventas-procesadas` (ms-procesamiento)
```json
{ "schemaVersion": 1, "eventType": "VentaProcesada", "ventaId": "…", "eventId": "…", "correlationId": "…",
  "tiendaId": "T-01", "eventTime": "…", "subtotal": 105970, "descuento": 10597, "total": 95373, "processedAt": "…" }
```
## VentaRechazada — `ventas-rechazadas` (ms-validador o ms-procesamiento)
```json
{ "schemaVersion": 1, "eventType": "VentaRechazada", "ventaId": "…", "eventId": "…", "correlationId": "…",
  "etapa": "VALIDACION | NEGOCIO", "motivo": "CANTIDAD_MENOR_O_IGUAL_A_CERO", "rechazadoEn": "…" }
```
## DLQ — `ventas-raw-dlq`
El **payload original sin modificar**. Los headers llevan `x-motivo`, `x-etapa`, `x-original-topic`, `x-original-partition`, `x-original-offset`, `x-rechazado-en` y `correlationId`.

## VentasAgregadasVentana — `ventas-agregadas` (clave `tiendaId@windowStart`)
```json
{ "schemaVersion": 1, "eventType": "VentasAgregadasVentana", "tiendaId": "T-01",
  "windowStart": "2026-12-14T15:00:00Z", "windowEnd": "2026-12-14T15:01:00Z", "cantidadVentas": 3, "montoTotal": "250000" }
```

## Estados de la venta
| Desde | Evento | Hacia | Quién |
|---|---|---|---|
| — | POST /api/ventas aceptado | **PENDING** (+ fila outbox, misma transacción) | crud-service |
| PENDING | `VentaProcesada` | **PROCESSED** | crud-service (consumer) |
| PENDING | `VentaRechazada` (VALIDACION o NEGOCIO) | **REJECTED** | crud-service (consumer) |
| PROCESSED / REJECTED | cualquier evento | sin cambio (idempotente, métrica `crud_ventas_transicion_ignorada`) | crud-service |

El panel consulta `GET /api/ventas/procesadas`, que hace `WHERE status = 'PROCESSED'` en el CRUD.

## Topics
| Topic | Part. | RF | min.isr | Retención | Por qué |
|---|---|---|---|---|---|
| ventas-raw | 3 | 2 | 1 | 7 d | Entrada; permite re-validar una semana |
| ventas-validadas | 3 | 2 | 1 | 3 d | Intermedio; reprocesar negocio si cambia una regla |
| ventas-procesadas | 3 | 2 | 1 | 7 d | El CRUD lo consume; margen si la BD cae |
| ventas-rechazadas | 3 | 2 | 1 | 14 d | Auditoría de rechazos |
| ventas-raw-dlq | 3 | 2 | 1 | 30 d | Investigación manual y reproceso |
| ventas-agregadas | 3 | 2 | 1 | 7 d, **compact** | Solo importa el último valor por tienda y ventana |
| internos Kafka Streams | 3 | 2 | 1 | — | `replication.factor=2` en la configuración del Streams |

- **3 particiones:** paralelismo hasta 3 réplicas por consumer group (se demuestra con `docker service scale examen_ms-procesamiento=3`).
- **RF=2:** solo hay 2 brokers, y el RF no puede superar el número de brokers.
- **min.insync.replicas=1 con acks=all:** con un broker caído se sigue escribiendo. Es un trade-off: mientras solo queda una réplica, perder ese broker pierde datos. Con min.isr=2, la caída de un broker detendría las escrituras.
