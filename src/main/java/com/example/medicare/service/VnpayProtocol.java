package com.example.medicare.service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.StringJoiner;
import java.util.TreeMap;

final class VnpayProtocol {
    static final String HASH = "vnp_SecureHash";
    static final String HASH_TYPE = "vnp_SecureHashType";
    static final String VERSION = "2.1.0";
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuuMMddHHmmss")
            .withResolverStyle(ResolverStyle.STRICT);
    static final List<String> QUERY_REQUEST = List.of("vnp_RequestId", "vnp_Version", "vnp_Command",
            "vnp_TmnCode", "vnp_TxnRef", "vnp_TransactionDate", "vnp_CreateDate", "vnp_IpAddr", "vnp_OrderInfo");
    static final List<String> REFUND_REQUEST = List.of("vnp_RequestId", "vnp_Version", "vnp_Command",
            "vnp_TmnCode", "vnp_TransactionType", "vnp_TxnRef", "vnp_Amount", "vnp_TransactionNo",
            "vnp_TransactionDate", "vnp_CreateBy", "vnp_CreateDate", "vnp_IpAddr", "vnp_OrderInfo");
    static final List<String> REFUND_RESPONSE = List.of("vnp_ResponseId", "vnp_Command", "vnp_ResponseCode",
            "vnp_Message", "vnp_TmnCode", "vnp_TxnRef", "vnp_Amount", "vnp_BankCode", "vnp_PayDate",
            "vnp_TransactionNo", "vnp_TransactionType", "vnp_TransactionStatus", "vnp_OrderInfo");
    static final List<String> QUERY_RESPONSE = java.util.stream.Stream.concat(
            REFUND_RESPONSE.stream(), java.util.stream.Stream.of("vnp_PromotionCode", "vnp_PromotionAmount")).toList();

    private VnpayProtocol() {}

    static String canonicalPay(Map<String, String> fields) {
        StringJoiner joined = new StringJoiner("&");
        new TreeMap<>(fields).forEach((key, value) -> {
            if (!HASH.equals(key) && !HASH_TYPE.equals(key) && value != null && !value.isEmpty()) {
                if (!value.chars().allMatch(c -> c >= 32 && c <= 126)) {
                    throw new IllegalArgumentException("Invalid PAY field character");
                }
                joined.add(URLEncoder.encode(key, StandardCharsets.US_ASCII) + "="
                        + URLEncoder.encode(value, StandardCharsets.US_ASCII));
            }
        });
        return joined.toString();
    }

    static Map<String, String> parsePayQuery(String query) {
        if (query == null || query.isEmpty() || query.length() > 4096) {
            throw new IllegalArgumentException("Invalid PAY query");
        }
        Map<String, String> fields = new HashMap<>();
        for (String part : query.split("&", -1)) {
            int equals = part.indexOf('=');
            if (equals <= 0) {
                throw new IllegalArgumentException("Invalid PAY parameter");
            }
            String name = URLDecoder.decode(part.substring(0, equals), StandardCharsets.UTF_8);
            String value = URLDecoder.decode(part.substring(equals + 1), StandardCharsets.UTF_8);
            if (!name.matches("vnp_[A-Za-z0-9]{1,40}") || value.length() > 255
                    || fields.putIfAbsent(name, value) != null) {
                throw new IllegalArgumentException("Invalid or repeated PAY parameter");
            }
        }
        return fields;
    }

    static String canonicalApi(Map<String, String> fields, List<String> order) {
        StringJoiner joined = new StringJoiner("|");
        for (String key : order) {
            String value = fields.getOrDefault(key, "");
            if (value.indexOf('|') >= 0 || value.chars().anyMatch(Character::isISOControl)) {
                throw new IllegalArgumentException("Invalid transaction API field");
            }
            joined.add(value);
        }
        return joined.toString();
    }

    static String sign(String secret, String data) {
        return HexFormat.of().formatHex(mac(secret, data));
    }

    static boolean matches(String secret, String data, String signedHash) {
        return signedHash != null && signedHash.matches("[A-Fa-f0-9]{128}")
                && MessageDigest.isEqual(mac(secret, data), HexFormat.of().parseHex(signedHash));
    }

    private static byte[] mac(String secret, String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA512");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException error) {
            throw new IllegalStateException("HMAC-SHA512 unavailable");
        }
    }

    static String date(Instant instant) {
        return DATE.format(instant.atZone(DepositHoldService.CLINIC_ZONE));
    }

    static Instant parseDate(String value) {
        return value == null || value.isEmpty() ? null
                : LocalDateTime.parse(value, DATE).atZone(DepositHoldService.CLINIC_ZONE).toInstant();
    }

    static String encodedAmount(long amountVnd) {
        if (amountVnd <= 0 || amountVnd > 9_999_999_999L) {
            throw new IllegalArgumentException("Invalid VND amount");
        }
        return Long.toString(amountVnd * 100);
    }

    static long decodedAmount(String providerAmount) {
        if (providerAmount == null || !providerAmount.matches("[0-9]{1,12}")) {
            throw new IllegalArgumentException("Invalid provider amount");
        }
        long amount = Long.parseLong(providerAmount);
        if (amount == 0 || amount % 100 != 0) {
            throw new IllegalArgumentException("Unsupported provider amount");
        }
        return amount / 100;
    }

    static boolean transactionNumber(String value) {
        return value != null && value.matches("[0-9]{1,15}") && Long.parseLong(value) > 0;
    }

    static String normalizedTransactionNumber(String value) {
        return transactionNumber(value) ? Long.toString(Long.parseLong(value)) : null;
    }
}
