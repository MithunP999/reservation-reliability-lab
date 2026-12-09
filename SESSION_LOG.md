# Session Log

## Slice 1: scaffold-ci (branch `slice-1-scaffold-ci`)

- Generated the project with Spring Initializr (Boot 4.2.0, Java 21, groupId
  `io.github.mithunp999`, artifactId `reservation-lab`, package
  `io.github.mithunp999.reservationlab`, dependencies `web,validation,actuator`).
  Deleted only `HELP.md` from the generated zip.
- Added `* text=auto` to the generated `.gitattributes` (kept its
  `mvnw eol=lf` / `*.cmd eol=crlf` rules).
- Pinned `io.rest-assured:rest-assured:6.3.0` as a test dependency in `pom.xml`
  (not managed by the Boot BOM). No other managed versions overridden.
- Marked `mvnw` executable in git (`git update-index --chmod=+x mvnw`) — verified
  `git ls-files -s mvnw` is `100755` and `git ls-files --eol mvnw` is `i/lf`.
- Renamed `application.properties` to `application.yml`; exposed only the
  `health` actuator endpoint (`management.endpoints.web.exposure.include=health`).
- Added `common/ClockConfig.java` with a `Clock.systemUTC()` bean for later
  slices to inject.
- Added `HealthApiTest` (`@SpringBootTest(webEnvironment = RANDOM_PORT)` +
  REST Assured) asserting `GET /actuator/health` returns 200 and
  `status == "UP"`. Kept the Initializr-generated
  `ReservationLabApplicationTests` smoke test as is.
- Extended `.gitignore` with `CLAUDE.local.md`, `.env`, `.env.*`, `.allure/`,
  `allure-results/`.
- Added `.claude/settings.json` with deny rules on force-push/push-to-main/
  merge/`gh pr merge` (Bash + PowerShell) and an ask rule on any other
  `git push`; denies reading `.env`/`.env.*`.
- Added `.github/pull_request_template.md` with the four required sections.
- Added `.github/workflows/ci.yml` (provided by Max): runs `./mvnw -B verify`
  on push to `main` and on pull requests, Java 21 Temurin via
  `actions/setup-java@v6`.
- Verified locally: `.\mvnw.cmd -B verify` → BUILD SUCCESS, 2/2 tests pass
  (local `JAVA_HOME` had to be overridden to the installed JDK 21 for the
  build command — the machine's default `JAVA_HOME` points at JDK 11).
- Squash-merged to `main` as PR #1 (commit 63e7fd0); branch `slice-1-scaffold-ci` deleted.

## Slice 2: booking-state-machine (branch `slice-2-booking-state-machine`)

- Branched from `main`. Reordered `.gitattributes` so `* text=auto` is first and the specific `/mvnw` and `*.cmd` rules come after it.
- Wrote tests first: `MutableClock` (getZone/withZone/instant/advance), `BookingExpiryTest`, `BookingTest`; `ReservationLabApplicationTests` now asserts `booking.hold-duration` binds to 10m. `BookingStatusTransitionTest` left to Max.
- Added `BookingStatus.canMoveTo` (switch, no default), `IllegalTransitionException`, `Booking` record, `BookingProperties` (+ `booking.hold-duration: 10m`, `@ConfigurationPropertiesScan`), `BookingRepository` + `InMemoryBookingRepository`.
- `.\mvnw.cmd -B verify` -> BUILD SUCCESS, 9 tests pass, no `Thread.sleep` in `src/`. Committed on the branch; nothing pushed.
- Fixed misplaced `junit-jupiter-params` dependency in `pom.xml` (was outside `<dependencies>`); added Max's `BookingStatusTransitionTest`. `verify` green, 34 tests.

## Slice 3: booking-api (branch `slice-3-booking-api`)

- Branched from `main` (b7291c1, slice 2 merged as PR #2). Housekeeping commit: merged `includeCoAuthoredBy: false` into the existing `.claude/settings.json` (kept its deny/ask rules) and added the no-attribution rule to `CLAUDE.md`. `spring-boot-starter-validation` was already in `pom.xml`.
- Test support first: `MutableClock.reset`, `TestClockConfig` (@Primary MutableClock), `ApiTestBase` (RANDOM_PORT, resets clock + repository), `HealthApiTest` moved onto it; wrote `BookingApiTest` (create, get, 404, cancel, cancel twice 409, expiry).
- Added `CreateBookingRequest` (seats `Integer`, @NotNull @Min(1) @Max(6)), `BookingResponse`, `BookingNotFoundException`, `BookingService`, `BookingController`, `InMemoryBookingRepository.deleteAll()`, and `common/ApiExceptionHandler` (VALIDATION_FAILED for bean validation and unreadable bodies, BOOKING_NOT_FOUND, ILLEGAL_TRANSITION; ProblemDetail + `code`).
- `.\mvnw.cmd -B verify` -> BUILD SUCCESS, 40 tests. Committed on the branch; nothing pushed.

## Slice 4: allure-pages (branch `slice-4-allure-pages`)

- Branched from `main` (ac5674a, slice 3 merged as PR #4). Local `main` was stale, fast-forwarded first.
- `pom.xml`: `allure-bom` 3.1.1 in `dependencyManagement`; test deps `allure-jupiter` and `allure-rest-assured` (no versions, no allure-junit5 2.x, no AspectJ); `allure-maven` 3.1.0 with `reportVersion` 3.17.0.
- `src/test/resources/allure.properties`: results go to `target/allure-results`. `.gitignore` already covered `.allure/`, `allure-results/` and `target/`.
- `ApiTestBase`: `AllureRestAssured` filter registered once behind a static guard in `resetState()`.
- Added `@Feature`/`@Story`/`@DisplayName` to `HealthApiTest`, `BookingApiTest`, `BookingValidationApiTest` (class renamed from `BookingValidationAPITest` to match its file name).
- `ci.yml`: kept `build` job and triggers; added workflow `permissions: contents: read`; upload `allure-results` with `if: always()`; on push to main only: `allure:report` + `upload-pages-artifact@v5` (no `always()`); new `deploy` job (needs build, pages: write + id-token: write, github-pages environment, concurrency group `pages` without cancel, configure-pages@v6, deploy-pages@v5).
- `.\mvnw.cmd -B verify` -> BUILD SUCCESS, 48 tests. `allure:report` wrote `target/site/allure-maven-plugin/index.html` (path matches ci.yml, no change needed). Each HTTP call produces exactly one "HTTP exchange" attachment (request + response together), so the filter is not stacked. Committed on the branch; nothing pushed.

## Slice 5: payment-endpoint (branch `slice-5-payment-endpoint`)

- Branched from `main` (2254663, slice 4 merged as PR #6). Housekeeping commit: `Bash(gh pr merge:*)` added to the `deny` list in `.claude/settings.json`.
- Tests first: `FakePaymentGateway` + `TestGatewayConfig` (@Primary), `ApiTestBase` resets the fake, `PaymentApiTest`, `InMemoryBookingRepositoryTest`. The "pay after expiry" test is left to Max.
- Added `gateway/` (`PaymentGateway`, `ChargeRequest`, `ChargeResult`, placeholder bean that throws "gateway not configured") and `payment/` (`POST /bookings/{id}/payments`: refresh expiry, claim HELD -> PAYMENT_PENDING with `replace`, then call the gateway; 201 on PENDING, 402 PAYMENT_DECLINED and back to HELD on DECLINED).
- `BookingRepository.replace` (compare-and-set). `BookingService.get`/`cancel` now use it in a retry loop, so a stale write cannot overwrite a payment claim.
- `spring.jackson.deserialization.accept-float-as-int: false`: without it the `amountMinor: 10.9` test row failed (value was accepted); with it, 400. Also rejects decimal `seats`.
- No Idempotency-Key handling yet (slice 6). Each charge attempt uses its new paymentId as the gateway idempotency key. Payments are not stored.
- Known gap: if the gateway call throws, the booking stays PAYMENT_PENDING and the API returns 500 (with the placeholder bean, every production call); slice 7a resolves this with timeout handling.
- `.\mvnw.cmd -B verify` -> BUILD SUCCESS, 61 tests, no `Thread.sleep` in `src/`. Committed on the branch; nothing pushed.
- Added the pay-after-expiry test (written by Max): 409, no gateway call, booking EXPIRED. `verify` -> BUILD SUCCESS, 62 tests.

## Slice 6: idempotency (branch `slice-6-idempotency`)

- Branched from `main` (1198465, slice 5 merged as PR #8).
- Tests first: `FakePaymentGateway.failNext(n)`; `ApiTestBase` resets the idempotency store and now holds the shared `createHeld`/`pay`/`assertStatus` helpers (`pay` sends an `Idempotency-Key`); `IdempotencyApiTest`, `IdempotencyStoreTest`, `ConcurrentDifferentKeyPaymentTest` (@RepeatedTest(20), 10 threads, one latch). `ConcurrentDoublePaymentTest` (same key) is left to Max.
- `POST /bookings/{id}/payments` requires `Idempotency-Key` (`[A-Za-z0-9_-]{1,64}`), else 400 IDEMPOTENCY_KEY_REQUIRED. An invalid body still returns 400 VALIDATION_FAILED first.
- `payment/IdempotencyStore`: the store's atomicity comes from a single `ConcurrentHashMap.compute` per key, which decides NEW / RESUME / REPLAY / IN_PROGRESS / REUSED. After that, only the request that set IN_PROGRESS changes the entry, with `replace(key, owned, next)`. No get-then-put. Fingerprint = record `(bookingId, amountMinor, currency)`: exact equality in memory, no hashing needed.
- Stored and replayed (with `Idempotent-Replayed: true`): 201, 402 PAYMENT_DECLINED, 409 ILLEGAL_TRANSITION, 404. Not stored: 400, 409 IDEMPOTENCY_IN_PROGRESS, 422 IDEMPOTENCY_KEY_REUSED, 503 GATEWAY_UNAVAILABLE.
- Gateway throws: booking stays PAYMENT_PENDING, entry RETRYABLE, 503. Retry with the same key skips the booking claim and charges again with the same key and paymentId. The gateway now gets the client's key, not the paymentId.
- On decline, the booking is released to HELD before the 402 is stored.
- `PaymentDeclinedException` removed; shared `common/Problems` and `common/ApiProblemException` added.
- Mutation check: with the booking claim changed to a plain `save`, `ConcurrentDifferentKeyPaymentTest` failed 8 of 20 repetitions. Reverted.
- Out of scope: keys never expire or get cleaned up (the map grows without bound), and the store is lost on restart.
- `.\mvnw.cmd -B verify` -> BUILD SUCCESS, 97 tests, no `Thread.sleep` in `src/`. Committed on the branch; nothing pushed.

## Slice 7a: wiremock-retries (branch `slice-7a-wiremock-retries`)

- Branched from `main` (c3fb2c2, slice 6 merged as PR #10).
- `pom.xml`: `spring-boot-starter-restclient`; test deps `wiremock-spring-boot-standalone` 4.4.3 and `awaitility` (no version).
- Test wiring: shared setup moved to `support/ApiTestSupport`; `ApiTestBase` extends it and adds the @Primary fake gateway. `GatewayRetryApiTest` extends `ApiTestSupport`, so the real `HttpPaymentGateway` is its only gateway.
- `gateway/`: `GatewayProperties` (connect 1s, read 2s, 3 attempts), `GatewayClientConfig` (explicit `RestClient` on an HTTP/1.1 `HttpClient`), `HttpPaymentGateway` (replaces the "not configured" placeholder; 402 -> DECLINED), `RetryPolicy` + `Sleeper` (backoff 200ms, 400ms; same Idempotency-Key). `application.yml` has a fictional local `gateway.base-url`.
- `RetryPolicy.isRetryable` (Max's part): retry on 5xx or any `IOException` in the cause chain; never 4xx.
- Retries exhausted: slice 6's path, unchanged (entry RETRYABLE, booking stays PAYMENT_PENDING, 503, not stored). `PaymentService` was not modified.
- The first gateway call in a fresh JVM took about 650ms, above the test's 300ms read timeout, so `GatewayRetryApiTest` warms up the client once (Awaitility) and then resets WireMock.
- Out of scope: callbacks (slice 7b).
- `.\mvnw.cmd -B clean verify` -> BUILD SUCCESS, 121 tests, no `Thread.sleep(...)` calls in `src/` (the production `Sleeper` bean is `Thread::sleep`).

## Slice 7b: callbacks (branch `slice-7b-callbacks`)

- Branched from `main` (5e70e3d, slice 7a merged as PR #12).
- Tests first: `GatewayCallbackApiTest` (fake gateway; tests 1-7 plus signed-but-invalid bodies -> 400 and unsigned malformed body -> 401), `GatewayCallbackEndToEndTest` (real `HttpPaymentGateway`; WireMock `/v1/charges` 201 with two webhook serve-event listeners that post the signed SUCCEEDED callback back to the app). Added the missing API test: cancel while PAYMENT_PENDING -> 409 ILLEGAL_TRANSITION (only a domain-level test existed, `BookingTest`).
- `POST /webhooks/payment-gateway`: the body is read as raw bytes. Order: signature (`X-Gateway-Signature: sha256=<hex HMAC-SHA256>`, missing or wrong -> 401 INVALID_SIGNATURE), then parse and validate (-> 400 VALIDATION_FAILED), then booking lookup (unknown -> 404 BOOKING_NOT_FOUND), then the event claim. Response 200 `{"result": "APPLIED" | "DUPLICATE" | "IGNORED"}`.
- `gateway.webhook-secret` in `GatewayProperties`; fictional dev value in `application.yml`.
- `webhook/WebhookSignature`: `sign` (JDK `Mac` + `HexFormat`). `isValid` (Max's part): missing header -> false, otherwise `MessageDigest.isEqual` against `sign(...)` in constant time.
- `webhook/ProcessedEvents`: one atomic `ConcurrentHashMap.newKeySet().add(eventId)` per delivery, so concurrent duplicates apply once. The claim is released if applying throws, so a redelivery can succeed.
- `webhook/WebhookService`: CAS loop with `repository.replace`, like `BookingService`. SUCCEEDED: PAYMENT_PENDING -> CONFIRMED, even after `holdExpiresAt`. FAILED: PAYMENT_PENDING -> HELD; the next GET shows EXPIRED if the hold has passed. Any other status: 200 IGNORED and logged; never revives EXPIRED/CANCELLED or flips CONFIRMED. `Booking`, `BookingStatus`, `BookingService` and `PaymentService` were not modified.
- WireMock webhooks: `org.wiremock.webhooks.Webhooks` ships in `wiremock-standalone` 3.13.2 (pulled in by 4.4.3) and is loaded by default; no registration, no new dependency. Two listeners on one stub both fire (WireMock log shows two deliveries).
- "Applied once" end to end: `@MockitoSpyBean` on `ProcessedEvents` (two `claim` calls) and `InMemoryBookingRepository` (exactly one `replace` to CONFIRMED).
- Comments: "ponytail:" replaced with "Note:" in `ProcessedEvents` and `IdempotencyStore`.
- Known gap (not fixed): a client RESUME (slice 6, same key after a 503) after a callback already moved the booking charges again even though the booking is CONFIRMED or HELD.
- Out of scope: no timestamp/replay window in the signature, no secret rotation; processed event ids never expire and are lost on restart.
- `.\mvnw.cmd -B clean verify` -> BUILD SUCCESS, 154 tests, no `Thread.sleep(...)` calls in `src/`. Nothing committed yet.

## Slice 7c: hardening (branch `slice-7c-hardening`, issue #15)

- Branched from `main` (6830709, slice 7b merged as PR #14). Closes both 7b gaps.
- RESUME re-reads the booking before charging (`PaymentService`): PAYMENT_PENDING -> charge as before; CONFIRMED -> 201 `Payment` with `gatewayRef` null; HELD -> the same 402 PAYMENT_DECLINED as a declined charge (new `declined()` helper); EXPIRED/CANCELLED -> 409 ILLEGAL_TRANSITION. The gateway is not called, and the result is stored so replays are identical. A callback racing the check is covered by the gateway seeing the same idempotency key (comment).
- Replay window: new `X-Gateway-Timestamp` header (epoch seconds). The signature covers `timestamp + "." + rawBody` via `WebhookSignature.payload`; `sign` and `isValid` are unchanged. Order: missing/unparseable timestamp or bad signature -> 401 INVALID_SIGNATURE; signed but more than `gateway.webhook-tolerance` (300s) from the app `Clock`, either way -> 401 STALE_EVENT; then validation, 404, claim, apply as before.
- `WebhookSignature.isFresh` (Max's part): inclusive window, compares against `now ± tolerance` without arithmetic on the untrusted timestamp, so `Long.MAX_VALUE`/`Long.MIN_VALUE` return false instead of a 500.
- Tests: callback helpers moved to `ApiTestSupport` (timestamp from the test clock); `ResumeAfterCallbackApiTest` (SUCCEEDED/FAILED/FAILED+expiry, each with an identical replay and gateway count 1); replay-window tests in `GatewayCallbackApiTest` (fresh, ±301s, ±300s, edited, missing, unparseable); `WebhookSignatureTest` for `isFresh` boundaries; WireMock end-to-end test sends the timestamp header.
- Known edge: a FAILED callback, then a different key pays successfully, then a RESUME on the original key returns the 201 shape although its own charge failed. Acceptable: the booking is paid.
- Out of scope: secret rotation, nonce store (within the window the eventId claim blocks replays), persisted event ids/keys, storing gatewayRef on the booking.
- `.\mvnw.cmd -B clean verify` -> BUILD SUCCESS, 178 tests, no `Thread.sleep(...)` calls in `src/`.

## Slice 9: postgres (branch `slice-9-postgres`, issue #20)

- Branched from `origin/main` (e5b5606, slice 8 merged as PR #18).
- `V1__init.sql` (Max's part): `bookings`, `idempotency_keys`, `processed_events`. Flyway + `JdbcClient`, no JPA. In-memory implementations deleted.
- Guards are SQL: `ON CONFLICT DO NOTHING` for key and event claims, `UPDATE ... WHERE id AND status` for booking moves, each checked by row count. The key claim loop stops after 5 attempts.
- The idempotency key alone is the primary key (the gateway gets the same key). No foreign key to bookings: 404 results are stored too. The response is stored as `text` and sent as that exact string, so replays are byte-identical.
- `WebhookService.handle` is one transaction: event claim and booking change commit or roll back together. `ProcessedEvents.release` removed.
- Fixed: a FAILED callback that beat the 402 of the same charge left the key IN_PROGRESS.
- `Booking.hold` cuts times to microseconds; NUL in a booking `eventId` is 400.
- Tests: one static Postgres container (`PostgresTestSupport`), pool size 5 per context, TRUNCATE before each test.
- Known issue, slice 10: a late failure can release another charge's claim. Also open: a crash during a charge leaves its key IN_PROGRESS; no cleanup of old rows.
- `.\mvnw.cmd -B clean verify` -> BUILD SUCCESS, 187 tests.

## Slice 10: claim ownership (branch `slice-10-claim-ownership`, issue #22)

- Branched from `origin/main` (33f8aad, slice 9 merged as PR #21).
- `V2__claim_ownership.sql` (Max's part): `bookings.claimed_by uuid NULL`, the payment_id that owns the claim, with CHECK `claimed_by IS NULL OR status IN ('PAYMENT_PENDING', 'CONFIRMED')`. V1 untouched.
- Claiming sets `claimed_by`; HELD clears it; CONFIRMED keeps it (who paid). New `BookingRepository.replaceIfClaimedBy(paymentId, updated)`: `WHERE id AND status = 'PAYMENT_PENDING' AND claimed_by = :paymentId`, checked by row count. Every write after a claim goes through it (402 release, gatewayRef store, FAILED, SUCCEEDED); the generic `replace` throws IllegalStateException for a PAYMENT_PENDING booking.
- Callbacks now name the payment: the charge sends `paymentId` as a merchant reference, the gateway echoes it in the HMAC-signed callback, and `GatewayEvent.paymentId` is required (missing -> 400). A callback for a payment that doesn't own the booking: 200 IGNORED, event recorded, booking untouched; a SUCCEEDED one is logged at WARN (needs a refund).
- RESUME (same key after a 503) charges or returns 201 only if its payment still owns the booking; otherwise 402. This closes the 7c edge (a retry returned another key's result).
- Tests first: `LateFailureClaimTest` (race and stale write, run inside the slow charge via `FakePaymentGateway.duringCharge`, no sleeps). On the unguarded code both failed: expected PAYMENT_PENDING, was HELD; expected gatewayRef fake-ref-2, was fake-ref-1. Also: non-owner SUCCEEDED callback, wrong-owner and refused-`replace` repository tests, RESUME after another key claimed, missing paymentId row.
- Existing tests: setup only (`event(...)` takes the payment id; `lastPaymentId()`, `storedBooking()` helpers). Two assertions got stricter (charge request and WireMock charge body include the payment id). The WireMock end-to-end test uses a test-only `WebhookTransformer` that echoes the payment id and signs. Fake gateway refs are numbered when a charge is recorded.
- Mutation check: without `AND claimed_by = :paymentId`, both `LateFailureClaimTest` tests fail again. Restored.
- Concurrency suite 20/20 each, plus `LateFailureClaimTest` 2/2.
- Out of scope: refunds for a stale SUCCEEDED, crash during a charge, cleanup of old keys and events.
- `.\mvnw.cmd -B clean verify allure:report` -> BUILD SUCCESS, 194 tests, report generated.
