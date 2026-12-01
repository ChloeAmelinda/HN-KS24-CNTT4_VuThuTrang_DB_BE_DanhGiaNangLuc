package vn.rikkei.cinemabox.booking;

public class BookingConflictException extends RuntimeException {
    private final String code;

    BookingConflictException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
