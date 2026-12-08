package io.github.mithunp999.reservationlab;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import io.github.mithunp999.reservationlab.support.PostgresTestSupport;

@SpringBootTest
class ReservationLabApplicationTests extends PostgresTestSupport {

	@Autowired
	io.github.mithunp999.reservationlab.booking.BookingProperties bookingProperties;

	@Test
	void contextLoads() {
		assertThat(bookingProperties.holdDuration()).isEqualTo(Duration.ofMinutes(10));
	}

}
