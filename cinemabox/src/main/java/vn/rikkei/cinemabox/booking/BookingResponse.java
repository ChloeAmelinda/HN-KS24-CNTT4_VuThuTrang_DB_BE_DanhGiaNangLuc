package vn.rikkei.cinemabox.booking;

import java.time.LocalDateTime;

public record BookingResponse(Long id, Long customerId, Long showtimeId, int quantity,
                              long totalAmount, String status, String paymentRef, LocalDateTime createdAt) {

    static BookingResponse from(Booking booking) {
        return new BookingResponse(booking.getId(), booking.getCustomer().getId(),
                booking.getShowtime().getId(), booking.getQuantity(), booking.getTotalAmount(),
                booking.getStatus(), booking.getPaymentRef(), booking.getCreatedAt());
    }
}
