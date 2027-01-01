package com.example.medicare.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.net.URI;
import java.time.Duration;

@Configuration
@ConfigurationProperties(prefix = "medicare.vnpay")
@Getter
@Setter
public class VnpaySandboxProperties {
    public static final String SANDBOX_PAYMENT = "https://sandbox.vnpayment.vn/paymentv2/vpcpay.html";
    public static final String SANDBOX_MERCHANT_PAYMENT = "https://sandbox.vnpaytest.vn/paymentv2/vpcpay.html";
    public static final String SANDBOX_TRANSACTION = "https://sandbox.vnpayment.vn/merchant_webapi/api/transaction";
    public static final String IPN_PATH = "/api/payments/vnpay/ipn";

    private String merchantCode;
    private String hashSecret;
    private String paymentUrl = SANDBOX_PAYMENT;
    private String transactionUrl = SANDBOX_TRANSACTION;
    private String returnUrl;
    private String ipnUrl;
    private String apiIp;
    private Duration connectTimeout = Duration.ofSeconds(3);
    private Duration readTimeout = Duration.ofSeconds(7);
    private boolean reconciliationEnabled;
    private boolean refundWorkerEnabled;
    private Duration reconciliationInterval = Duration.ofSeconds(30);
    private Duration reconciliationWindow = Duration.ofHours(24);
    private Duration refundPollInterval = Duration.ofMinutes(1);
    private Duration refundLease = Duration.ofSeconds(30);
    private int batchSize = 20;

    public boolean credentialsReady() {
        return merchantCode != null && merchantCode.matches("[A-Za-z0-9]{8}")
                && hashSecret != null && !hashSecret.isBlank();
    }

    public boolean checkoutReady() {
        return credentialsReady() && (SANDBOX_PAYMENT.equals(paymentUrl) || SANDBOX_MERCHANT_PAYMENT.equals(paymentUrl))
                && validHttps(returnUrl, null) && !IPN_PATH.equals(URI.create(returnUrl).getRawPath())
                && validHttps(ipnUrl, IPN_PATH);
    }

    public boolean transactionReady() {
        return credentialsReady() && SANDBOX_TRANSACTION.equals(transactionUrl) && validIp(apiIp);
    }

    public boolean reconciliationReady() {
        return transactionReady() && reconciliationEnabled;
    }

    public boolean refundWorkerReady() {
        return transactionReady() && refundWorkerEnabled;
    }

    public static boolean validIp(String ip) {
        if (ip == null || ip.length() > 45) {
            return false;
        }
        if (ip.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) {
            for (String octet : ip.split("\\.")) {
                if (Integer.parseInt(octet) > 255) {
                    return false;
                }
            }
            return true;
        }
        if (!ip.contains(":") || !ip.matches("[a-fA-F0-9:.]+")) {
            return false;
        }
        try {
            java.net.InetAddress.getByName(ip);
            return true;
        } catch (java.net.UnknownHostException invalidLiteral) {
            return false;
        }
    }

    private static boolean validHttps(String value, String exactPath) {
        if (value == null || value.length() > 255) {
            return false;
        }
        try {
            URI uri = URI.create(value);
            return "https".equals(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null
                    && uri.getFragment() == null && uri.getQuery() == null
                    && (exactPath == null || exactPath.equals(uri.getRawPath()));
        } catch (IllegalArgumentException invalidUri) {
            return false;
        }
    }
}
