# Planificación del proyecto

Fuente: `parametros-proyecto.md`.

Autorización de este documento: el 2026-12-11 se pidió redactar la planificación. Este archivo es ese entregable. **No ejecuta ninguna fase.** El propio spec exige un verbo explícito antes de implementar la fase 0, la 1, la 2, la 3 o la 4.

## Objetivo

Dejar un lab hosteable que demuestre un retiro EVM:

`accepted → processing → settled`, con `tx_hash` en testnet.

Si la RPC falla, el mismo criterio de done acepta un stub documentado. El README tiene que decir que es testnet de laboratorio, no mainnet ni un exchange.

El contrato HTTP y los estados coinciden a propósito con `solana-funding-lab` y con el off-chain de `nest-settlement-lab`, para comparar stacks sobre el mismo problema.

## Alcance v1

| Entra | No entra |
| --- | --- |
| API Java 21 + Spring Boot 3 | UI, OAuth, KYC |
| Postgres como fuente de verdad | Kafka, multi-tenant |
| Redis y un worker | Mainnet y custodia real |
| Idempotencia HTTP y una sola liquidación | Bridge, account abstraction completa |
| Vault Foundry `0.8.24` con `used[bytes32]` | Mezclar este repo con `evm-smart-contracts-suite` |
| JAR + systemd, Postgres y Redis nativos, checklist y README | Solana dentro de este repo |

Idioma del código y de los commits: inglés. Documentación: español.

## Parámetros todavía abiertos

El spec los nombra y no les asigna valor. Se cierran en la fase donde hacen falta, no en este plan.

| Parámetro | Se cierra en | Opciones que ya deja el spec |
| --- | --- | --- |
| Maven o Gradle | Fase 0 | `pom.xml` o `build.gradle.kts` |
| Acceso a Postgres | Fase 0 | Spring Data JDBC, con SQL simple |
| Tope de reintentos y qué error es transitorio | Fase 2 | Transitorio reencola; definitivo, o tope agotado, pasa a `failed` |
| Red y `chainId` | Fase 3 | Testnet: Sepolia u otra, documentada |
| Token | Fase 3 | ERC-20 de lab o faucet token documentado |
| Cliente chain | Fase 3 | web3j o equivalente |
| Licencia | Fase 4, si se publica | MIT, solo sugerida |

## Estructura prevista

```
evm-funding-lab/
├── parametros-proyecto.md
├── doc/
├── README.md
├── README.es.md
├── backend/
├── contracts/
└── scripts/
```

`doc/` es documentación de diseño. El código de `backend/`, `contracts/` y `scripts/` aparece cuando se autorice la fase correspondiente.

## Fases

```mermaid
flowchart LR
    f0[Fase 0 Skeleton] --> f1[Fase 1 HTTP e idempotencia]
    f1 --> f2[Fase 2 Worker y stub]
    f0 --> c[Contrato Foundry]
    c --> f3[Fase 3 Adapter testnet]
    f2 --> f3
    f3 --> f4[Fase 4 Server y README]
```

El contrato puede escribirse en paralelo a las fases 1 y 2 porque no necesita la API. La fase 3 es la que une el worker con ese contrato. No se saltea el orden de integración.

| Fase | Entrega | Tamaño relativo | Lista cuando |
| --- | --- | --- | --- |
| 0 | Proyecto Spring Boot, `GET /health`, schema `withdrawals` | Chico | El proceso levanta, `/health` responde y la tabla existe en Postgres local |
| 1 | `POST /withdrawals`, `GET /withdrawals/:id`, reglas de idempotencia, sin chain | Medio | Misma key y mismo body devuelven el mismo `id`; body distinto responde `422`; sin key responde `400`. Hay test de API |
| 2 | Worker, estados y riel stub | Medio | `accepted → processing → settled \| failed` sin RPC. Un reintento no crea otra liquidación lógica. Test de no doble settle |
| 3 | `LabVault` en Foundry y adapter Java de testnet | Grande | El contrato rechaza un segundo `withdraw` del mismo hash. El worker real persiste `tx_hash`, o queda escrito el camino de stub si la RPC no alcanza |
| 4 | JAR con systemd, checklist y README | Medio | En el server se puede mostrar `accepted → settled` con `tx_hash`, o el stub documentado |

El tamaño relativo es una estimación de planificación para ordenar el trabajo de una sola persona. No es un compromiso de fechas.

### Fase 0 — Skeleton

- Módulo `backend/` en Java 21 y Spring Boot 3. Controllers finos; idempotencia y liquidación en Java puro.
- Configuración de Postgres nativo.
- Tabla del pedido: key única, hash del body, `amount`, `token`, `to`, estado, `tx_hash` vacío, intentos, marcas de tiempo.
- `GET /health`.

### Fase 1 — HTTP e idempotencia

- `POST /withdrawals` con header `Idempotency-Key`.
- `GET /withdrawals/:id`.
- Evaluador de key: alta, replay o `422`.
- Tests de los tres casos. Todavía sin worker y sin RPC.

### Fase 2 — Worker y stub

- Cola Redis, con listener Spring o un consumo propio.
- Transiciones `accepted → processing → settled | failed`.
- Adapter stub detrás del mismo puerto que después usará web3j.
- Reintento acotado frente a error definitivo.
- Test de que la misma key no liquida dos veces del lado off-chain.

### Fase 3 — Contrato y testnet

- `contracts/` con Foundry y Solidity `0.8.24`.
- `withdraw(to, amount, idempotencyHash)` y `used[bytes32]`.
- Tests Foundry del anti-replay.
- Adapter Java contra la testnet documentada.
- Smoke: una liquidación real o, si la RPC falla, stub documentado. El criterio de done del spec admite las dos salidas.

### Fase 4 — Server y demo

- JAR y unidad systemd.
- Postgres y Redis instalados en el server.
- `scripts/` con el deploy de testnet y el checklist `curl` + `cast`.
- `README.md` y `README.es.md`: lab, testnet, comparación con el lab Solana solo cuando ese lab también esté demostrable.

## Hitos

| Hito | Evidencia |
| --- | --- |
| H0 | `/health` en local y schema aplicado |
| H1 | Tres respuestas de idempotencia cubiertas por test |
| H2 | Corrida stub de punta a punta y test de no doble settle |
| H3 | Test Foundry del mapping `used` y un `tx_hash` de testnet o el stub escrito |
| H4 | Demo en el server y README que no afirma mainnet |

## Riesgos

| Riesgo | Efecto | Mitigación ya prevista por el spec o por el diseño |
| --- | --- | --- |
| RPC de testnet inestable | No hay `tx_hash` real el día de la demo | El done admite stub documentado |
| Reintento del worker después de una tx minada | Segunda transferencia | `used[bytes32]` más fila única por key |
| Key repetida con otro body | Dos liquidaciones para la misma key | `422` y `bodyHash` antes de encolar |
| Clave privada o `.env` en git | Secreto publicado | `.gitignore` de env, PEM y broadcasts locales de Anvil |
| Presentar el lab como producto de custodia | El README miente el alcance | Textos fijos: testnet / lab, sin fondos de clientes |

## Orden de portfolio

El spec recomienda terminar antes la demo de `solana-funding-lab` y después este repo, reutilizando el mismo contrato HTTP y los mismos estados. Este plan no mueve ese orden: solo deja `evm-funding-lab` listo para arrancar en la fase 0 cuando haya una orden explícita.

## Criterio de done global

El servicio Java vive en el server y se puede demostrar un withdrawal `accepted → settled` con `tx_hash` en testnet, o un stub documentado si la RPC falla.

## Documentación de diseño ya escrita

| Archivo | Contenido |
| --- | --- |
| `doc/diagrama-de-clases.md` | Modelo v1 y responsabilidades |
| `doc/diagrama-de-flujo.md` | Componentes y secuencia del camino feliz |
| `doc/flujograma.md` | Decisiones de idempotencia y del worker |
| `doc/casos-de-uso.md` | UC-01 a UC-08 |
| `doc/planificacion-del-proyecto.md` | Este plan |
