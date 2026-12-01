package vn.rikkei.cinemabox;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@SpringBootTest
@AutoConfigureMockMvc
class CustomerApiTest {
    private static final String PATH = "/api/customers";
    private static final String EMAIL = "customer-api-test@example.com";
    private static final String NEW_CUSTOMER = """
            {"fullName":"Trần Thị Thu","email":"customer-api-test@example.com","phone":"0912345678"}
            """;

    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ObjectMapper json;

    @AfterEach
    void removeCustomer() {
        jdbc.update("DELETE FROM customers WHERE email = ?", EMAIL);
    }

    @Test
    void createsCustomerWithDefaultsAndReadsSameResponse() throws Exception {
        byte[] response = create(NEW_CUSTOMER).andExpect(status().isCreated())
                .andExpect(jsonPath("$.fullName").value("Trần Thị Thu"))
                .andExpect(jsonPath("$.email").value(EMAIL))
                .andExpect(jsonPath("$.phone").value("0912345678"))
                .andExpect(jsonPath("$.memberLevel").value("STANDARD"))
                .andExpect(jsonPath("$.createdAt").isString())
                .andReturn().getResponse().getContentAsByteArray();
        var created = json.readTree(response);
        byte[] fetched = mvc.perform(get(PATH + "/{id}", created.path("id").asLong()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        assertThat(json.readTree(fetched)).isEqualTo(created);
        mvc.perform(get(PATH + "/{id}", Long.MAX_VALUE))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void validatesEachFieldAndRejectsMalformedBody() throws Exception {
        create("""
                {"fullName":"   ","email":"invalid","phone":"1234567890","memberLevel":"SILVER"}
                """).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.details[*].field",
                        containsInAnyOrder("fullName", "email", "phone", "memberLevel")));
        create("{").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.path").value(PATH))
                .andExpect(jsonPath("$.details").isArray());
        create(NEW_CUSTOMER + "{}").andExpect(status().isBadRequest());
        assertThat(customerCount()).isZero();
    }

    @Test
    void duplicateEmailReturnsConflictAndDoesNotInsert() throws Exception {
        String goldCustomer = """
                {"fullName":"Trần Thị Thu","email":"customer-api-test@example.com","memberLevel":"GOLD"}
                """;
        create(goldCustomer).andExpect(status().isCreated())
                .andExpect(jsonPath("$.memberLevel").value("GOLD"));
        create(NEW_CUSTOMER).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("CONFLICT"));
        assertThat(customerCount()).isEqualTo(1);
    }

    @Test
    void listsNewestFirstAndReturnsAnEmptyPagePastTheEnd() throws Exception {
        create(NEW_CUSTOMER).andExpect(status().isCreated());
        int total = jdbc.queryForObject("SELECT COUNT(*) FROM customers", Integer.class);
        List<Long> ids = jdbc.queryForList("""
                SELECT id FROM customers ORDER BY created_at DESC, id DESC FETCH FIRST 5 ROWS ONLY
                """, Long.class);
        byte[] response = mvc.perform(get(PATH)).andExpect(status().isOk())
                .andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(5))
                .andExpect(jsonPath("$.totalElements").value(total))
                .andExpect(jsonPath("$.totalPages").value((total + 4) / 5))
                .andReturn().getResponse().getContentAsByteArray();
        assertThat(json.readTree(response).path("content"))
                .extracting(customer -> customer.path("id").asLong()).containsExactlyElementsOf(ids);

        for (String page : List.of("1000", String.valueOf(Integer.MAX_VALUE))) {
            mvc.perform(get(PATH).param("page", page).param("size", "20"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.content").isEmpty())
                    .andExpect(jsonPath("$.totalElements").value(total));
        }
    }

    @Test
    void rejectsInvalidPaginationAndInvalidIdWithBadRequest() throws Exception {
        for (String page : List.of("-1", "abc", "")) {
            mvc.perform(get(PATH).param("page", page)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("BAD_REQUEST"));
        }
        for (String size : List.of("0", "21", "abc", "")) {
            mvc.perform(get(PATH).param("size", size)).andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("BAD_REQUEST"));
        }
        mvc.perform(get(PATH + "/{id}", "abc")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("BAD_REQUEST"));
    }

    private ResultActions create(String body) throws Exception {
        return mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private int customerCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM customers WHERE email = ?", Integer.class, EMAIL);
    }
}
