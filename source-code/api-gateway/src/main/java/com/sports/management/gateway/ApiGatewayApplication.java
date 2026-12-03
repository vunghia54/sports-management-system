package com.sports.management.gateway;

import com.sports.management.gateway.config.RequestIdFilter;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.TimeZone;

@SpringBootApplication
public class ApiGatewayApplication {

    @Value("${services.http.connect-timeout-ms:2000}")
    private long connectTimeoutMs;

    @Value("${services.http.read-timeout-ms:10000}")
    private long readTimeoutMs;

    public static void main(String[] args) {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        SpringApplication.run(ApiGatewayApplication.class, args);
    }

    @Bean
    @Primary
    public RestClient.Builder defaultRestClientBuilder() {
        return createGatewayRestClientBuilder();
    }

    @Bean
    @LoadBalanced
    public RestClient.Builder loadBalancedRestClientBuilder() {
        return createGatewayRestClientBuilder();
    }

    /**
     * TH9-TH10: Dung JdkClientHttpRequestFactory voi timeout ro rang va KHONG tu dong retry 503
     * (khac phuc tinh trang Apache HttpClient 5 tu dong sleep 1s + retry 503 pha vo fail-fast cua Circuit Breaker).
     */
    private RestClient.Builder createGatewayRestClientBuilder() {
        long connectMs = connectTimeoutMs > 0 ? connectTimeoutMs : 2000L;
        long readMs = readTimeoutMs > 0 ? readTimeoutMs : 10000L;
        HttpClient httpClient = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofMillis(connectMs))
                .build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(Duration.ofMillis(readMs));
        return RestClient.builder()
                .requestFactory(requestFactory)
                .requestInterceptor((request, body, execution) -> {
                    String requestId = MDC.get(RequestIdFilter.MDC_KEY);
                    if (requestId != null) {
                        if (request.getHeaders().getFirst(RequestIdFilter.HEADER) == null) {
                            request.getHeaders().set(RequestIdFilter.HEADER, requestId);
                        }
                        if (request.getHeaders().getFirst(RequestIdFilter.CORRELATION_HEADER) == null) {
                            request.getHeaders().set(RequestIdFilter.CORRELATION_HEADER, requestId);
                        }
                    }
                    return execution.execute(request, body);
                });
    }
}


