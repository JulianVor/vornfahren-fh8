package de.vornfahren.gov.http;

import de.vornfahren.gov.GovGateway;
import de.vornfahren.gov.GovProperties;
import java.net.http.HttpClient;
import java.time.Duration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** Aktiviert den echten GOV-Adapter bei {@code vornfahren.gov.mode=http} (ersetzt den deaktivierten Standard). */
@Configuration
public class GovGatewayConfig {

    @Bean
    @Primary
    @ConditionalOnProperty(name = "vornfahren.gov.mode", havingValue = "http")
    GovGateway govHttpGateway(GovProperties props) {
        Duration timeout = Duration.ofSeconds(props.timeout());
        return new GovHttpGateway(client(props, timeout, timeout), client(props, timeout, timeout.multipliedBy(4)));
    }

    private static RestClient client(GovProperties props, Duration connectTimeout, Duration readTimeout) {
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(connectTimeout).build());
        factory.setReadTimeout(readTimeout);
        return RestClient.builder()
                .baseUrl(props.baseUrl())
                .requestFactory(factory)
                .defaultHeader("User-Agent", "Vornfahren/0.1 (lokale Ahnenforschung)")
                .defaultHeader("Accept", MediaType.APPLICATION_JSON_VALUE)
                .build();
    }
}
