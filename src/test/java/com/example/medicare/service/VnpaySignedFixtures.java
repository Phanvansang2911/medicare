package com.example.medicare.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class VnpaySignedFixtures {
    static final String TEST_KEY = "sandbox-fixture-key";
    static final String MERCHANT = "SBXFIX01";
    private static final ObjectMapper JSON = new ObjectMapper();

    private VnpaySignedFixtures() {}

    static String mac(String input) {
        try {
            Mac signer = Mac.getInstance("HmacSHA512");
            signer.init(new SecretKeySpec(TEST_KEY.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
            return HexFormat.of().formatHex(signer.doFinal(input.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
    }

    static String ipn(String merchant, String reference, String txn, long amount, String code, String status) {
        return ipn(merchant, reference, txn, amount, code, status, null);
    }

    static String ipn(String merchant, String reference, String txn, long amount, String code, String status,
                      String transactionType) {
        Map<String, String> parameters = new TreeMap<>(Map.of(
                "vnp_TmnCode", merchant, "vnp_TxnRef", reference, "vnp_TransactionNo", txn,
                "vnp_Amount", Long.toString(amount * 100), "vnp_ResponseCode", code,
                "vnp_TransactionStatus", status, "vnp_PayDate", "20310506090101", "vnp_OrderInfo", "Dat coc"));
        if (transactionType != null) {
            parameters.put("vnp_TransactionType", transactionType);
        }
        StringJoiner query = new StringJoiner("&");
        parameters.forEach((key, value) -> query.add(key + "=" + URLEncoder.encode(value, StandardCharsets.US_ASCII)));
        return query + "&vnp_SecureHash=" + mac(query.toString());
    }

    static String apiResponse(String command, String reference, String txn, long amount, String code,
                              String status, String type) {
        String amountText = Long.toString(amount * 100);
        String message = "Sandbox test result";
        String time = "20310506090102";
        String orderInfo = "Fixture order";
        String data = String.join("|", "FIXTUREID", command, code, message, MERCHANT, reference, amountText,
                "NCB", time, txn, type, status, orderInfo);
        if ("querydr".equals(command)) {
            data += "||";
        }
        Map<String, String> result = Map.ofEntries(Map.entry("vnp_ResponseId", "FIXTUREID"),
                Map.entry("vnp_Command", command), Map.entry("vnp_ResponseCode", code), Map.entry("vnp_Message", message),
                Map.entry("vnp_TmnCode", MERCHANT), Map.entry("vnp_TxnRef", reference), Map.entry("vnp_Amount", amountText),
                Map.entry("vnp_BankCode", "NCB"), Map.entry("vnp_PayDate", time), Map.entry("vnp_TransactionNo", txn),
                Map.entry("vnp_TransactionType", type), Map.entry("vnp_TransactionStatus", status),
                Map.entry("vnp_OrderInfo", orderInfo), Map.entry("vnp_SecureHash", mac(data)));
        try {
            return JSON.writeValueAsString(result);
        } catch (JsonProcessingException failure) {
            throw new AssertionError(failure);
        }
    }
}
