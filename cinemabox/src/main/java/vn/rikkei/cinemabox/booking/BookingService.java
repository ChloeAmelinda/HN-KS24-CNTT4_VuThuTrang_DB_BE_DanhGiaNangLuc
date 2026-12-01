package vn.rikkei.cinemabox.booking;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.cinemabox.common.ResourceNotFoundException;
import vn.rikkei.cinemabox.customer.Customer;
import vn.rikkei.cinemabox.customer.CustomerRepository;
import vn.rikkei.cinemabox.payment.PaymentGateway;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

@Service
public class BookingService {
    private static final BigDecimal GOLD_PRICE_FACTOR = new BigDecimal("0.85");
    private static final String CONFIRMED = "CONFIRMED";
    private static final String CANCELLED = "CANCELLED";

    private final BookingRepository bookings;
    private final CustomerRepository customers;
    private final ShowtimeRepository showtimes;
    private final PaymentGateway paymentGateway;

    public BookingService(BookingRepository bookings, CustomerRepository customers,
                          ShowtimeRepository showtimes, PaymentGateway paymentGateway) {
        this.bookings = bookings;
        this.customers = customers;
        this.showtimes = showtimes;
        this.paymentGateway = paymentGateway;
    }

    @Transactional(readOnly = true)
    public BookingDetailResponse getById(Long id) {
        Booking booking = bookings.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy vé id=" + id));
        return BookingDetailResponse.from(booking);
    }

    @Transactional
    public BookingResponse book(BookingRequest request) {
        Customer customer = customers.findById(request.customerId())
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy khách hàng id=" + request.customerId()));
        Showtime showtime = lockShowtime(request.showtimeId());
        int quantity = request.quantity();
        int remaining = showtime.getAvailableSeats();
        if (remaining < quantity) {
            throw new BookingConflictException("NOT_ENOUGH_SEATS", "Suất chiếu không còn đủ ghế");
        }

        BigDecimal amount = BigDecimal.valueOf(showtime.getPrice()).multiply(BigDecimal.valueOf(quantity));
        if ("GOLD".equals(customer.getMemberLevel())) {
            amount = amount.multiply(GOLD_PRICE_FACTOR);
        }
        long totalAmount = amount.setScale(0, RoundingMode.FLOOR).longValueExact();

        showtime.setAvailableSeats(remaining - quantity);
        String paymentRef = paymentGateway.charge(customer.getId(), totalAmount);

        Booking booking = new Booking();
        booking.setCustomer(customer);
        booking.setShowtime(showtime);
        booking.setQuantity(quantity);
        booking.setTotalAmount(totalAmount);
        booking.setStatus(CONFIRMED);
        booking.setPaymentRef(paymentRef);
        return BookingResponse.from(bookings.save(booking));
    }

    @Transactional
    public BookingResponse cancel(Long id) {
        Booking booking = bookings.findLockedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy vé id=" + id));
        if (!CONFIRMED.equals(booking.getStatus())) {
            throw new BookingConflictException("INVALID_STATE", "Chỉ có thể huỷ vé đã xác nhận");
        }

        Showtime showtime = lockShowtime(booking.getShowtime().getId());
        showtime.setAvailableSeats(showtime.getAvailableSeats() + booking.getQuantity());
        booking.setStatus(CANCELLED);
        return BookingResponse.from(booking);
    }

    private Showtime lockShowtime(Long id) {
        return showtimes.findLockedById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Không tìm thấy suất chiếu id=" + id));
    }
}
