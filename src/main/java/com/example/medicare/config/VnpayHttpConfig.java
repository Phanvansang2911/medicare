package com.example.medicare.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;

@Configuration(proxyBeanMethods = false)
class VnpayHttpConfig {
    @Bean
    RestClient vnpayRestClient(VnpaySandboxProperties config) {
        Duration connect = positive(config.getConnectTimeout(), Duration.ofSeconds(3));
        Duration read = positive(config.getReadTimeout(), Duration.ofSeconds(7));
        HttpClient http = HttpClient.newBuilder().connectTimeout(connect)
                .followRedirects(HttpClient.Redirect.NEVER).build();
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory(http);
        requests.setReadTimeout(read);
        return RestClient.builder().requestFactory(requests).build();
    }

    private static Duration positive(Duration value, Duration fallback) {
        return value != null && !value.isZero() && !value.isNegative() ? value : fallback;
    }
}
