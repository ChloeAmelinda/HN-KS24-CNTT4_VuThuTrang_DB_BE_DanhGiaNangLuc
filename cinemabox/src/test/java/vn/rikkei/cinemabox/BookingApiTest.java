package vn.rikkei.cinemabox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
class BookingApiTest {
    private static final long SHOWTIME_ID = 1000L;
    private static final long STANDARD_ID = 1000L;
    private static final long GOLD_ID = 1001L;

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;

    @BeforeEach
    void createFixture() {
        jdbc.update("""
                INSERT INTO showtimes (id, movie_id, room_id, start_time, price, available_seats)
                VALUES (?, 1, 1, TIMESTAMP '2026-12-30 10:00:00', 250000, 10)
                """, SHOWTIME_ID);
        jdbc.update("""
                INSERT INTO customers (id, full_name, email, member_level) VALUES
                (?, 'Booking Standard', 'booking-standard@example.com', 'STANDARD'),
                (?, 'Booking Gold', 'booking-gold@example.com', 'GOLD')
                """, STANDARD_ID, GOLD_ID);
    }

    @AfterEach
    void removeFixture() {
        jdbc.update("DELETE FROM bookings WHERE showtime_id = ?", SHOWTIME_ID);
        jdbc.update("DELETE FROM showtimes WHERE id = ?", SHOWTIME_ID);
        jdbc.update("DELETE FROM customers WHERE id IN (?, ?)", STANDARD_ID, GOLD_ID);
    }

    @Test
    void readsCancelledBookingWithExactlySevenFields() throws Exception {
        byte[] response = mvc.perform(get("/api/bookings/3")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(json.readTree(response)).isEqualTo(json.readTree("""
                {"id":3,"customerName":"Nguyễn Văn An","movieTitle":"Hành Tinh Cát Đỏ",
                 "startTime":"2026-12-04T20:30:00","quantity":2,"totalAmount":180000,"status":"CANCELLED"}
                """));
        mvc.perform(get("/api/bookings/1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CONFIRMED"));
    }

    @Test
    void missingBookingDetailUsesCommonNotFoundResponse() throws Exception {
        String path = "/api/bookings/" + Long.MAX_VALUE;
        mvc.perform(get(path)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.status").value(404))
                .andExpect(jsonPath("$.error").value("NOT_FOUND"))
                .andExpect(jsonPath("$.path").value(path))
                .andExpect(jsonPath("$.details").isArray());
    }

    @Test
    void confirmsBookingAtPaymentLimit() throws Exception {
        ResultActions result = book(STANDARD_ID, SHOWTIME_ID, 4)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isNumber())
                .andExpect(jsonPath("$.customerId").value(STANDARD_ID))
                .andExpect(jsonPath("$.showtimeId").value(SHOWTIME_ID))
                .andExpect(jsonPath("$.quantity").value(4))
                .andExpect(jsonPath("$.totalAmount").value(1_000_000))
                .andExpect(jsonPath("$.status").value("CONFIRMED"))
                .andExpect(jsonPath("$.paymentRef").value(matchesPattern("PAY-[0-9A-F]{8}")))
                .andExpect(jsonPath("$.createdAt").isString());
        var response = json.readTree(result.andReturn().getResponse().getContentAsByteArray());
        assertThat(jdbc.queryForObject("SELECT payment_ref FROM bookings WHERE id = ?", String.class,
                response.path("id").asLong())).isEqualTo(response.path("paymentRef").asText());
        assertInventory(10, 4);
    }

    @Test
    void goldDiscountRoundsDown() throws Exception {
        jdbc.update("UPDATE showtimes SET price = 80001 WHERE id = ?", SHOWTIME_ID);
        book(GOLD_ID, SHOWTIME_ID, 2)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalAmount").value(136001));
        assertInventory(10, 2);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"showtimeId\":1000,\"quantity\":1}",
            "{\"customerId\":1000,\"quantity\":1}",
            "{\"customerId\":1000,\"showtimeId\":1000}",
            "{\"customerId\":1000,\"showtimeId\":1000,\"quantity\":0}",
            "{\"customerId\":1000,\"showtimeId\":1000,\"quantity\":9}",
            "{\"customerId\":1000,\"showtimeId\":1000,\"quantity\":1.5}",
            "{\"customerId\":1000,\"showtimeId\":1000,\"quantity\":\"2\"}",
            "{\"customerId\":",
            "null",
            ""
    })
    void rejectsInvalidInput(String body) throws Exception {
        submit(body).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));
        assertInventory(10, 0);
    }

    @Test
    void returnsNotFoundWhenCustomerOrShowtimeIsMissing() throws Exception {
        book(Long.MAX_VALUE, SHOWTIME_ID, 1).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
        book(STANDARD_ID, Long.MAX_VALUE, 1).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("NOT_FOUND"));
        assertInventory(10, 0);
    }

    @Test
    void paymentFailureRollsBackBookingAndSeats() throws Exception {
        book(STANDARD_ID, SHOWTIME_ID, 5).andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.error").value("PAYMENT_FAILED"));
        assertInventory(10, 0);
        assertThat(bookingCount()).isZero();

        book(STANDARD_ID, SHOWTIME_ID, 4).andExpect(status().isCreated());
        assertInventory(10, 4);
    }

    @Test
    void concurrentBookingsOnlySellAvailableSeats() throws Exception {
        jdbc.update("UPDATE showtimes SET available_seats = 5 WHERE id = ?", SHOWTIME_ID);
        List<Callable<Integer>> requests = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            requests.add(() -> {
                var result = book(STANDARD_ID, SHOWTIME_ID, 1).andReturn().getResponse();
                if (result.getStatus() == 409) {
                    assertThat(json.readTree(result.getContentAsByteArray()).path("error").asText())
                            .isEqualTo("NOT_ENOUGH_SEATS");
                }
                return result.getStatus();
            });
        }
        assertThat(runTogether(requests)).containsExactlyInAnyOrder(
                201, 201, 201, 201, 201, 409, 409, 409, 409, 409, 409, 409);
        assertInventory(5, 5);
        assertThat(bookingCount()).isEqualTo(5);
    }

    @Test
    void concurrentPaymentFailuresLeaveSeatsForSuccessfulBookings() throws Exception {
        List<Callable<Integer>> requests = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            requests.add(() -> book(STANDARD_ID, SHOWTIME_ID, 1)
                    .andExpect(status().isCreated()).andReturn().getResponse().getStatus());
            requests.add(() -> book(STANDARD_ID, SHOWTIME_ID, 5)
                    .andExpect(status().isPaymentRequired())
                    .andExpect(jsonPath("$.error").value("PAYMENT_FAILED")).andReturn().getResponse().getStatus());
        }
        assertThat(runTogether(requests)).containsExactlyInAnyOrder(201, 201, 201, 201, 402, 402, 402, 402);
        assertInventory(10, 4);
        assertThat(bookingCount()).isEqualTo(4);
    }

    @Test
    void concurrentCancellationReturnsSeatsOnlyOnce() throws Exception {
        var booked = book(STANDARD_ID, SHOWTIME_ID, 2).andExpect(status().isCreated())
                .andReturn().getResponse();
        var original = json.readTree(booked.getContentAsByteArray());
        long bookingId = original.path("id").asLong();
        Callable<Integer> cancel = () -> {
            var response = mvc.perform(post("/api/bookings/{id}/cancel", bookingId))
                    .andReturn().getResponse();
            var body = json.readTree(response.getContentAsByteArray());
            if (response.getStatus() == 200) {
                ObjectNode expected = original.deepCopy();
                expected.put("status", "CANCELLED");
                assertThat(body).isEqualTo(expected);
            } else {
                assertThat(body.path("error").asText()).isEqualTo("INVALID_STATE");
            }
            return response.getStatus();
        };
        assertThat(runTogether(List.of(cancel, cancel))).containsExactlyInAnyOrder(200, 409);
        assertInventory(10, 0);
        assertThat(jdbc.queryForObject("SELECT status FROM bookings WHERE id = ?", String.class, bookingId))
                .isEqualTo("CANCELLED");
        mvc.perform(post("/api/bookings/{id}/cancel", Long.MAX_VALUE))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void databaseRejectsNegativeSeats() {
        assertThatThrownBy(() -> jdbc.update("UPDATE showtimes SET available_seats = -1 WHERE id = ?", SHOWTIME_ID))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertInventory(10, 0);
    }

    private ResultActions book(long customerId, long showtimeId, int quantity) throws Exception {
        return submit("""
                {"customerId":%d,"showtimeId":%d,"quantity":%d}
                """.formatted(customerId, showtimeId, quantity));
    }

    private ResultActions submit(String body) throws Exception {
        return mvc.perform(post("/api/bookings").contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private void assertInventory(int initial, int expectedSold) {
        Integer remaining = jdbc.queryForObject("SELECT available_seats FROM showtimes WHERE id = ?",
                Integer.class, SHOWTIME_ID);
        Integer sold = jdbc.queryForObject("""
                SELECT COALESCE(SUM(quantity), 0) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED'
                """, Integer.class, SHOWTIME_ID);
        Integer missingReferences = jdbc.queryForObject("""
                SELECT COUNT(*) FROM bookings WHERE showtime_id = ? AND status = 'CONFIRMED'
                    AND (payment_ref IS NULL OR TRIM(payment_ref) = '')
                """, Integer.class, SHOWTIME_ID);
        assertThat(remaining).isNotNegative();
        assertThat(sold).isEqualTo(expectedSold);
        assertThat(remaining + sold).isEqualTo(initial);
        assertThat(missingReferences).isZero();
    }

    private int bookingCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM bookings WHERE showtime_id = ?", Integer.class, SHOWTIME_ID);
    }

    private List<Integer> runTogether(List<Callable<Integer>> requests) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(requests.size());
        CountDownLatch ready = new CountDownLatch(requests.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (Callable<Integer> request : requests) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();
                    return request.call();
                }));
            }
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(20, TimeUnit.SECONDS));
            }
            return statuses;
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(20, TimeUnit.SECONDS)).isTrue();
        }
    }
}
