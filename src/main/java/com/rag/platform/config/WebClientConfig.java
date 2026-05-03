package com.rag.platform.config;

import io.netty.channel.ChannelOption;
import io.netty.handler.timeout.ReadTimeoutHandler;
import io.netty.handler.timeout.WriteTimeoutHandler;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.reactive.ReactorClientHttpConnector;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.netty.http.client.HttpClient;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * Per-service {@link WebClient} beans, each tuned with timeouts, auth, and large in-memory buffers
 * (HF / Groq responses can exceed the 256KB default).
 */
@Configuration
@RequiredArgsConstructor
public class WebClientConfig {

    private final AppProperties props;

    private WebClient build(String baseUrl, String apiKey, long timeoutMs) {
        reactor.netty.resources.ConnectionProvider provider = reactor.netty.resources.ConnectionProvider.builder("custom")
                .maxConnections(20)
                .maxIdleTime(Duration.ofSeconds(20))
                .maxLifeTime(Duration.ofMinutes(5))
                .pendingAcquireTimeout(Duration.ofSeconds(10))
                .evictInBackground(Duration.ofSeconds(30))
                .build();

        HttpClient httpClient = HttpClient.create(provider)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, (int) Math.min(timeoutMs, 30_000))
                .responseTimeout(Duration.ofMillis(timeoutMs))
                .keepAlive(true)
                .doOnConnected(conn -> conn
                        .addHandlerLast(new ReadTimeoutHandler(timeoutMs, TimeUnit.MILLISECONDS))
                        .addHandlerLast(new WriteTimeoutHandler(timeoutMs, TimeUnit.MILLISECONDS)));

        WebClient.Builder builder = WebClient.builder()
                .baseUrl(baseUrl)
                .clientConnector(new ReactorClientHttpConnector(httpClient))
                .codecs(c -> c.defaultCodecs().maxInMemorySize(32 * 1024 * 1024))
                .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                .defaultHeader(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE);

        if (apiKey != null && !apiKey.isBlank()) {
            builder.defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey);
        }
        return builder.build();
    }

    @Bean(name = "huggingFaceWebClient")
    public WebClient huggingFaceWebClient() {
        AppProperties.HuggingFace hf = props.getHuggingface();
        return build(hf.getBaseUrl(), hf.getApiKey(), hf.getTimeoutMs());
    }

    @Bean(name = "groqWebClient")
    public WebClient groqWebClient() {
        AppProperties.Groq g = props.getGroq();
        return build(g.getBaseUrl(), g.getApiKey(), g.getTimeoutMs());
    }
}
