package dev.expenseledger;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class ExpenseLedgerApiTest {
    private static final String AUTH = "/api/v1/auth";
    private static final String EXPENSES = "/api/v1/expenses";
    private static final String PASSWORD = "test-password-2027";

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @LocalServerPort
    int port;

    @Autowired
    JsonMapper json;

    @Autowired
    JdbcClient database;

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry properties) {
        String localUrl = System.getenv("TEST_DB_URL");
        if (localUrl != null && !localUrl.isBlank()) {
            properties.add("spring.datasource.url", () -> localUrl);
            properties.add("spring.datasource.username", () -> System.getenv("TEST_DB_USER"));
            properties.add("spring.datasource.password", () -> System.getenv("TEST_DB_PASSWORD"));
            return;
        }

        // Testcontainers removes this disposable database when the test JVM exits.
        var postgres = new PostgreSQLContainer("postgres:17");
        postgres.start();
        properties.add("spring.datasource.url", postgres::getJdbcUrl);
        properties.add("spring.datasource.username", postgres::getUsername);
        properties.add("spring.datasource.password", postgres::getPassword);
    }

    @Test
    void reportsHealthyDatabaseWithoutAuthentication() throws Exception {
        var response = request("GET", "/actuator/health", null, null);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(read(response).path("status").asString()).isEqualTo("UP");
    }

    @Test
    void servesSwaggerAndDocumentsWhichEndpointsRequireBearerAuth() throws Exception {
        var entry = request("GET", "/swagger-ui.html", null, null);
        assertThat(entry.statusCode()).isEqualTo(302);
        String uiPath = entry.headers().firstValue("Location").orElseThrow();
        var ui = request("GET", uiPath, null, null);
        assertThat(ui.statusCode()).isEqualTo(200);
        assertThat(ui.body()).contains("swagger-ui-bundle.js");
        assertThat(request("GET", "/swagger-ui/swagger-ui-bundle.js", null, null).statusCode())
                .isEqualTo(200);

        var config = request("GET", "/v3/api-docs/swagger-config", null, null);
        assertThat(config.statusCode()).isEqualTo(200);
        assertThat(read(config).path("url").asString()).isEqualTo("/v3/api-docs");
        assertThat(request("GET", "/v3/api-docs.yaml", null, null).statusCode()).isEqualTo(200);

        var response = request("GET", "/v3/api-docs", null, null);
        assertThat(response.statusCode()).isEqualTo(200);
        var spec = read(response);
        assertThat(spec.at("/components/securitySchemes/bearerAuth/scheme").asString()).isEqualTo("bearer");
        var paths = spec.path("paths");
        assertThat(paths.path(AUTH + "/register").path("post").path("security").size()).isZero();
        assertThat(paths.path(AUTH + "/login").path("post").path("security").size()).isZero();
        assertThat(paths.path(AUTH + "/logout").path("post").at("/security/0").has("bearerAuth")).isTrue();
        assertThat(paths.path(EXPENSES).path("get").at("/security/0").has("bearerAuth")).isTrue();
        var register = paths.path(AUTH + "/register").path("post").path("responses");
        var login = paths.path(AUTH + "/login").path("post").path("responses");
        var logout = paths.path(AUTH + "/logout").path("post").path("responses");
        var expenseCollection = paths.path(EXPENSES);
        var expenseItem = paths.path(EXPENSES + "/{id}");
        assertThat(register.propertyNames()).containsExactlyInAnyOrder("201", "400", "409");
        assertThat(login.propertyNames()).containsExactlyInAnyOrder("200", "400", "401");
        assertThat(logout.propertyNames()).containsExactlyInAnyOrder("204", "401");
        assertThat(expenseCollection.at("/post/responses").propertyNames())
                .containsExactlyInAnyOrder("201", "400", "401");
        assertThat(expenseCollection.at("/get/responses").propertyNames())
                .containsExactlyInAnyOrder("200", "400", "401");
        assertThat(expenseItem.at("/get/responses").propertyNames())
                .containsExactlyInAnyOrder("200", "400", "401", "404");
        assertThat(expenseItem.at("/put/responses").propertyNames())
                .containsExactlyInAnyOrder("200", "400", "401", "404");
        assertThat(expenseItem.at("/delete/responses").propertyNames())
                .containsExactlyInAnyOrder("204", "400", "401", "404");
        assertThat(register.at("/409/content").has("application/problem+json")).isTrue();
        assertThat(login.at("/401/content").has("application/problem+json")).isTrue();
        assertThat(logout.path("401").has("content")).isFalse();
        assertThat(expenseCollection.at("/post/responses/201/content").isObject()).isTrue();
        assertThat(expenseItem.at("/get/responses/404/content").has("application/problem+json")).isTrue();
        assertThat(request("GET", EXPENSES, null, null).statusCode()).isEqualTo(401);
    }

    @Test
    void registersAccountAndRevokesOnlyTheCurrentSession() throws Exception {
        String email = newEmail();
        String uppercaseEmail = email.toUpperCase(Locale.ROOT);
        var registration = request("POST", AUTH + "/register", null, credentials(uppercaseEmail, PASSWORD));
        assertThat(registration.statusCode()).isEqualTo(201);
        assertThat(read(registration).path("email").asString()).isEqualTo(email);
        assertThat(read(registration).has("password")).isFalse();
        String storedPassword = database.sql("SELECT password_hash FROM accounts WHERE email = :email")
                .param("email", email)
                .query(String.class)
                .single();
        assertThat(storedPassword).isNotEqualTo(PASSWORD);
        assertThat(request("POST", AUTH + "/register", null, credentials(email, PASSWORD)).statusCode())
                .isEqualTo(409);
        assertThat(request("POST", AUTH + "/login", null, credentials(email, "wrong-password")).statusCode())
                .isEqualTo(401);
        assertThat(request("POST", AUTH + "/login", null, credentials(newEmail(), PASSWORD)).statusCode())
                .isEqualTo(401);

        String token = login(email);
        String secondToken = login(email);
        assertThat(token).isNotEqualTo(secondToken);
        assertThat(request("GET", EXPENSES, token, null).statusCode()).isEqualTo(200);
        assertThat(request("POST", AUTH + "/logout", token, null).statusCode()).isEqualTo(204);
        assertThat(request("GET", EXPENSES, token, null).statusCode()).isEqualTo(401);
        assertThat(request("GET", EXPENSES, secondToken, null).statusCode()).isEqualTo(200);
    }

    @Test
    void deniesRequestsWithMissingOrExpiredCredentials() throws Exception {
        assertThat(request("GET", EXPENSES, null, null).statusCode()).isEqualTo(401);

        String email = newEmail();
        register(email);
        String token = login(email);
        assertThat(database.sql("""
                UPDATE sessions SET expires_at = now() - INTERVAL '1 minute'
                WHERE account_id = (SELECT id FROM accounts WHERE email = :email)
                """)
                .param("email", email)
                .update()).isEqualTo(1);

        var denied = request("GET", EXPENSES, token, null);
        assertThat(denied.statusCode()).isEqualTo(401);
        assertThat(denied.headers().firstValue("WWW-Authenticate").orElseThrow())
                .contains("invalid_token");
    }

    @Test
    void createsListsReplacesAndDeletesExpenses() throws Exception {
        String token = registerAndLogin();
        String older = create(token, "3.25", "2026-08-01");
        String newer = create(token, "7.90", "2026-08-02");

        var firstPage = request("GET", EXPENSES + "?page=0&size=1", token, null);
        assertThat(firstPage.statusCode()).isEqualTo(200);
        assertThat(itemPath(read(firstPage).path("items").get(0))).isEqualTo(newer);
        assertThat(read(firstPage).path("hasMore").asBoolean()).isTrue();

        var secondPage = request("GET", EXPENSES + "?page=1&size=1", token, null);
        assertThat(secondPage.statusCode()).isEqualTo(200);
        assertThat(itemPath(read(secondPage).path("items").get(0))).isEqualTo(older);
        assertThat(read(secondPage).path("hasMore").asBoolean()).isFalse();

        var replaced = request("PUT", newer, token, expense("11.20", "2026-08-03"));
        assertThat(replaced.statusCode()).isEqualTo(200);
        assertThat(itemPath(read(replaced))).isEqualTo(newer);
        var loaded = request("GET", newer, token, null);
        assertThat(loaded.statusCode()).isEqualTo(200);
        assertThat(read(loaded).path("amount").decimalValue()).isEqualByComparingTo(new BigDecimal("11.20"));
        assertThat(read(loaded).path("spentOn").asString()).isEqualTo("2026-08-03");

        assertThat(request("DELETE", newer, token, null).statusCode()).isEqualTo(204);
        assertThat(request("GET", newer, token, null).statusCode()).isEqualTo(404);
    }

    @Test
    void hidesOtherAccountsExpensesFromAllOperations() throws Exception {
        String owner = registerAndLogin();
        String otherUser = registerAndLogin();
        String item = create(owner, "10.10", "2026-08-03");

        var list = request("GET", EXPENSES, otherUser, null);
        assertThat(list.statusCode()).isEqualTo(200);
        assertThat(read(list).path("items").size()).isZero();
        assertThat(request("GET", item, otherUser, null).statusCode()).isEqualTo(404);
        assertThat(request("PUT", item, otherUser, expense("15.00", "2026-08-03")).statusCode())
                .isEqualTo(404);
        assertThat(request("DELETE", item, otherUser, null).statusCode()).isEqualTo(404);

        var original = request("GET", item, owner, null);
        assertThat(original.statusCode()).isEqualTo(200);
        assertThat(read(original).path("amount").decimalValue()).isEqualByComparingTo(new BigDecimal("10.10"));
    }

    @Test
    void rejectsInvalidMoneyAndInvalidRequestParameters() throws Exception {
        String token = registerAndLogin();

        var invalidAmount = request("POST", EXPENSES, token, expense("1.234", "2026-08-03"));
        assertThat(invalidAmount.statusCode()).isEqualTo(400);
        assertThat(invalidAmount.headers().firstValue("Content-Type").orElseThrow())
                .contains("application/problem+json");
        assertThat(read(invalidAmount).path("violations").path(0).path("field").asString(null)).isEqualTo("amount");

        assertThat(request("POST", EXPENSES, token, expense("0.00", "2026-08-03")).statusCode())
                .isEqualTo(400);
        assertThat(request("POST", EXPENSES, token, expense("2.00", "2026-02-30")).statusCode())
                .isEqualTo(400);
        assertThat(request("POST", EXPENSES, token, expense("2.00", "2026-08-03").replace("GBP", "JPY"))
                .statusCode()).isEqualTo(400);
        assertThat(request("GET", EXPENSES + "?page=-1&size=101", token, null).statusCode()).isEqualTo(400);
        assertThat(request("GET", EXPENSES + "/not-a-uuid", token, null).statusCode()).isEqualTo(400);
        assertThat(read(request("GET", EXPENSES, token, null)).path("items").size()).isZero();
    }

    private String create(String token, String amount, String date) throws Exception {
        var response = request("POST", EXPENSES, token, expense(amount, date));
        assertThat(response.statusCode()).withFailMessage(response.body()).isEqualTo(201);
        assertThat(read(response).path("amount").decimalValue()).isEqualByComparingTo(new BigDecimal(amount));
        String path = response.headers().firstValue("Location").orElseThrow();
        assertThat(path).isEqualTo(itemPath(read(response)));
        return path;
    }

    private String registerAndLogin() throws Exception {
        String email = newEmail();
        register(email);
        return login(email);
    }

    private void register(String email) throws Exception {
        var response = request("POST", AUTH + "/register", null, credentials(email, PASSWORD));
        assertThat(response.statusCode()).withFailMessage(response.body()).isEqualTo(201);
    }

    private String login(String email) throws Exception {
        var response = request("POST", AUTH + "/login", null, credentials(email, PASSWORD));
        assertThat(response.statusCode()).withFailMessage(response.body()).isEqualTo(200);
        var session = read(response);
        assertThat(session.size()).isEqualTo(2);
        assertThat(session.path("expiresAt").asString()).isNotBlank();
        String token = session.path("accessToken").asString();
        assertThat(token).isNotBlank();
        return token;
    }

    private HttpResponse<String> request(String method, String path, String token, String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .timeout(Duration.ofSeconds(10));
        if (token != null) {
            request.header("Authorization", "Bearer " + token);
        }
        if (body != null) {
            request.header("Content-Type", "application/json");
        }
        request.method(method, body == null ? HttpRequest.BodyPublishers.noBody()
                : HttpRequest.BodyPublishers.ofString(body));
        return http.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode read(HttpResponse<String> response) {
        return json.readTree(response.body());
    }

    private static String newEmail() {
        return "user-" + UUID.randomUUID() + "@example.com";
    }

    private static String itemPath(JsonNode expense) {
        return EXPENSES + "/" + expense.path("id").asString();
    }

    private static String credentials(String email, String password) {
        return """
                {"email":"%s","password":"%s"}
                """.formatted(email, password);
    }

    private static String expense(String amount, String date) {
        return """
                {"amount":%s,"currency":"GBP","category":"FOOD","spentOn":"%s","description":"Lunch"}
                """.formatted(amount, date);
    }
}
