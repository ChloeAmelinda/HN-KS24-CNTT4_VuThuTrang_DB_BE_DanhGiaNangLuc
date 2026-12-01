package vn.rikkei.cinemabox.booking;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

public record BookingRequest(
        @NotNull Long customerId,
        @NotNull Long showtimeId,
        @NotNull @Min(1) @Max(8) Integer quantity) {

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static BookingRequest fromJson(JsonNode body) {
        JsonNode quantity = body.path("quantity");
        return new BookingRequest(
                readId(body.path("customerId")),
                readId(body.path("showtimeId")),
                quantity.isIntegralNumber() && quantity.canConvertToInt() ? quantity.intValue() : null);
    }

    private static Long readId(JsonNode id) {
        return id.isIntegralNumber() && id.canConvertToLong() ? id.longValue() : null;
    }
}
