package com.java.bukae.monitoring.service;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class LokiQueryClientTest {

    @Test
    void queryScalar_shouldReturnUnavailable_whenBaseUrlIsBlank() {
        LokiQueryClient client = new LokiQueryClient(new RestTemplate(), "");

        LokiMetricSample sample = client.queryScalar("sum(count_over_time({service=\"api-server\"}[5m]))");

        assertThat(sample.available()).isFalse();
        assertThat(sample.message()).contains("base URL");
    }

    @Test
    void queryScalar_shouldParseFirstVectorSample() {
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        server.expect(requestTo("http://loki/loki/api/v1/query?query=vector%281%29"))
                .andRespond(withSuccess("""
                        {
                          "status": "success",
                          "data": {
                            "resultType": "vector",
                            "result": [
                              { "metric": {}, "value": [1778910000, "4"] }
                            ]
                          }
                        }
                        """, MediaType.APPLICATION_JSON));

        LokiQueryClient client = new LokiQueryClient(restTemplate, "http://loki/");

        LokiMetricSample sample = client.queryScalar("vector(1)");

        assertThat(sample.available()).isTrue();
        assertThat(sample.value()).isEqualTo(4.0d);
        server.verify();
    }

    @Test
    void queryScalar_shouldReturnZero_whenLokiHasNoSamples() {
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        server.expect(requestTo("http://loki/loki/api/v1/query?query=vector%280%29"))
                .andRespond(withSuccess("""
                        {
                          "status": "success",
                          "data": { "resultType": "vector", "result": [] }
                        }
                        """, MediaType.APPLICATION_JSON));

        LokiQueryClient client = new LokiQueryClient(restTemplate, "http://loki");

        LokiMetricSample sample = client.queryScalar("vector(0)");

        assertThat(sample.available()).isTrue();
        assertThat(sample.value()).isZero();
        server.verify();
    }

    @Test
    void queryScalar_shouldReturnUnavailable_whenLokiRejectsQuery() {
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        server.expect(requestTo("http://loki/loki/api/v1/query?query=bad_query"))
                .andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON).body("""
                        { "status": "error", "errorType": "bad_data", "error": "parse error" }
                        """));

        LokiQueryClient client = new LokiQueryClient(restTemplate, "http://loki");

        LokiMetricSample sample = client.queryScalar("bad_query");

        assertThat(sample.available()).isFalse();
        assertThat(sample.message()).contains("Loki query failed");
        server.verify();
    }
}
