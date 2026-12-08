package io.github.mithunp999.reservationlab.webhook;

import static java.util.concurrent.TimeUnit.SECONDS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

import io.github.mithunp999.reservationlab.support.PostgresTestSupport;
import io.qameta.allure.Feature;

/** Forces the race: the second insert runs while the first is still uncommitted, so only the database can decide. */
@Feature("Gateway callbacks")
@DisplayName("Processed event ids: two racing inserts")
@SpringBootTest
class ProcessedEventsTest extends PostgresTestSupport {

	@Autowired
	ProcessedEvents processed;

	@Autowired
	TransactionTemplate transaction;

	@Test
	@DisplayName("The first insert commits: the second is blocked as a duplicate")
	void secondInsertLosesWhenTheFirstCommits() throws Exception {
		assertThat(secondClaimWhileFirstIsOpen(true)).isFalse();
		assertThat(storedEvents()).isEqualTo(1);
	}

	@Test
	@DisplayName("The first insert rolls back: the second takes the event")
	void secondInsertWinsWhenTheFirstRollsBack() throws Exception {
		assertThat(secondClaimWhileFirstIsOpen(false)).isTrue();
		assertThat(storedEvents()).isEqualTo(1);
	}

	private boolean secondClaimWhileFirstIsOpen(boolean commitFirst) throws Exception {
		ExecutorService pool = Executors.newSingleThreadExecutor();
		try {
			Future<Boolean> second = transaction.execute(status -> {
				assertThat(processed.claim("evt-1")).isTrue();
				Future<Boolean> racing = pool.submit(() -> processed.claim("evt-1"));
				await().atMost(Duration.ofSeconds(10)).until(() -> sessionsWaitingForALock() == 1);
				if (!commitFirst) {
					status.setRollbackOnly();
				}
				return racing;
			});
			return second.get(10, SECONDS);
		}
		finally {
			pool.shutdownNow();
		}
	}

	/** Awaitility polls on its own thread, so this runs outside the open transaction. */
	private long sessionsWaitingForALock() {
		return jdbc.sql("""
				SELECT count(*) FROM pg_stat_activity
				WHERE datname = current_database() AND wait_event_type = 'Lock'""").query(Long.class).single();
	}

	private long storedEvents() {
		return jdbc.sql("SELECT count(*) FROM processed_events").query(Long.class).single();
	}
}
