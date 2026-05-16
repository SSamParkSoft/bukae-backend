package com.java.bukae.monitoring.service;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withBadRequest;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class PrometheusQueryClientTest {

    @Test
    void queryDouble_shouldReturnUnavailable_whenBaseUrlIsBlank() {
        PrometheusQueryClient client = new PrometheusQueryClient(new RestTemplate(), " ");

        PrometheusMetricSample sample = client.queryDouble("up");

        assertThat(sample.isAvailable()).isFalse();
        assertThat(sample.issue()).contains("base URL");
    }

    @Test
    void queryDouble_shouldParseFirstVectorSample() {
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        server.expect(requestTo("http://prometheus/api/v1/query?query=up"))
                .andRespond(withSuccess("""
                        {
                          "status": "success",
                          "data": {
                            "resultType": "vector",
                            "result": [
                              { "metric": {}, "value": [1778910000, "2.5"] }
                            ]
                          }
                        }
                        """, MediaType.APPLICATION_JSON));

        PrometheusQueryClient client = new PrometheusQueryClient(restTemplate, "http://prometheus/");

        PrometheusMetricSample sample = client.queryDouble("up");

        assertThat(sample.isAvailable()).isTrue();
        assertThat(sample.value()).isEqualTo(2.5d);
        server.verify();
    }

    @Test
    void queryDouble_shouldReturnUnavailable_whenVectorHasNoSamples() {
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        server.expect(requestTo("http://prometheus/api/v1/query?query=up"))
                .andRespond(withSuccess("""
                        {
                          "status": "success",
                          "data": { "resultType": "vector", "result": [] }
                        }
                        """, MediaType.APPLICATION_JSON));

        PrometheusQueryClient client = new PrometheusQueryClient(restTemplate, "http://prometheus");

        PrometheusMetricSample sample = client.queryDouble("up");

        assertThat(sample.isAvailable()).isFalse();
        assertThat(sample.issue()).contains("no sample data");
        server.verify();
    }

    @Test
    void queryDouble_shouldReturnUnavailable_whenPrometheusRejectsQuery() {
        RestTemplate restTemplate = new RestTemplate();
        MockRestServiceServer server = MockRestServiceServer.bindTo(restTemplate).build();
        server.expect(requestTo("http://prometheus/api/v1/query?query=bad_query"))
                .andRespond(withBadRequest().contentType(MediaType.APPLICATION_JSON).body("""
                        { "status": "error", "errorType": "bad_data", "error": "invalid query" }
                        """));

        PrometheusQueryClient client = new PrometheusQueryClient(restTemplate, "http://prometheus");

        PrometheusMetricSample sample = client.queryDouble("bad_query");

        assertThat(sample.isAvailable()).isFalse();
        assertThat(sample.issue()).contains("Prometheus query failed");
        server.verify();
    }
}
