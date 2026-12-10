# Flaky-test lab

Five real flaky-test patterns, each run against this app. Every case has two classes in `src/test/java/.../flakylab/`:

- **`<Case>FlakyTest`**: deliberately flaky. Tagged `@Tag("flaky-lab")`, so `verify` and the main CI build never run it.
- **`<Case>FixedTest`**: the same check written correctly. It is part of the normal suite.

The numbers below come from one local run of the lab in each of three time zones (UTC, `Pacific/Kiritimati`, `Etc/GMT+12`) at about 02:30 UTC on 2026-12-10, with `-Dsurefire.rerunFailingTestsCount=3`. "Runs" counts every attempt, reruns included.

| Case | Flaky test | Runs | Fails | Fixed test |
|---|---|---|---|---|
| 1 Timing | `HoldExpiryTimingFlakyTest` | 92 | 74 | `HoldExpiryTimingFixedTest` |
| 2 Test order | `SharedBookingOrderFlakyTest.cancelsTheBooking` | 4 | 1 | `SharedBookingOrderFixedTest` |
| 3 Async | `CallbackConfirmationAsyncFlakyTest` | 51 | 23 | `CallbackConfirmationAsyncFixedTest` |
| 4 Time zone | `HoldEndDateTimeZoneFlakyTest` | 6 | 4 | `HoldEndDateTimeZoneFixedTest` |
| 5 Unordered SQL | `PaymentAttemptsOrderFlakyTest` | 92 | 74 | `PaymentAttemptsOrderFixedTest` |

The fixed versions passed 50 out of 50 separate Maven runs (`-Dtest=*FixedTest`, a fresh JVM and random order each time, time zones rotated through the same three: 17 UTC, 17 Kiritimati, 16 GMT+12). That is 6 tests per run, 300 passes, 0 failures. None of them sleeps.

## Running the lab

```powershell
# All flaky tests, each failing test retried up to 3 times; add a time zone for case 4.
.\mvnw.cmd -B test -Dgroups=flaky-lab -Dsurefire.rerunFailingTestsCount=3 -Dsurefire.runOrder=random "-DargLine=-Duser.timezone=Etc/GMT+12"
# Summarise the reports as a table.
python .github/scripts/flaky_summary.py target/surefire-reports
```

`excludedGroups` defaults to `flaky-lab,quarantine` (a property in `pom.xml`). A profile clears it whenever `-Dgroups` is passed, so the command above runs exactly the tagged tests.

The `flaky-lab` workflow (`.github/workflows/flaky-lab.yml`) runs nightly and on demand:

1. It runs the lab once per time zone (UTC, `Pacific/Kiritimati`, `Etc/GMT+12`), with reruns and a random class order.
2. It writes each run's Maven exit code to the step summary.
3. It uploads the Surefire reports.
4. A summary job turns the reports into a table: test, category, runs, fails, flaky yes/no.

Flakes are reported, a broken lab fails: the workflow stays green however many lab tests fail, but `flaky_summary.py` exits 1 when it finds no reports or no flaky-lab tests (a compile error, or a broken `-Dgroups`/`excludedGroups` setup).

## 1. Timing

- **Symptom:** "HELD just before the hold ends" fails most of the time with `Expected: HELD, Actual: EXPIRED`, and passes now and then.
- **Detected:** 74 of 92 runs failed, and most repetitions failed even after 3 reruns. It ran against a 300 ms hold with `Thread.sleep(280)` before the HELD check.
- **Root cause:** the test reads the system clock and guesses with sleeps. Between creating the booking and the GET, the HTTP round trips, the sleep waking up late and JIT warm-up add more than the 20 ms the test allows. How much they add depends on the machine and its load.
- **Fix:** the app's `Clock` is the test's `MutableClock`. `HoldExpiryTimingFixedTest` moves it to 9m59s (HELD), then 2 seconds more (EXPIRED). Nothing waits, and "one second before" is exact.
- **Lesson:** don't test time with real time: inject a clock and move it.

## 2. Test order

- **Symptom:** `cancelsTheBooking` sometimes fails with `IllegalArgumentException: Unnamed path parameter cannot be null`.
- **Detected:** it failed in 1 of the 3 runs (UTC), when JUnit's `MethodOrderer.Random` ran it first, and passed on the rerun. The log prints the seed that reproduces the order (`-Dsurefire.runOrder.random.seed=...` for classes; JUnit logs the method-order seed).
- **Root cause:** `cancelsTheBooking` uses the booking that `createsABooking` stored in a `static` field. It passes only when the other test happens to run first, and nothing in the test says so.
- **Fix:** `SharedBookingOrderFixedTest` creates its own booking in each test. The base class empties the tables before every test. The random method order stays, to show the order no longer matters.
- **Lesson:** every test sets up its own data; shared state between tests is a hidden ordering rule.

## 3. Async

- **Symptom:** "CONFIRMED right after the charge" fails about half the time with `Expected: CONFIRMED, Actual: PAYMENT_PENDING`.
- **Detected:** 23 of 51 runs failed, spread evenly across all three zones.
- **Root cause:** WireMock posts the gateway's callback 0-200 ms after the charge. The test waits a fixed 100 ms and then checks once, so the result depends on the random delay.
- **Fix:** `CallbackConfirmationAsyncFixedTest` uses Awaitility to poll what a client can see (`GET /bookings/{id}`) until it is CONFIRMED, with a 5-second limit. It returns as soon as the callback has landed and never sleeps.
- **Lesson:** wait for an observable condition with a timeout, never for a guessed duration.

## 4. Time zone

- **Symptom:** "the hold ends today" passes on one machine and fails on another, or at another hour: `expected: 2026-12-09 but was: 2026-12-10`.
- **Detected:** it failed in the `Etc/GMT+12` run (4 of 4 attempts) and passed in UTC and `Pacific/Kiritimati`. At 02:30 UTC it was still 9 December in GMT-12. Kiritimati (UTC+14) fails instead after 10:00 UTC, so with both zones in the job at least one fails at any time of day. On a laptop in India it fails between 00:00 and 05:30 local time.
- **Root cause:** the app's clock is UTC, but `LocalDate.now()` reads the system clock in the JVM's default zone. The two sides of the comparison use different clocks and different zones, so they name different days for part of every day.
- **Fix:** `HoldEndDateTimeZoneFixedTest` (written by Max) computes the expected date from the injected clock in one zone, UTC. It pins the clock to 23:55 UTC, so the 10-minute hold crosses midnight, and checks that the end date is 2 January.
- **Lesson:** one clock, one zone: never `LocalDate.now()` in a check that compares with the app's time.

## 5. Unordered SQL

- **Symptom:** "payment attempts per booking come back in booking order" fails about 5 times in 6. The ids came back in a different order, and in the failures captured they were sorted by UUID.
- **Detected:** 74 of 92 runs failed. That matches the 5 in 6 expected for three random UUIDs.
- **Root cause:** the report query has no `ORDER BY`. With `GROUP BY b.id`, Postgres returns the groups in whatever order the aggregate produces: here a sort on the random UUIDs. Creation order comes out only by chance.
- **Fix:** `PaymentAttemptsOrderFixedTest` adds `ORDER BY b.created_at, b.id`.
  - **Why ORDER BY and not an order-insensitive assertion:** this is a list a person reads, oldest booking first, so the order is part of its contract. `containsExactlyInAnyOrder` would pass and hide the missing `ORDER BY`. Comparing in any order is right only when the result is really a set.
  - **Why `b.id`:** it breaks ties, because two bookings can share a `created_at`.
- **Lesson:** without ORDER BY a query has no order. If the order matters, say so in SQL; if it doesn't, don't assert one.

## Quarantine policy

A quarantined test is one we know is flaky and can't fix yet.

- Tag it `@Tag("quarantine")`: `verify` and the main CI build exclude it, like the lab.
- Put a comment on it with an issue link and an expiry date.
- By the expiry date, fix it or delete it. Quarantine is not a place to keep tests.

Example: `CallbackConfirmationAsyncFlakyTest` carries `@Tag("quarantine")` with issue #24 and an expiry of 2027-03-31. Expired quarantines aren't checked automatically yet.
