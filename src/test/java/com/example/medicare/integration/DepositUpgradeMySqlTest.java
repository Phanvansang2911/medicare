package com.example.medicare.integration;

import com.example.medicare.entity.DepositPayment;
import com.example.medicare.repository.DepositPaymentRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = "spring.jpa.hibernate.ddl-auto=validate")
@ActiveProfiles("test")
class DepositUpgradeMySqlTest {
    @Autowired DepositPaymentRepository deposits;
    @Autowired JdbcTemplate jdbc;

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) throws SQLException {
        IsolatedMySqlTest.configure(registry, "upgrade");
    }

    @Test
    void upgradedPayosFixtureRetainsReferencesAndLegacyReservation() {
        DepositPayment legacy = deposits.findByOrderCode(717171L).orElseThrow();
        assertEquals("PAYOS", legacy.getProvider());
        assertEquals("fixture-link", legacy.getPaymentLinkId());
        assertEquals("fixture-reference", legacy.getTransactionReference());
        assertEquals(50000L, legacy.getAmount());
        assertEquals(0L, legacy.getVersion());
        assertNull(legacy.getPolicySnapshot());
        assertEquals(9001L, jdbc.queryForObject(
                "SELECT active_slot_id FROM appointments WHERE id=9001", Long.class));
        assertEquals(0L, jdbc.queryForObject("SELECT COUNT(*) FROM deposit_payment_attempts", Long.class));
    }
}
