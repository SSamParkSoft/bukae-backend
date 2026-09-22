package com.java.bukae.user.service.payment;

import com.java.bukae.user.config.TossPaymentsProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Component
public final class TossPaymentsClient {

    private static final Pattern CODE_PATTERN = Pattern.compile(
            "\\\"code\\\"\\s*:\\s*\\\"([^\\\"]{1,100})\\\"");
    private static final Set<String> RETRYABLE_PROVIDER_CODES = Set.of(
            "REJECT_CARD_PAYMENT",
            "REJECT_ACCOUNT_PAYMENT",
            "IDEMPOTENT_REQUEST_PROCESSING");

    private final RestClient restClient;
    private final String secretKey;

    public TossPaymentsClient(
            @Qualifier("tossRestClient") RestClient restClient,
            TossPaymentsProperties properties
    ) {
        this.restClient = restClient;
        this.secretKey = properties.secretKey();
    }

    public BillingAuthorization issueBillingKey(String authKey, String customerKey) {
        requireText(authKey, "auth key");
        requireText(customerKey, "customer key");
        return executeAuthorization(restClient.post()
                .uri("/v1/billing/authorizations/issue")
                .headers(this::applyJsonHeaders)
                .body(Map.of("authKey", authKey, "customerKey", customerKey)));
    }

    public TossPaymentResponse chargeBilling(
            String billingKey,
            String customerKey,
            String orderId,
            String orderName,
            long amount
    ) {
        requireText(billingKey, "billing key");
        requireText(customerKey, "customer key");
        requireText(orderId, "order id");
        requireText(orderName, "order name");
        requireAmount(amount);
        return executeResponse(restClient.post()
                .uri("/v1/billing/{billingKey}", billingKey)
                .headers(headers -> {
                    applyJsonHeaders(headers);
                    headers.set("Idempotency-Key", orderId);
                })
                .body(Map.of(
                        "customerKey", customerKey,
                        "amount", amount,
                        "orderId", orderId,
                        "orderName", orderName)));
    }

    public TossPaymentResponse confirmPayment(String paymentKey, String orderId, long amount) {
        requireText(paymentKey, "payment key");
        requireText(orderId, "order id");
        requireAmount(amount);
        return executeResponse(restClient.post()
                .uri("/v1/payments/confirm")
                .headers(headers -> {
                    applyJsonHeaders(headers);
                    headers.set("Idempotency-Key", orderId);
                })
                .body(Map.of("paymentKey", paymentKey, "orderId", orderId, "amount", amount)));
    }

    public TossPaymentResponse getPayment(String paymentKey) {
        requireText(paymentKey, "payment key");
        return executeResponse(restClient.get()
                .uri("/v1/payments/{paymentKey}", paymentKey)
                .headers(this::applyHeaders));
    }

    public TossPaymentResponse getPaymentByOrderId(String orderId) {
        requireText(orderId, "order id");
        return executeResponse(restClient.get()
                .uri("/v1/payments/orders/{orderId}", orderId)
                .headers(this::applyHeaders));
    }

    public TossPaymentResponse cancel(
            String paymentKey,
            long amount,
            String reason,
            String idempotencyKey
    ) {
        requireText(paymentKey, "payment key");
        requireText(reason, "cancel reason");
        requireText(idempotencyKey, "idempotency key");
        requireAmount(amount);
        return executeResponse(restClient.post()
                .uri("/v1/payments/{paymentKey}/cancel", paymentKey)
                .headers(headers -> {
                    applyJsonHeaders(headers);
                    headers.set("Idempotency-Key", idempotencyKey);
                })
                .body(Map.of("cancelAmount", amount, "cancelReason", reason)));
    }

    public void deleteBillingKey(String billingKey) {
        requireText(billingKey, "billing key");
        try {
            restClient.delete()
                    .uri("/v1/billing/{billingKey}", billingKey)
                    .headers(this::applyHeaders)
                    .retrieve()
                    .toBodilessEntity();
        } catch (RestClientResponseException exception) {
            throw providerFailure(exception);
        } catch (ResourceAccessException exception) {
            throw unknown("NETWORK_TIMEOUT", exception);
        } catch (RestClientException exception) {
            throw unknown("CLIENT_ERROR", exception);
        }
    }

    private BillingAuthorization executeAuthorization(RestClient.RequestHeadersSpec<?> request) {
        try {
            BillingAuthorization response = request.retrieve().body(BillingAuthorization.class);
            if (response == null || response.billingKey() == null || response.customerKey() == null) {
                throw unknown("MALFORMED_RESPONSE", null);
            }
            return response;
        } catch (RestClientResponseException exception) {
            throw providerFailure(exception);
        } catch (ResourceAccessException exception) {
            throw unknown("NETWORK_TIMEOUT", exception);
        } catch (RestClientException exception) {
            throw unknown("CLIENT_ERROR", exception);
        }
    }

    private TossPaymentResponse executeResponse(RestClient.RequestHeadersSpec<?> request) {
        try {
            TossPaymentResponse response = request.retrieve().body(TossPaymentResponse.class);
            if (response == null) {
                throw unknown("MALFORMED_RESPONSE", null);
            }
            validateResponse(response);
            return response;
        } catch (RestClientResponseException exception) {
            throw providerFailure(exception);
        } catch (ResourceAccessException exception) {
            throw unknown("NETWORK_TIMEOUT", exception);
        } catch (RestClientException exception) {
            throw unknown("CLIENT_ERROR", exception);
        }
    }

    private TossPaymentFailure providerFailure(RestClientResponseException exception) {
        int status = exception.getStatusCode().value();
        String code = providerCode(exception.getResponseBodyAsString());
        TossPaymentFailure.Category category = isTemporary(status, code)
                ? TossPaymentFailure.Category.TEMPORARY
                : TossPaymentFailure.Category.PERMANENT;
        return new TossPaymentFailure(category, code, status);
    }

    private static String providerCode(String body) {
        if (body == null || body.isBlank()) {
            return "PROVIDER_ERROR";
        }
        var matcher = CODE_PATTERN.matcher(body);
        return matcher.find() ? matcher.group(1) : "PROVIDER_ERROR";
    }

    private static boolean isTemporary(int status, String code) {
        if (status == 408 || status == 429 || status >= 500) {
            return true;
        }
        String normalized = code == null ? "" : code.toUpperCase();
        return RETRYABLE_PROVIDER_CODES.contains(normalized)
                || normalized.contains("TIMEOUT")
                || normalized.contains("TEMPORARY")
                || normalized.contains("NETWORK")
                || normalized.contains("UNAVAILABLE")
                || normalized.contains("IN_PROGRESS")
                || normalized.contains("RATE_LIMIT");
    }

    private static void validateResponse(TossPaymentResponse response) {
        if (response.paymentKey() == null || response.paymentKey().isBlank()
                || response.orderId() == null || response.orderId().isBlank()
                || response.status() == null || response.status().isBlank()
                || response.currency() == null || response.currency().isBlank()
                || response.totalAmount() <= 0) {
            throw unknown("MALFORMED_RESPONSE", null);
        }
    }

    private void applyHeaders(HttpHeaders headers) {
        headers.set(HttpHeaders.AUTHORIZATION, authorizationHeader());
    }

    private void applyJsonHeaders(HttpHeaders headers) {
        applyHeaders(headers);
        headers.setContentType(MediaType.APPLICATION_JSON);
    }

    private String authorizationHeader() {
        if (secretKey == null || secretKey.isBlank()) {
            throw new TossPaymentFailure(TossPaymentFailure.Category.PERMANENT, "MISSING_SECRET", 0);
        }
        return "Basic " + Base64.getEncoder().encodeToString(
                (secretKey + ":").getBytes(StandardCharsets.UTF_8));
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }

    private static void requireAmount(long amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
    }

    private static TossPaymentFailure unknown(String code, Exception ignored) {
        return new TossPaymentFailure(TossPaymentFailure.Category.UNKNOWN, code, 0);
    }

    public record BillingAuthorization(
            String billingKey,
            String customerKey,
            String authenticatedAt,
            Card card
    ) {
        public BillingAuthorization(String billingKey, String customerKey, String authenticatedAt) {
            this(billingKey, customerKey, authenticatedAt, null);
        }

        public String cardCompany() {
            return card == null ? null : card.company();
        }

        public String cardNumber() {
            return card == null ? null : card.number();
        }
    }

    public record Card(String issuerCode, String number) {
        public String company() {
            if (issuerCode == null) {
                return null;
            }
            // Toss Billing 2024-06-01 uses card.issuerCode (not the acquiring card company).
            // https://docs.tosspayments.com/codes/org-codes#카드사-코드
            return switch (issuerCode) {
                case "3K" -> "기업비씨";
                case "46" -> "광주";
                case "71" -> "롯데";
                case "30" -> "산업";
                case "31" -> "BC";
                case "51" -> "삼성";
                case "38" -> "새마을";
                case "41" -> "신한";
                case "62" -> "신협";
                case "36" -> "씨티";
                case "33", "W1" -> "우리";
                case "37" -> "우체국";
                case "39" -> "저축";
                case "35" -> "전북";
                case "42" -> "제주";
                case "15" -> "카카오뱅크";
                case "3A" -> "케이뱅크";
                case "24" -> "토스뱅크";
                case "21" -> "하나";
                case "61" -> "현대";
                case "11" -> "국민";
                case "91" -> "농협";
                case "34" -> "수협";
                default -> null;
            };
        }
    }
}
