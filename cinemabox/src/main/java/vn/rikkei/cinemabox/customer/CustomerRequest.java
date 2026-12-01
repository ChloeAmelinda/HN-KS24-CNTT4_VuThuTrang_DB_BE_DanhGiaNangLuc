package vn.rikkei.cinemabox.customer;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CustomerRequest(
        @NotBlank @Size(max = 100) String fullName,
        @NotBlank @Email @Size(max = 150) String email,
        @Pattern(regexp = "0[0-9]{9}", message = "Phải có 10 chữ số và bắt đầu bằng 0") String phone,
        @Pattern(regexp = "STANDARD|GOLD", message = "Chỉ nhận STANDARD hoặc GOLD") String memberLevel) {

    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public static CustomerRequest fromJson(JsonNode body) {
        return new CustomerRequest(readText(body.path("fullName")), readText(body.path("email")),
                readText(body.path("phone")), readText(body.path("memberLevel")));
    }

    private static String readText(JsonNode value) {
        if (value.isMissingNode() || value.isNull()) {
            return null;
        }
        // An empty string fails the field's validation when the JSON value is not a string.
        return value.isTextual() ? value.textValue() : "";
    }
}
