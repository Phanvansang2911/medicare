package com.example.medicare.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
class DepositClockConfig {
    @Bean
    Clock depositClock() {
        return Clock.systemUTC();
    }
}
