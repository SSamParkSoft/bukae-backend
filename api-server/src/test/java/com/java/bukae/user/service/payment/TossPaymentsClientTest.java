package com.java.bukae.user.service.payment;

import com.java.bukae.config.AppConfig;
import com.java.bukae.user.config.TossPaymentsProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.net.SocketTimeoutException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.http.HttpMethod.GET;
import static org.springframework.http.HttpMethod.POST;

class TossPaymentsClientTest {

    private static final String SECRET = "test-secret-key";
    private static final String BASIC = "Basic " + Base64.getEncoder().encodeToString(
            (SECRET + ":").getBytes(StandardCharsets.UTF_8));

    @Test
    void issueBillingKey_postsExactTossV2Contract() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        TossPaymentsClient client = new TossPaymentsClient(
                builder.baseUrl("https://api.toss.test").build(), properties());

        server.expect(requestTo("https://api.toss.test/v1/billing/authorizations/issue"))
                .andExpect(method(POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, BASIC))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().json("""
                        {"authKey":"auth-key","customerKey":"bukae_c_customer"}
                        """))
                .andRespond(withSuccess("""
                        {"mId":"billing-merchant","billingKey":"billing-key","customerKey":"bukae_c_customer","authenticatedAt":"2026-07-22T10:00:00Z","method":"카드","card":{"issuerCode":"61","acquirerCode":"31","number":"1234-****-****-5678","cardType":"신용","ownerType":"개인"}}
                        """, MediaType.APPLICATION_JSON));

        TossPaymentsClient.BillingAuthorization authorization = client.issueBillingKey(
                "auth-key", "bukae_c_customer");

        assertThat(authorization.billingKey()).isEqualTo("billing-key");
        assertThat(authorization.customerKey()).isEqualTo("bukae_c_customer");
        assertThat(authorization.cardCompany()).isEqualTo("현대");
        assertThat(authorization.cardNumber()).isEqualTo("1234-****-****-5678");
        server.verify();
    }

    @ParameterizedTest
    @CsvSource({"11,국민", "33,우리", "W1,우리", "3K,기업비씨", "3A,케이뱅크", "24,토스뱅크"})
    void issueBillingKey_mapsNumericAndAlphanumericIssuerCodes(String issuerCode, String company) {
        TossPaymentsClient.BillingAuthorization authorization = issueBillingKeyWithCard(
                "{\"issuerCode\":\"" + issuerCode + "\",\"number\":\"1234-****-****-5678\"}");

        assertThat(authorization.cardCompany()).isEqualTo(company);
        assertThat(authorization.cardNumber()).isEqualTo("1234-****-****-5678");
    }

    @ParameterizedTest
    @ValueSource(strings = {"null", "{}", "{\"issuerCode\":\"99\"}", "{\"issuerCode\":\"\"}"})
    void issueBillingKey_missingOrUnknownCardMetadataDoesNotRejectAuthorization(String cardJson) {
        TossPaymentsClient.BillingAuthorization authorization = issueBillingKeyWithCard(cardJson);

        assertThat(authorization.billingKey()).isEqualTo("billing-key");
        assertThat(authorization.customerKey()).isEqualTo("bukae_c_customer");
        assertThat(authorization.cardCompany()).isNull();
    }

    @Test
    void chargeConfirmLookupAndCancel_useExactPathsBodiesAndIdempotencyHeader() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        TossPaymentsClient client = new TossPaymentsClient(
                builder.baseUrl("https://api.toss.test").build(), properties());
        String paymentJson = """
                {"paymentKey":"payment-key","orderId":"order-1","status":"DONE","totalAmount":13800,"balanceAmount":10800,"currency":"KRW","receipt":{"url":"https://receipt.toss.test/payment-key"},"cancels":[{"transactionKey":"cancel-1","cancelAmount":3000,"cancelReason":"user request","canceledAt":"2026-07-22T11:00:00+09:00","cancelStatus":"DONE"}]}
                """;

        server.expect(requestTo("https://api.toss.test/v1/billing/billing-key"))
                .andExpect(method(POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, BASIC))
                .andExpect(header("Idempotency-Key", "order-1"))
                .andExpect(content().json("""
                        {"customerKey":"bukae_c_customer","amount":13800,"orderId":"order-1","orderName":"Pro monthly"}
                        """))
                .andRespond(withSuccess(paymentJson, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://api.toss.test/v1/payments/confirm"))
                .andExpect(method(POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, BASIC))
                .andExpect(header("Idempotency-Key", "order-1"))
                .andExpect(content().json("""
                        {"paymentKey":"payment-key","orderId":"order-1","amount":13800}
                        """))
                .andRespond(withSuccess(paymentJson, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://api.toss.test/v1/payments/payment-key"))
                .andExpect(method(GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, BASIC))
                .andRespond(withSuccess(paymentJson, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://api.toss.test/v1/payments/orders/order-1"))
                .andExpect(method(GET))
                .andExpect(header(HttpHeaders.AUTHORIZATION, BASIC))
                .andRespond(withSuccess(paymentJson, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://api.toss.test/v1/payments/payment-key/cancel"))
                .andExpect(method(POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, BASIC))
                .andExpect(header("Idempotency-Key", "refund-attempt-1"))
                .andExpect(content().json("""
                        {"cancelAmount":3000,"cancelReason":"user request"}
                        """))
                .andRespond(withSuccess(paymentJson, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://api.toss.test/v1/billing/billing-key"))
                .andExpect(method(org.springframework.http.HttpMethod.DELETE))
                .andExpect(header(HttpHeaders.AUTHORIZATION, BASIC))
                .andRespond(withStatus(HttpStatus.OK));

        assertThat(client.chargeBilling("billing-key", "bukae_c_customer", "order-1", "Pro monthly", 13800)
                .orderId()).isEqualTo("order-1");
        assertThat(client.confirmPayment("payment-key", "order-1", 13800).paymentKey())
                .isEqualTo("payment-key");
        TossPaymentResponse lookedUpPayment = client.getPayment("payment-key");
        assertThat(lookedUpPayment.status()).isEqualTo("DONE");
        assertThat(lookedUpPayment.receiptUrl())
                .isEqualTo("https://receipt.toss.test/payment-key");
        assertThat(lookedUpPayment.balanceAmount()).isEqualTo(10_800L);
        assertThat(lookedUpPayment.cancels()).singleElement()
                .satisfies(cancel -> {
                    assertThat(cancel.transactionKey()).isEqualTo("cancel-1");
                    assertThat(cancel.cancelAmount()).isEqualTo(3_000L);
                    assertThat(cancel.cancelStatus()).isEqualTo("DONE");
                });
        assertThat(client.getPaymentByOrderId("order-1").totalAmount()).isEqualTo(13800);
        assertThat(client.cancel("payment-key", 3000, "user request", "refund-attempt-1").currency())
                .isEqualTo("KRW");
        client.deleteBillingKey("billing-key");
        server.verify();
    }

    @Test
    void tossRestClientReadTimeout_isAtLeastSixtySeconds() {
        assertThat(AppConfig.TOSS_REST_READ_TIMEOUT)
                .isGreaterThanOrEqualTo(Duration.ofSeconds(60));
    }

    @Test
    void providerErrors_areClassifiedWithoutSecretOrProviderMessage() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        TossPaymentsClient client = new TossPaymentsClient(
                builder.baseUrl("https://api.toss.test").build(), properties());

        server.expect(requestTo("https://api.toss.test/v1/payments/payment-key"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"INVALID_CARD\",\"message\":\"secret-key=" + SECRET + "\"}"));

        assertThatThrownBy(() -> client.getPayment("payment-key"))
                .isInstanceOfSatisfying(TossPaymentFailure.class, failure -> {
                    assertThat(failure.category()).isEqualTo(TossPaymentFailure.Category.PERMANENT);
                    assertThat(failure.getMessage()).doesNotContain(SECRET);
                    assertThat(failure.getMessage()).doesNotContain("secret-key");
                });
        server.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"REJECT_CARD_PAYMENT", "REJECT_ACCOUNT_PAYMENT", "IDEMPOTENT_REQUEST_PROCESSING"})
    void officialRetryableProviderCodes_areTemporary(String code) {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        TossPaymentsClient client = new TossPaymentsClient(
                builder.baseUrl("https://api.toss.test").build(), properties());
        server.expect(requestTo("https://api.toss.test/v1/payments/payment-key"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"" + code + "\",\"message\":\"retry\"}"));

        assertThatThrownBy(() -> client.getPayment("payment-key"))
                .isInstanceOfSatisfying(TossPaymentFailure.class,
                        failure -> assertThat(failure.category()).isEqualTo(TossPaymentFailure.Category.TEMPORARY));
        server.verify();
    }

    @Test
    void successResponse_missingRequiredFieldsFailsClosed() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        TossPaymentsClient client = new TossPaymentsClient(
                builder.baseUrl("https://api.toss.test").build(), properties());
        server.expect(requestTo("https://api.toss.test/v1/payments/payment-key"))
                .andRespond(withSuccess("{}", MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.getPayment("payment-key"))
                .isInstanceOfSatisfying(TossPaymentFailure.class,
                        failure -> assertThat(failure.category()).isEqualTo(TossPaymentFailure.Category.UNKNOWN));
        server.verify();
    }

    @Test
    void serverErrors_areTemporaryAndTimeoutIsUnknown() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        TossPaymentsClient client = new TossPaymentsClient(
                builder.baseUrl("https://api.toss.test").build(), properties());

        server.expect(requestTo("https://api.toss.test/v1/payments/payment-key"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"INTERNAL_SERVER_ERROR\",\"message\":\"retry\"}"));
        server.expect(requestTo("https://api.toss.test/v1/payments/order-1"))
                .andRespond(withException(new SocketTimeoutException("secret-key timeout")));

        assertThatThrownBy(() -> client.getPayment("payment-key"))
                .isInstanceOfSatisfying(TossPaymentFailure.class,
                        failure -> assertThat(failure.category()).isEqualTo(TossPaymentFailure.Category.TEMPORARY));
        assertThatThrownBy(() -> client.getPayment("order-1"))
                .isInstanceOfSatisfying(TossPaymentFailure.class, failure -> {
                    assertThat(failure.category()).isEqualTo(TossPaymentFailure.Category.UNKNOWN);
                    assertThat(failure.getMessage()).doesNotContain(SECRET);
                });
        server.verify();
    }

    private TossPaymentsClient.BillingAuthorization issueBillingKeyWithCard(String cardJson) {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        TossPaymentsClient client = new TossPaymentsClient(
                builder.baseUrl("https://api.toss.test").build(), properties());
        server.expect(requestTo("https://api.toss.test/v1/billing/authorizations/issue"))
                .andExpect(method(POST))
                .andRespond(withSuccess("""
                        {"billingKey":"billing-key","customerKey":"bukae_c_customer","card":%s}
                        """.formatted(cardJson), MediaType.APPLICATION_JSON));

        TossPaymentsClient.BillingAuthorization authorization = client.issueBillingKey(
                "auth-key", "bukae_c_customer");
        server.verify();
        return authorization;
    }

    private TossPaymentsProperties properties() {
        return new TossPaymentsProperties(
                "test-client-key", SECRET, URI.create("https://api.toss.test"),
                URI.create("https://bukae.test/billing"),
                Base64.getEncoder().encodeToString(new byte[32]), 1);
    }
}
