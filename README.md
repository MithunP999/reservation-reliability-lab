# reservation-reliability-lab

[![build](https://github.com/MithunP999/reservation-reliability-lab/actions/workflows/ci.yml/badge.svg)](https://github.com/MithunP999/reservation-reliability-lab/actions/workflows/ci.yml)

**Test report:** https://mithunp999.github.io/reservation-reliability-lab/

A booking + payment API built to show how double charges, retries and duplicate callbacks are tested.

## What this proves

This suite proves that a customer can't be charged twice for one booking by retrying with the same Idempotency-Key, by paying from two tabs at once with different keys, by the gateway sending the same callback twice, or by a late failure arriving after another payment has claimed the booking. It checks that a booking moves through the right states (HELD to PAYMENT_PENDING, then CONFIRMED or back to HELD) and only when the gateway callback says so. Every callback must carry a valid HMAC-SHA256 signature and a fresh timestamp, so forged or replayed callbacks are rejected. Hold expiry is tested with a controllable clock instead of sleeps, bookings, keys and processed events are stored in Postgres and survive a restart, and all 201 tests run on every push against a real Postgres, with results in the live report above.

## Bugs these tests caught

**Two keys, two charges.** Two payment requests with different `Idempotency-Key`s are two "new" requests, so idempotency alone can't stop both from reaching the gateway. Only the request that atomically moves the booking from `HELD` to `PAYMENT_PENDING` (a compare-and-set, now `UPDATE ... WHERE id = ? AND status = ?`) may charge. `ConcurrentDifferentKeyPaymentTest` sends 10 different keys at once, 20 times over, and expects one 201, nine 409s and one charge. With the claim replaced by a plain save, it failed 8 of 20 repetitions (measured on the earlier in-memory version).

**10.9 minor units became 10.** Money is `long` minor units, but by default Jackson accepted `"amountMinor": 10.9` and quietly cut it to 10, so the charge went through with 201. A row in `PaymentApiTest.invalidBodyReturns400` caught it. `spring.jackson.deserialization.accept-float-as-int: false` makes it a 400; remove that line and the row fails again (expected 400, got 201).

**A retry after a callback charged again.** A payment that gets a 503 is retried by the client with the same key. If the gateway's callback had already settled the booking (CONFIRMED or back to HELD), that retry still called the gateway. Spotted while building the first callback version and logged as a known gap; fixed in the follow-up change. `ResumeAfterCallbackApiTest` fails against the first callback version of `PaymentService` (all three retries charge again and return 201) and passes with the fix.

**A late failure freed another payment's claim.** Key A's charge is slow. Meanwhile A's FAILED callback frees the booking, and key B claims it and charges. Then A's 402 is handled, or a second FAILED event for A arrives, and the booking goes back to `HELD` because the release only checked the status. A third key could then charge again. Now the booking records which payment owns the claim (`claimed_by`), and every write after a claim is `UPDATE ... WHERE id = ? AND status = 'PAYMENT_PENDING' AND claimed_by = ?`, so a payment that lost the claim changes 0 rows. `LateFailureClaimTest` runs the whole sequence inside the slow charge, without sleeps. On the old code it failed (expected `PAYMENT_PENDING`, was `HELD`; and A's late gatewayRef overwrote B's). It passes now, and fails again with `AND claimed_by = ?` removed.

![Allure report: one payment test with its HTTP exchange](docs/allure-payment-test.png)

## API at a glance

Every error is an RFC 9457 `application/problem+json` body with a `code` field.

| Endpoint | Success | Errors (`code`) |
|---|---|---|
| `POST /bookings` | 201 + `Location`, booking `HELD` | 400 `VALIDATION_FAILED` |
| `GET /bookings/{id}` | 200 | 404 `BOOKING_NOT_FOUND` |
| `POST /bookings/{id}/cancel` | 200, booking `CANCELLED` | 404 `BOOKING_NOT_FOUND`, 409 `ILLEGAL_TRANSITION` |
| `POST /bookings/{id}/payments` | 201, payment `PENDING`, booking `PAYMENT_PENDING` | 400 `VALIDATION_FAILED`, 400 `IDEMPOTENCY_KEY_REQUIRED`, 402 `PAYMENT_DECLINED`, 404 `BOOKING_NOT_FOUND`, 409 `ILLEGAL_TRANSITION`, 409 `IDEMPOTENCY_IN_PROGRESS`, 422 `IDEMPOTENCY_KEY_REUSED`, 503 `GATEWAY_UNAVAILABLE` |
| `POST /webhooks/payment-gateway` | 200 `{"result": "APPLIED" \| "DUPLICATE" \| "IGNORED"}` | 400 `VALIDATION_FAILED` (the body must include `paymentId`, echoed from the charge), 401 `INVALID_SIGNATURE`, 401 `STALE_EVENT`, 404 `BOOKING_NOT_FOUND` |
| `GET /actuator/health` | 200 `{"status": "UP"}` | |

| Header | Direction | Meaning |
|---|---|---|
| `Idempotency-Key` | request, payments (required) | 1-64 characters from `A-Z a-z 0-9 _ -`. Sent on to the gateway, so its retries are deduplicated too. |
| `Idempotent-Replayed` | response, payments | `true` when the response is the stored result of an earlier request with the same key (201, 402, 404, 409 `ILLEGAL_TRANSITION`). |
| `X-Gateway-Signature` | request, webhook | `sha256=<hex>`: HMAC-SHA256 over `timestamp + "." + raw body`. |
| `X-Gateway-Timestamp` | request, webhook | Unix epoch seconds. Must be within 300s of the server's clock (`gateway.webhook-tolerance`). |

## Booking states

A charge's 201 leaves the booking `PAYMENT_PENDING`; only the gateway's callback confirms it. `PAYMENT_PENDING` never expires or cancels, because the money may still arrive.

```mermaid
stateDiagram-v2
    [*] --> HELD: POST /bookings
    HELD --> PAYMENT_PENDING: payment claims the booking
    HELD --> CANCELLED: cancel
    HELD --> EXPIRED: hold time passed, applied on the next read
    PAYMENT_PENDING --> CONFIRMED: SUCCEEDED callback for the owning payment
    PAYMENT_PENDING --> HELD: 402 decline or FAILED callback for the owning payment
    CONFIRMED --> [*]
    CANCELLED --> [*]
    EXPIRED --> [*]
```

## Payment flow

```mermaid
sequenceDiagram
    participant C as Client
    participant A as API
    participant G as Gateway
    C->>A: POST /bookings/{id}/payments, Idempotency-Key K
    A->>A: claim key K (payment P), claim booking HELD to PAYMENT_PENDING, owned by P
    loop up to 3 attempts on 5xx or timeout
        A->>G: POST /v1/charges, Idempotency-Key K, paymentId P
    end
    G-->>A: 201 PENDING
    A-->>C: 201 Payment, stored under K
    Note over G,A: later
    G->>A: POST /webhooks/payment-gateway SUCCEEDED, paymentId P
    A->>A: check signature and timestamp, claim eventId
    A->>A: PAYMENT_PENDING to CONFIRMED, only while P owns the booking
    A-->>G: 200 APPLIED
    C->>A: retry with the same key K
    A-->>C: stored 201, Idempotent-Replayed true, no second charge
```

## Test strategy

201 tests in the latest `clean verify` (each parameterised case and repetition counts once). The deliberately flaky lab tests are not part of it.

- **Unit (state machine, fake clock):** `BookingStatus`, `Booking`, expiry and webhook timestamp freshness. Where time matters, a `MutableClock` is moved forward instead of waiting. The rules are checked without HTTP.
- **Persistence (Testcontainers):** one real Postgres 17 for the whole run, with empty tables before each test. The Flyway migration runs on an empty database, two racing inserts of one event id are decided by the primary key, and after an app restart a paid booking is still `CONFIRMED`, its key replays and its callback is a duplicate.
- **API (REST Assured over real HTTP):** every endpoint on a random port, with status codes, problem bodies and headers. These test what a client actually sees, including the JSON errors.
- **Gateway (WireMock):** the real HTTP client against a stubbed gateway: 500 then 201, a response slower than the read timeout, 402, and retries exhausted to 503. Timeouts and retries only show up on a real socket.
- **Callbacks:** HMAC signature, replay window (±300s, edited timestamp, missing timestamp), duplicate and 10 concurrent deliveries of one event, plus a WireMock end-to-end test where the stubbed gateway itself posts the webhook twice. A callback must apply exactly once, and only when it is genuine and fresh.
- **Idempotency:** the same key in sequence and 10 at once, 10 different keys at once, and a retry after a callback already settled the booking. Each one checks that the gateway is called once.
- **Claim ownership:** a late 402, a late FAILED or SUCCEEDED callback, a late gatewayRef and a retry from a payment that lost the claim each leave the current owner's booking untouched. A SUCCEEDED for a stale payment is logged at WARN.

## Run it

Prerequisites: JDK 21 and a running Docker. Maven comes with the wrapper.

Build and run all tests; they start their own Postgres (Windows PowerShell, then macOS/Linux):

```powershell
.\mvnw.cmd -B clean verify
```

```bash
./mvnw -B clean verify
```

Start Postgres and the app on http://localhost:8080:

```powershell
docker compose up -d
.\mvnw.cmd spring-boot:run
```

Or run `.\mvnw.cmd spring-boot:test-run`, which starts the app with a throwaway Postgres and needs no compose.

Bookings work locally. Payments return 503 `GATEWAY_UNAVAILABLE`, because nothing is listening at the fictional gateway URL (`gateway.base-url`, `http://localhost:8089`). The tests use a fake gateway and WireMock instead.

```powershell
Invoke-RestMethod -Method Post http://localhost:8080/bookings -ContentType 'application/json' -Body '{"eventId": "workshop-42", "seats": 2, "customerEmail": "ada@example.com"}'
```

Local Allure report:

```powershell
.\mvnw.cmd -B clean verify allure:report
jwebserver -p 8090 -d "$PWD\target\site\allure-maven-plugin"
```

Then open http://localhost:8090. The report is in `target\site\allure-maven-plugin\index.html`, but it loads its data over HTTP, so it needs a server (`jwebserver` ships with the JDK); stop it with Ctrl+C. Keep `clean`: an old report folder can make the next `allure:report` fail on Windows.

## Flaky-test lab

Five real flaky patterns against this app: timing, test order, async, time zone and unordered SQL. Each has a deliberately flaky test, tagged `flaky-lab` and never run by `verify`, and a fixed test in the normal suite. The `flaky-lab` workflow runs the flaky tests nightly in three time zones, with reruns, and reports which ones flaked in its summary. A broken lab fails the job; flakes don't. [docs/flaky-lab.md](docs/flaky-lab.md) has the symptom, how it was detected, the root cause, the fix and the lesson for each case, plus the quarantine policy.

## Not yet

- Recovery after a crash during a charge: the key stays `IN_PROGRESS`, so retries with it get 409.
- Cleanup of old idempotency keys and event ids.
- Refunds: a SUCCEEDED callback for a payment that no longer owns the booking means money was taken; today it is only logged at WARN.
- Contract tests (Pact) for the gateway.
- UI tests (Playwright).
- Webhook secret rotation.
- Mutation testing (PIT).

Personal project. Fictional domain; no client code, data or names.
