package vn.rikkei.cinemabox.booking;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDateTime;
import vn.rikkei.cinemabox.showtime.Showtime;

public record BookingDetailResponse(
        Long id,
        String customerName,
        String movieTitle,
        @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss") LocalDateTime startTime,
        int quantity,
        long totalAmount,
        String status) {

    public static BookingDetailResponse from(Booking booking) {
        Showtime showtime = booking.getShowtime();
        return new BookingDetailResponse(booking.getId(), booking.getCustomer().getFullName(),
                showtime.getMovie().getTitle(), showtime.getStartTime(), booking.getQuantity(),
                booking.getTotalAmount(), booking.getStatus());
    }
}
