package com.example.medicare.service;

import com.example.medicare.config.VnpaySandboxProperties;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Component
class VnpaySandboxGateway {
    private static final int MAX_RESPONSE_BYTES = 16_384;
    private final VnpaySandboxProperties config;
    private final RestClient http;
    private final ObjectMapper mapper;
    private final Clock clock;

    VnpaySandboxGateway(VnpaySandboxProperties config, RestClient http, ObjectMapper mapper, Clock clock) {
        this.config = config;
        this.http = http;
        this.mapper = mapper;
        this.clock = clock;
    }

    String checkout(PaymentOrder order) {
        if (!config.checkoutReady() || !config.getMerchantCode().equals(order.merchant())) {
            throw new GatewayException("Sandbox checkout is unavailable");
        }
        Map<String, String> fields = Map.ofEntries(
                Map.entry("vnp_Version", VnpayProtocol.VERSION), Map.entry("vnp_Command", "pay"),
                Map.entry("vnp_TmnCode", order.merchant()), Map.entry("vnp_TxnRef", order.reference()),
                Map.entry("vnp_Amount", VnpayProtocol.encodedAmount(order.amountVnd())), Map.entry("vnp_CurrCode", "VND"),
                Map.entry("vnp_OrderType", "other"), Map.entry("vnp_Locale", "vn"),
                Map.entry("vnp_OrderInfo", "Thanh toan dat coc " + order.reference()),
                Map.entry("vnp_ReturnUrl", config.getReturnUrl()), Map.entry("vnp_IpAddr", order.ip()),
                Map.entry("vnp_CreateDate", VnpayProtocol.date(order.createdAt())),
                Map.entry("vnp_ExpireDate", VnpayProtocol.date(order.expiresAt())));
        String data = VnpayProtocol.canonicalPay(fields);
        return config.getPaymentUrl() + "?" + data + "&" + VnpayProtocol.HASH + "="
                + VnpayProtocol.sign(config.getHashSecret(), data);
    }

    PaymentNotice verifyIpn(String query) {
        if (!config.credentialsReady()) {
            throw new GatewayException("Sandbox IPN is unavailable");
        }
        Map<String, String> fields = VnpayProtocol.parsePayQuery(query);
        String type = fields.get(VnpayProtocol.HASH_TYPE);
        String data = VnpayProtocol.canonicalPay(fields);
        if ((type != null && !type.equalsIgnoreCase("HMACSHA512"))
                || !VnpayProtocol.matches(config.getHashSecret(), data, fields.get(VnpayProtocol.HASH))) {
            throw new BadSignature();
        }
        if (!config.getMerchantCode().equals(fields.get("vnp_TmnCode"))) {
            throw new BadSignature();
        }
        String reference = fields.get("vnp_TxnRef");
        String code = fields.get("vnp_ResponseCode");
        String status = fields.get("vnp_TransactionStatus");
        String currency = fields.get("vnp_CurrCode");
        String command = fields.getOrDefault("vnp_Command", "pay");
        String transactionType = fields.getOrDefault("vnp_TransactionType", "01");
        if (reference == null || !reference.matches("[A-Za-z0-9]{1,100}") || !twoDigits(code) || !twoDigits(status)
                || !"pay".equals(command) || !"01".equals(transactionType)
                || (currency != null && !"VND".equals(currency))) {
            throw new IllegalArgumentException("Invalid IPN fields");
        }
        long amount = VnpayProtocol.decodedAmount(fields.get("vnp_Amount"));
        String transactionNo = VnpayProtocol.normalizedTransactionNumber(fields.get("vnp_TransactionNo"));
        if ("00".equals(code) && "00".equals(status) && transactionNo == null) {
            throw new IllegalArgumentException("Missing payment transaction number");
        }
        try {
            return new PaymentNotice(config.getMerchantCode(), reference, transactionNo, amount, code, status,
                    VnpayProtocol.parseDate(fields.get("vnp_PayDate")));
        } catch (DateTimeParseException ex) {
            throw new IllegalArgumentException("Invalid IPN date");
        }
    }

    Result query(String merchant, String reference, Instant originalCreatedAt, String transactionNo) {
        Map<String, String> request = common("querydr", merchant, reference, originalCreatedAt, requestId(), clock.instant());
        request.put("vnp_OrderInfo", "Tra cuu " + reference);
        if (transactionNo != null) {
            request.put("vnp_TransactionNo", transactionNo);
        }
        return exchange(request, VnpayProtocol.QUERY_REQUEST, VnpayProtocol.QUERY_RESPONSE);
    }

    Result refund(RefundOrder order) {
        Map<String, String> request = common("refund", order.merchant(), order.reference(), order.originalCreatedAt(),
                order.requestId(), order.sentAt());
        request.put("vnp_TransactionType", "02");
        request.put("vnp_TransactionNo", order.originalTransactionNo());
        request.put("vnp_Amount", VnpayProtocol.encodedAmount(order.amountVnd()));
        request.put("vnp_CreateBy", "MediCare");
        request.put("vnp_OrderInfo", "Hoan coc " + order.requestId());
        return exchange(request, VnpayProtocol.REFUND_REQUEST, VnpayProtocol.REFUND_RESPONSE);
    }

    private Map<String, String> common(String command, String merchant, String reference, Instant originalCreatedAt,
                                       String requestId, Instant sentAt) {
        if (!config.transactionReady() || !config.getMerchantCode().equals(merchant)) {
            throw new GatewayException("Sandbox transaction API is unavailable");
        }
        return new HashMap<>(Map.of("vnp_RequestId", requestId, "vnp_Version", VnpayProtocol.VERSION,
                "vnp_Command", command, "vnp_TmnCode", merchant, "vnp_TxnRef", reference,
                "vnp_TransactionDate", VnpayProtocol.date(originalCreatedAt),
                "vnp_CreateDate", VnpayProtocol.date(sentAt), "vnp_IpAddr", config.getApiIp()));
    }

    private Result exchange(Map<String, String> request, List<String> requestOrder, List<String> responseOrder) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new GatewayException("Sandbox call requires a closed database transaction");
        }
        request.put(VnpayProtocol.HASH, VnpayProtocol.sign(config.getHashSecret(),
                VnpayProtocol.canonicalApi(request, requestOrder)));
        try {
            byte[] bytes = http.post().uri(VnpaySandboxProperties.SANDBOX_TRANSACTION)
                    .contentType(MediaType.APPLICATION_JSON).body(request)
                    .exchange((sent, response) -> {
                        if (!response.getStatusCode().is2xxSuccessful()) {
                            throw new GatewayException("Sandbox transaction API returned an HTTP error");
                        }
                        byte[] body = response.getBody().readNBytes(MAX_RESPONSE_BYTES + 1);
                        if (body.length > MAX_RESPONSE_BYTES) {
                            throw new GatewayException("Sandbox transaction response is too large");
                        }
                        return body;
                    });
            Map<String, String> fields = readFields(bytes);
            if (!VnpayProtocol.matches(config.getHashSecret(), VnpayProtocol.canonicalApi(fields, responseOrder),
                    fields.get(VnpayProtocol.HASH))) {
                throw new GatewayException("Sandbox transaction response signature is invalid");
            }
            String command = fields.getOrDefault("vnp_Command", "");
            if ((!command.isEmpty() && !request.get("vnp_Command").equals(command))
                    || !request.get("vnp_TmnCode").equals(fields.get("vnp_TmnCode"))
                    || !request.get("vnp_TxnRef").equals(fields.get("vnp_TxnRef"))
                    || !twoDigits(fields.get("vnp_ResponseCode"))) {
                throw new GatewayException("Sandbox transaction response does not match the request");
            }
            String amount = fields.getOrDefault("vnp_Amount", "");
            Long decodedAmount = amount.isEmpty() || amount.matches("0{1,12}") ? null
                    : VnpayProtocol.decodedAmount(amount);
            return new Result(fields.get("vnp_ResponseCode"), fields.get("vnp_TransactionStatus"),
                    fields.get("vnp_TransactionType"), VnpayProtocol.normalizedTransactionNumber(
                            fields.get("vnp_TransactionNo")), decodedAmount,
                    VnpayProtocol.parseDate(fields.get("vnp_PayDate")));
        } catch (RestClientException | IOException | IllegalArgumentException | DateTimeParseException failure) {
            // Spring HTTP exceptions and JSON parser errors can include provider fields or payloads.
            throw new GatewayException("Sandbox transaction API unavailable or returned invalid data");
        }
    }

    private Map<String, String> readFields(byte[] bytes) throws IOException {
        JsonNode tree = mapper.reader().with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(bytes);
        if (tree == null || !tree.isObject()) {
            throw new GatewayException("Sandbox transaction response must be a JSON object");
        }
        Map<String, String> fields = new HashMap<>();
        var iterator = tree.fields();
        while (iterator.hasNext()) {
            var field = iterator.next();
            JsonNode value = field.getValue();
            if (value.isTextual() || value.isIntegralNumber()) {
                fields.put(field.getKey(), value.asText());
            } else if (!value.isNull() && field.getKey().startsWith("vnp_")) {
                throw new GatewayException("Invalid sandbox transaction field");
            }
        }
        return fields;
    }

    private static boolean twoDigits(String value) {
        return value != null && value.matches("[0-9]{2}");
    }

    static String requestId() {
        return UUID.randomUUID().toString().replace("-", "");
    }

    record PaymentOrder(String merchant, String reference, long amountVnd, String ip,
                        Instant createdAt, Instant expiresAt) {}

    record PaymentNotice(String merchant, String reference, String transactionNo, long amountVnd,
                         String responseCode, String status, Instant paidAt) {
        boolean paid() {
            return "00".equals(responseCode) && "00".equals(status);
        }
    }

    record RefundOrder(String merchant, String reference, String originalTransactionNo, long amountVnd,
                       Instant originalCreatedAt, String requestId, Instant sentAt) {}

    record Result(String code, String status, String type, String transactionNo, Long amountVnd, Instant paidAt) {
        boolean paymentSucceeded() {
            return "00".equals(code) && "00".equals(status) && "01".equals(type)
                    && amountVnd != null && VnpayProtocol.transactionNumber(transactionNo);
        }

        boolean refundSucceeded() {
            return "00".equals(code) && "00".equals(status) && "02".equals(type)
                    && amountVnd != null && VnpayProtocol.transactionNumber(transactionNo);
        }
    }

    static final class BadSignature extends RuntimeException {}

    static final class GatewayException extends RuntimeException {
        GatewayException(String message) {
            super(message);
        }
    }
}
