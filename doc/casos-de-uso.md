# Casos de uso

Fuente: `parametros-proyecto.md`. Alcance v1: pipeline de retiro en un lab EVM. No es un exchange ni un custodio.

## Actores

| Actor | Tipo | Qué hace en v1 |
| --- | --- | --- |
| Solicitante | Persona o sistema externo | Pide un retiro y consulta su estado |
| Worker | Sistema | Saca el pedido de Redis y lo liquida |
| Operador del lab | Persona | Despliega el JAR, el contrato de testnet y corre el smoke |
| LabVault | Sistema externo (contrato) | Transfiere el ERC-20 una sola vez por hash |
| RPC de testnet | Sistema externo | Acepta la tx y devuelve el recibo. Sepolia u otra red documentada |

## Diagrama

```mermaid
flowchart LR
    solicitante([Solicitante])
    operador([Operador del lab])
    worker([Worker])
    vault([LabVault])
    rpc([RPC testnet])

    uc01[UC-01 Solicitar retiro]
    uc02[UC-02 Consultar retiro]
    uc03[UC-03 Consultar salud]
    uc04[UC-04 Procesar retiro]
    uc05[UC-05 Liquidar en testnet]
    uc06[UC-06 Reintentar error transitorio]
    uc07[UC-07 Cerrar como failed]
    uc08[UC-08 Desplegar y demostrar el lab]

    solicitante --- uc01
    solicitante --- uc02
    solicitante --- uc03
    operador --- uc03
    operador --- uc08
    worker --- uc04
    uc04 -->|incluye| uc05
    uc06 -.->|extiende| uc04
    uc07 -.->|extiende| uc04
    uc05 --- vault
    uc05 --- rpc
    uc08 --- vault
```

## UC-01 Solicitar retiro

| | |
| --- | --- |
| Actor | Solicitante |
| Precondición | La API y Postgres responden |
| Disparador | `POST /withdrawals` |

**Flujo principal**

1. El solicitante envía `Idempotency-Key`, `amount`, `token` y `to`.
2. El sistema comprueba que la key no existe.
3. Persiste el pedido en `accepted` y encola su `id`.
4. Responde ese `id` sin esperar la transacción.

**Alternativas**

- **1a. Sin key.** Responde `400`. No hay fila ni mensaje.
- **2a. Misma key y mismo body.** Responde el mismo `id` y el mismo cuerpo. No crea otro pedido.
- **2b. Misma key y body distinto.** Responde `422`. La fila existente queda igual.

**Postcondición del flujo principal.** Una fila `accepted` y un único mensaje en Redis para esa key.

## UC-02 Consultar retiro

| | |
| --- | --- |
| Actor | Solicitante |
| Precondición | El solicitante conoce el `id` devuelto en UC-01 |
| Disparador | `GET /withdrawals/:id` |

**Flujo principal**

1. El sistema lee la fila en Postgres.
2. Devuelve el estado actual.
3. Si el estado es `settled`, la respuesta incluye `tx_hash`.

**Postcondición.** Ninguna escritura. Este caso no liquida ni reencola.

## UC-03 Consultar salud

| | |
| --- | --- |
| Actores | Solicitante, operador del lab |
| Disparador | `GET /health` |

**Flujo principal.** La API responde liveness. No lee retiros, no toca Redis y no llama a la RPC.

## UC-04 Procesar retiro

| | |
| --- | --- |
| Actor | Worker |
| Precondición | Hay un `id` en Redis cuyo pedido está `accepted`, o `processing` tras un reintento aún válido |
| Disparador | Mensaje de la cola |
| Incluye | UC-05 |

**Flujo principal**

1. El worker lee la fila.
2. Si ya está `settled` o `failed`, termina sin enviar otra transacción.
3. Marca `processing`.
4. Ejecuta UC-05.
5. Si la liquidación confirma, marca `settled` y guarda `tx_hash`.

**Postcondición.** El pedido queda `settled`, o pasa a UC-06 o UC-07.

## UC-05 Liquidar en testnet

| | |
| --- | --- |
| Actor | Worker, a través del adapter |
| Sistemas | LabVault, RPC de testnet |
| Precondición | Pedido en `processing`. Red de testnet documentada con su `chainId` |

**Flujo principal**

1. El adapter calcula `idempotencyHash` a partir de la `Idempotency-Key`.
2. Si `used[hash]` ya es verdadero, no transfiere de nuevo y el worker cierra `settled` con el recibo disponible.
3. Si el hash está libre, llama `withdraw(to, amount, idempotencyHash)`.
4. El vault transfiere ERC-20 de la tesorería de lab y marca el hash.
5. El adapter devuelve la confirmación y el `tx_hash`.

**Postcondición.** Como mucho una transferencia para esa key. Todo ocurre en testnet.

## UC-06 Reintentar error transitorio

| | |
| --- | --- |
| Actor | Worker |
| Relación | Extiende UC-04 |
| Disparador | Fallo transitorio de RPC, timeout o red, con intentos todavía bajo el tope |

**Flujo.** Incrementa `attempts` y vuelve a encolar el mismo `id`. No abre otro pedido ni otro hash.

**Postcondición.** La fila sigue pendiente de liquidación. Sigue habiendo una sola key.

## UC-07 Cerrar como failed

| | |
| --- | --- |
| Actor | Worker |
| Relación | Extiende UC-04 |
| Disparador | Error definitivo, o tope de reintentos agotado |

**Flujo.** Marca `failed`. No encola de nuevo y no llama otra vez a `withdraw` para esa key.

**Postcondición.** El pedido queda terminal, sin `tx_hash` de liquidación exitosa.

## UC-08 Desplegar y demostrar el lab

| | |
| --- | --- |
| Actor | Operador del lab |
| Precondición | Fases 0 a 3 listas. Postgres y Redis nativos en el server |

**Flujo principal**

1. Despliega `LabVault` (y el ERC-20 de lab, si el token no es un faucet ya documentado) en la testnet elegida.
2. Publica el JAR con systemd.
3. Corre el checklist: `curl` contra `/health` y `/withdrawals`, y `cast` o el script de `scripts/` contra la testnet.
4. Muestra un retiro que pasa de `accepted` a `settled` con `tx_hash`.

**Alternativa.** Si la RPC no está disponible, la demo usa el stub documentado. El README lo dice de forma explícita. No se presenta como mainnet ni como custodia de clientes.

## Trazabilidad

| Caso | Contrato HTTP o pieza | Estado que deja |
| --- | --- | --- |
| UC-01 | `POST /withdrawals` | `accepted`, o sin fila |
| UC-02 | `GET /withdrawals/:id` | Sin cambio |
| UC-03 | `GET /health` | Sin cambio |
| UC-04 + UC-05 | Worker, web3j, `LabVault.withdraw` | `settled` + `tx_hash` |
| UC-06 | Worker + Redis | Sigue en curso, `attempts` mayor |
| UC-07 | Worker + Postgres | `failed` |
| UC-08 | JAR, systemd, Foundry, `scripts/` | Demo hosteada en testnet o stub documentado |

## Fuera de estos casos

Mainnet, custodia real, KYC, UI, OAuth, Kafka, multi-tenant, account abstraction, bridge cross-chain y cualquier riel que no sea este EVM de lab. Solana y el multi-riel viven en `solana-funding-lab` y `pasarela`.
