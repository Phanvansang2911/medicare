package com.example.medicare;

import com.example.medicare.integration.IsolatedMySqlTest;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = "spring.jpa.hibernate.ddl-auto=create-drop")
@ActiveProfiles("test")
class MedicareApplicationTests extends IsolatedMySqlTest {

	@Test
	void contextLoads() {
	}

}
