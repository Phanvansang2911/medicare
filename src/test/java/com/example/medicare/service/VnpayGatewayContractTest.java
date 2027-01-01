package com.example.medicare.service;

import com.example.medicare.config.VnpaySandboxProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static com.example.medicare.service.VnpaySignedFixtures.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class VnpayGatewayContractTest {
    private static final Instant NOW = Instant.parse("2031-05-06T02:01:00.987654Z");
    private static final String REFERENCE = "REF123";
    private final ObjectMapper mapper = new ObjectMapper();
    private VnpaySandboxProperties config;
    private MockRestServiceServer server;
    private VnpaySandboxGateway gateway;

    @BeforeEach
    void setUp() {
        config = new VnpaySandboxProperties();
        config.setMerchantCode(MERCHANT);
        config.setHashSecret(TEST_KEY);
        config.setApiIp("127.0.0.1");
        config.setReturnUrl("https://fixture.example/return");
        config.setIpnUrl("https://fixture.example/api/payments/vnpay/ipn");
        RestClient.Builder client = RestClient.builder();
        server = MockRestServiceServer.bindTo(client).build();
        gateway = new VnpaySandboxGateway(config, client.build(), mapper, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void payCanonicalizationMatchesIndependentGoldenMac() {
        String data = VnpayProtocol.canonicalPay(Map.of("vnp_ReturnUrl", "https://fixture.example/return",
                "vnp_OrderInfo", "A B+", "vnp_Amount", "5000000", "vnp_SecureHash", "ignored", "vnp_BankCode", ""));
        assertEquals("vnp_Amount=5000000&vnp_OrderInfo=A+B%2B&vnp_ReturnUrl=https%3A%2F%2Ffixture.example%2Freturn", data);
        assertEquals("7699b8769798dedd4205462b170e5910e149b4f96bbbc3c5fd90431be766399c77d"
                + "abb3f6b11490298efe37018a414eddc6a076bca3a713ad58ae105dc09371d", VnpayProtocol.sign(TEST_KEY, data));
    }

    @Test
    void checkoutUsesSandboxAndVietnamTimeAndRejectsAlternateEndpoint() {
        var order = new VnpaySandboxGateway.PaymentOrder(MERCHANT, REFERENCE, 50000, "127.0.0.1", NOW, NOW.plusSeconds(900));
        String url = gateway.checkout(order);
        assertTrue(url.startsWith(VnpaySandboxProperties.SANDBOX_PAYMENT + "?"));
        var fields = VnpayProtocol.parsePayQuery(java.net.URI.create(url).getRawQuery());
        assertEquals("20310506090100", fields.get("vnp_CreateDate"));
        assertEquals("20310506091600", fields.get("vnp_ExpireDate"));
        assertEquals("5000000", fields.get("vnp_Amount"));
        assertEquals(mac(url.substring(url.indexOf('?') + 1, url.indexOf("&vnp_SecureHash="))), fields.get("vnp_SecureHash"));
        config.setPaymentUrl(VnpaySandboxProperties.SANDBOX_MERCHANT_PAYMENT);
        assertTrue(gateway.checkout(order).startsWith(VnpaySandboxProperties.SANDBOX_MERCHANT_PAYMENT + "?"));
        for (String endpoint : java.util.List.of(
                "https://sandbox.vnpaytest.vn.example.test/paymentv2/vpcpay.html",
                "https://other.sandbox.vnpaytest.vn/paymentv2/vpcpay.html",
                "http://sandbox.vnpaytest.vn/paymentv2/vpcpay.html",
                "https://sandbox.vnpaytest.vn:443/paymentv2/vpcpay.html",
                "https://sandbox.vnpaytest.vn:444/paymentv2/vpcpay.html",
                "https://sandbox.vnpaytest.vn/redirect?next=https://unrelated.test",
                "https://sandbox.vnpaytest.vn@unrelated.test/paymentv2/vpcpay.html",
                "https://pay.vnpay.vn/paymentv2/vpcpay.html")) {
            config.setPaymentUrl(endpoint);
            assertThrows(VnpaySandboxGateway.GatewayException.class, () -> gateway.checkout(order), endpoint);
        }
        config.setPaymentUrl(VnpaySandboxProperties.SANDBOX_PAYMENT);
        config.setReturnUrl(config.getIpnUrl());
        assertThrows(VnpaySandboxGateway.GatewayException.class, () -> gateway.checkout(order));
        assertFalse(config.isReconciliationEnabled());
        assertFalse(config.isRefundWorkerEnabled());
    }

    @Test
    void queryUsesDocumentedRequestOrderAndDoesNotConfuseApiSuccessWithPayment() {
        server.expect(requestTo(VnpaySandboxProperties.SANDBOX_TRANSACTION)).andExpect(method(HttpMethod.POST))
                .andExpect(request -> {
                    JsonNode json = mapper.readTree(((MockClientHttpRequest) request).getBodyAsString());
                    String canonical = json.get("vnp_RequestId").asText() + "|2.1.0|querydr|" + MERCHANT
                            + "|REF123|20310506090100|20310506090100|127.0.0.1|Tra cuu REF123";
                    assertEquals("31001", json.get("vnp_TransactionNo").asText());
                    assertEquals(mac(canonical), json.get("vnp_SecureHash").asText());
                }).andRespond(withSuccess(apiResponse("querydr", REFERENCE, "31001", 50000, "00", "02", "01"),
                        MediaType.APPLICATION_JSON));
        var result = gateway.query(MERCHANT, REFERENCE, NOW, "31001");
        assertEquals("00", result.code());
        assertFalse(result.paymentSucceeded());
        server.verify();
    }

    @Test
    void refundCanonicalizesOriginalPaymentDateAndDoesNotTreatBankSubmissionAsFinal() {
        server.expect(requestTo(VnpaySandboxProperties.SANDBOX_TRANSACTION)).andExpect(method(HttpMethod.POST))
                .andExpect(request -> {
                    JsonNode json = mapper.readTree(((MockClientHttpRequest) request).getBodyAsString());
                    assertEquals(mac("REQUEST1|2.1.0|refund|" + MERCHANT
                            + "|02|REF123|5000000|31001|20310506090100|MediCare|20310506090300|127.0.0.1|Hoan coc REQUEST1"),
                            json.get("vnp_SecureHash").asText());
                }).andRespond(withSuccess(apiResponse("refund", REFERENCE, "41001", 50000, "00", "06", "02"),
                        MediaType.APPLICATION_JSON));
        var result = gateway.refund(new VnpaySandboxGateway.RefundOrder(MERCHANT, REFERENCE, "31001",
                50000, NOW, "REQUEST1", NOW.plusSeconds(120)));
        assertFalse(result.refundSucceeded());
        server.verify();
    }

    @Test
    void responseRejectsDuplicateFieldsBadSignatureAndUnrelatedReferences() {
        String signed = apiResponse("querydr", REFERENCE, "31001", 50000, "00", "00", "01");
        server.expect(requestTo(VnpaySandboxProperties.SANDBOX_TRANSACTION))
                .andRespond(withSuccess(signed.replaceFirst("\\{", "{\"vnp_ResponseCode\":\"00\","), MediaType.APPLICATION_JSON));
        server.expect(requestTo(VnpaySandboxProperties.SANDBOX_TRANSACTION))
                .andRespond(withSuccess(signed.replace("5000000", "4999900"), MediaType.APPLICATION_JSON));
        server.expect(requestTo(VnpaySandboxProperties.SANDBOX_TRANSACTION))
                .andRespond(withSuccess(apiResponse("querydr", "OTHER", "31001", 50000, "00", "00", "01"),
                        MediaType.APPLICATION_JSON));
        for (int i = 0; i < 3; i++) {
            assertThrows(VnpaySandboxGateway.GatewayException.class, () -> gateway.query(MERCHANT, REFERENCE, NOW, null));
        }
        server.verify();
    }
}
