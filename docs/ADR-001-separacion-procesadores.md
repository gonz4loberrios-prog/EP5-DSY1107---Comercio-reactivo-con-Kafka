# ADR-001 — Separar validación y procesamiento de negocio en dos microservicios

**Estado:** aceptado · **Fecha:** 2026-12-14

## Contexto
Las ventas llegan a `ventas-raw` desde el Outbox del CRUD, y podrían llegar desde otros productores. Algunas vienen mal formadas: JSON roto, campos faltantes, cantidad 0, producto sin precio. Otras son válidas pero hay que calcularles total y descuento, deduplicarlas y agregarlas por ventana de tiempo.

## Decisión
Dos servicios **desplegables por separado**, conectados por el topic `ventas-validadas`:

| | ms-validador | ms-procesamiento |
|---|---|---|
| Pregunta que responde | ¿El evento está bien formado? | ¿Cuánto vale y cómo se cuenta? |
| Tecnología | Spring Kafka (consumidor sin estado) | Kafka Streams (con estado: dedupe y ventanas) |
| Entrada | `ventas-raw` (contrato `VentaSolicitada` v1) | `ventas-validadas` (contrato `VentaValidada` v1) |
| Salidas | `ventas-validadas`, `ventas-raw-dlq`, `ventas-rechazadas` | `ventas-procesadas`, `ventas-rechazadas`, `ventas-agregadas` |
| Reglas | esquema, tipos, UUID, eventTime parseable y no futuro, 1–100 ítems, cantidad 1–100, precio > 0, normalización | dedupe por eventId, subtotal, descuento 10 % ≥ $100.000, límite $2.000.000, ventana 1 min + 30 s de gracia por eventTime |
| Estado | ninguno | store de idempotencia + store de ventanas (changelog RF=2) |

## Razones
1. **Responsabilidad y contrato claros.** Lo que llega a `ventas-validadas` ya cumple el esquema, así que el MS de negocio no repite validaciones defensivas y sus reglas se prueban aisladas (`NegocioTopologyTest`).
2. **Fallos aislados.** Un payload basura termina en la DLQ sin entrar al procesador con estado. El validador nunca lanza excepción por datos: los desvía y sigue con el siguiente mensaje.
3. **Escalado independiente.** El validador no tiene estado y escala sin costo. El de negocio escala hasta el número de particiones (3) y su estado se restaura desde el changelog.
4. **Reprocesamiento.** Si cambia una regla de negocio, se puede reprocesar `ventas-validadas` (retención 3 días) sin volver a validar.
5. **Evolución.** El esquema de entrada puede versionarse (`schemaVersion`) en el validador sin tocar el cálculo.

## Costos aceptados
- Un topic intermedio más: almacenamiento, latencia de un salto extra (~ms) y otro consumer group que monitorear (lag).
- Dos despliegues, dos pipelines de build y más métricas.
- El contrato `VentaValidada` debe versionarse con cuidado porque ahora es una interfaz pública entre equipos.

## Alternativa descartada
Un solo servicio con dos clases. Es más simple de operar, pero acopla los fallos (un bug de validación tumba el cálculo), no permite escalar por separado y no cumple la separación evaluada.
