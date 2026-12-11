# Flujograma

Fuente: `parametros-proyecto.md`.

Acá están las **decisiones** del pipeline. El orden entre procesos, sin ramas, está en `doc/diagrama-de-flujo.md`.

Hay dos algoritmos: el ingreso HTTP (síncrono, sin chain) y el worker (asíncrono, una sola liquidación).

## Ingreso: `POST /withdrawals`

```mermaid
flowchart TD
    inicio([Inicio POST /withdrawals]) --> key{Viene Idempotency-Key?}
    key -- No --> r400[Responder 400]
    r400 --> fin([Fin])
    key -- Sí --> existe{Ya hay un pedido con esa key?}
    existe -- No --> guardar[Persistir accepted con hash del body]
    guardar --> encolar[Encolar el id]
    encolar --> ok[Responder ese id]
    ok --> fin
    existe -- Sí --> mismo{El body coincide con el guardado?}
    mismo -- Sí --> replay[Responder el mismo id y el mismo cuerpo]
    replay --> fin
    mismo -- No --> r422[Responder 422]
    r422 --> fin
```

Reglas que cierran cada rama:

| Condición | Efecto | Persistencia y cola |
| --- | --- | --- |
| Sin `Idempotency-Key` | `400` | No se inserta ni se encola |
| Key nueva | Respuesta con el `id` nuevo y estado `accepted` | Una fila y un mensaje |
| Misma key y mismo body | El mismo `id` y el mismo cuerpo | No hay segunda fila ni segundo mensaje |
| Misma key y body distinto | `422` | La fila original no se modifica |

La respuesta de aceptación no espera el `tx_hash`. La liquidación sigue en el worker. El spec no fija si esa respuesta es 200 o 201.

## Worker

```mermaid
flowchart TD
    inicio([Llega un id por Redis]) --> leer[Leer la fila en Postgres]
    leer --> estado{Estado actual}
    estado -- settled --> fin([Fin: no se reenvía])
    estado -- failed --> fin
    estado -- accepted o processing --> proc[Marcar processing]
    proc --> usado{El vault ya tiene used para ese hash?}
    usado -- Sí --> cerrar[Marcar settled y completar tx_hash si el recibo está]
    cerrar --> fin
    usado -- No --> enviar[Llamar withdraw una vez]
    enviar --> resultado{Resultado}
    resultado -- Confirmado --> settled[Marcar settled y guardar tx_hash]
    settled --> fin
    resultado -- Error definitivo --> failed[Marcar failed]
    failed --> fin
    resultado -- Error transitorio --> cupo{Intentos dentro del tope?}
    cupo -- Sí --> reintento[Incrementar attempts y reencolar]
    reintento --> fin
    cupo -- No --> failed
```

## Cómo se evita la doble liquidación

1. Postgres admite una sola fila por `Idempotency-Key`, así que la API no encola dos pedidos.
2. Si la fila ya está en `settled` o `failed`, el worker termina sin llamar a la red.
3. Si un reintento llega después de una tx ya minada, `used[idempotencyHash]` en el vault corta la segunda transferencia.
4. Un error transitorio (RPC, timeout, red de testnet) reencola mientras `attempts` no pase el tope. Un error definitivo, o el tope agotado, deja la fila en `failed`.

El tope numérico no está en el spec: se fija al implementar la fase 2. El hash on-chain se deriva de la misma `Idempotency-Key`.

## `GET /withdrawals/:id`

No decide liquidación. Lee la fila y devuelve el estado actual (`accepted`, `processing`, `settled` o `failed`). Con `settled`, la respuesta incluye `tx_hash`.
