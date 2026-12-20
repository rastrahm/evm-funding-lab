# Flujograma

Fuente de diseño: `parametros-proyecto.md`. Las decisiones de abajo son las del código.

El orden entre procesos, sin ramas, está en [diagrama-de-flujo-ES.md](diagrama-de-flujo-ES.md).

Hay dos algoritmos: el ingreso HTTP, síncrono y sin chain, y el worker, asíncrono y con una sola liquidación.

## Ingreso: `POST /withdrawals`

```mermaid
flowchart TD
    inicio([Inicio POST /withdrawals]) --> key{Viene Idempotency-Key?}
    key -- No --> r400[Responder 400]
    r400 --> fin([Fin])
    key -- Sí --> existe{Ya hay un pedido con esa key?}
    existe -- No --> guardar[Persistir accepted con el hash del body]
    guardar --> encolar[Encolar uuid:1]
    encolar --> ok[Responder 201 con ese id]
    ok --> fin
    existe -- Sí --> mismo{El body coincide con el guardado?}
    mismo -- Sí --> replay[Responder 200 con el mismo id]
    replay --> fin
    mismo -- No --> r422[Responder 422]
    r422 --> fin
```

| Condición | Efecto | Persistencia y cola |
| --- | --- | --- |
| Sin `Idempotency-Key` | `400` `Idempotency-Key header is required` | No se inserta ni se encola |
| Key nueva y body válido | `201`, `id` nuevo, estado `accepted` | Una fila y un mensaje `uuid:1` |
| Misma key y mismo body | `200`, el mismo `id` y el estado vigente | No hay segunda fila ni segundo mensaje |
| Misma key y body distinto | `422` | La fila original no se modifica |
| Body ilegible o id inválido en el `GET` | `400` | No se inserta |

La respuesta `201` no espera el `tx_hash`. La liquidación sigue en el worker. Un insert que pierde la carrera por la key única relee la fila ganadora y cae en replay o en `422`.

## Worker

El mensaje es `uuid:attempt`. El intento 1 sale del alta. Un reintento encola el intento siguiente.

```mermaid
flowchart TD
    inicio([Llega uuid:attempt]) --> leer[Leer la fila]
    leer --> falta{Existe?}
    falta -- No --> fin([Fin])
    falta -- Sí --> terminal{settled o failed?}
    terminal -- Sí --> fin
    terminal -- No --> claim{claimAttempt toma el intento?}
    claim -- No --> fin
    claim -- Sí --> rail[SettlementPort.settle]
    rail --> resultado{Resultado}
    resultado -- Confirmed --> settled[markSettled con tx_hash]
    settled --> fin
    resultado -- Definitive --> failed[markFailed]
    failed --> fin
    resultado -- Transient --> cupo{attempt >= 3?}
    cupo -- Sí --> failed
    cupo -- No --> reintento[Encolar uuid:attempt+1]
    reintento --> fin
```

`claimAttempt` compara y cambia: el intento 1 solo pasa de `accepted` con `attempts = 0` a `processing` con `attempts = 1`. Un intento posterior solo avanza si el estado es `processing` y `attempts` es el intento anterior. Si otro hilo ya lo tomó, `claimAttempt` vuelve vacío y este hilo no llama al riel.

`used[hash]` lo mira el adapter, no el worker. Si el hash ya está usado, el adapter recupera el `tx_hash` del log `WithdrawalSettled` y devuelve `Confirmed`. El worker solo ve `Confirmed`, `Transient` o `Definitive`.

## Cómo se evita la doble liquidación

1. Postgres admite una sola fila por `Idempotency-Key`, y la API encola solo cuando el insert es nuevo.
2. Si la fila ya está en `settled` o `failed`, el worker termina sin llamar al riel.
3. `claimAttempt` deja pasar un solo handler por intento. `markSettled` y `markFailed` exigen el mismo `attempts`.
4. Si un reintento llega después de una tx ya minada, `used[idempotencyHash]` revierte la segunda transferencia y el adapter cierra con el hash original.
5. Un transitorio reencola mientras el intento sea menor que 3. El intento 3 que falla, o un error definitivo, deja la fila en `failed`.

## `GET /withdrawals/{id}`

No decide liquidación. Un id que no es UUID responde `400`. Una fila ausente responde `404` `withdrawal not found`. La fila existe: devuelve `id`, `amount`, `token`, `to`, `status` y `tx_hash`. `tx_hash` es null hasta `settled`.
