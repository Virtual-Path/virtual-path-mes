package com.mes.dashboard.service;

import com.mes.dashboard.service.SimScenarioClient.SimNotFoundException;
import com.mes.dashboard.service.SimScenarioClient.SimUnavailableException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class SimScenarioClientTest {

    private MockRestServiceServer server;
    private RestTemplate restTemplate;

    @BeforeEach
    void setUp() {
        restTemplate = new RestTemplate();
        server = MockRestServiceServer.bindTo(restTemplate).build();
    }

    private SimScenarioClient client(String baseUrl) {
        return new SimScenarioClient(restTemplate, baseUrl);
    }

    @Test
    void normalizesBaseUrl() {
        assertEquals("http://sim.local:8090", client(" http://sim.local:8090/ ").getBaseUrl());
        assertEquals("http://sim.local", client("http://sim.local///").getBaseUrl());
        assertEquals(SimScenarioClient.DEFAULT_BASE_URL, client(null).getBaseUrl());
        assertEquals(SimScenarioClient.DEFAULT_BASE_URL, client("   ").getBaseUrl());
    }

    @Test
    void getScenarioFetchesAndReturnsDocument() {
        server.expect(requestTo("http://sim.local/api/v1/scenarios/scn_test"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess("{\"schemaVersion\":\"1.0\",\"scenarioId\":\"scn_test\",\"name\":\"Line A\",\"zones\":[]}",
                        MediaType.APPLICATION_JSON));

        Map<String, Object> scenario = client("http://sim.local").getScenario("scn_test");

        assertEquals("scn_test", scenario.get("scenarioId"));
        assertEquals("Line A", scenario.get("name"));
        assertTrue(scenario.containsKey("zones"));
        server.verify();
    }

    @Test
    void getScenarioUnwrapsDataAndScenarioEnvelopes() {
        server.expect(requestTo("http://sim.local/api/v1/scenarios/scn_a"))
                .andRespond(withSuccess("{\"code\":200,\"data\":{\"scenarioId\":\"scn_a\",\"name\":\"A\",\"zones\":[]}}",
                        MediaType.APPLICATION_JSON));
        assertEquals("scn_a", client("http://sim.local").getScenario("scn_a").get("scenarioId"));
        server.verify();
        server.reset();

        server.expect(requestTo("http://sim.local/api/v1/scenarios/scn_b"))
                .andRespond(withSuccess("{\"scenario\":{\"scenarioId\":\"scn_b\",\"zones\":[]}}",
                        MediaType.APPLICATION_JSON));
        assertEquals("scn_b", client("http://sim.local").getScenario("scn_b").get("scenarioId"));
        server.verify();
    }

    @Test
    void getScenarioUrlEncodesTheScenarioId() {
        server.expect(requestTo("http://sim.local/api/v1/scenarios/scn%20a%2Fb"))
                .andRespond(withSuccess("{\"scenarioId\":\"scn a/b\",\"zones\":[]}", MediaType.APPLICATION_JSON));

        Map<String, Object> scenario = client("http://sim.local").getScenario("scn a/b");

        assertEquals("scn a/b", scenario.get("scenarioId"));
        server.verify();
    }

    @Test
    void getScenarioMapsNotFoundAndServerErrors() {
        server.expect(requestTo("http://sim.local/api/v1/scenarios/missing"))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThrows(SimNotFoundException.class, () -> client("http://sim.local").getScenario("missing"));
        server.verify();
        server.reset();

        server.expect(requestTo("http://sim.local/api/v1/scenarios/broken"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));
        SimUnavailableException ex = assertThrows(SimUnavailableException.class,
                () -> client("http://sim.local").getScenario("broken"));
        assertTrue(ex.getMessage().contains("500"));
        server.verify();
    }

    @Test
    void putScenarioSendsDocumentAndReturnsUpdatedScenario() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("scenarioId", "scn_test");
        payload.put("name", "Line A");
        payload.put("zones", List.of());

        server.expect(requestTo("http://sim.local/api/v1/scenarios/scn_test"))
                .andExpect(method(HttpMethod.PUT))
                .andExpect(content().json("{\"scenarioId\":\"scn_test\",\"name\":\"Line A\",\"zones\":[]}", true))
                .andRespond(withSuccess("{\"schemaVersion\":\"1.0\",\"scenarioId\":\"scn_test\",\"name\":\"Line A (updated)\",\"zones\":[]}",
                        MediaType.APPLICATION_JSON));

        Map<String, Object> updated = client("http://sim.local").putScenario("scn_test", payload);

        assertEquals("Line A (updated)", updated.get("name"));
        assertEquals("scn_test", updated.get("scenarioId"));
        server.verify();
    }

    @Test
    void putScenarioFallsBackToSubmittedPayloadForAckOnlyResponses() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("scenarioId", "scn_test");
        payload.put("zones", List.of());

        server.expect(requestTo("http://sim.local/api/v1/scenarios/scn_test"))
                .andExpect(method(HttpMethod.PUT))
                .andRespond(withSuccess("{\"code\":200,\"message\":\"ok\"}", MediaType.APPLICATION_JSON));
        assertEquals("scn_test", client("http://sim.local").putScenario("scn_test", payload).get("scenarioId"));
        server.verify();
        server.reset();

        server.expect(requestTo("http://sim.local/api/v1/scenarios/scn_test"))
                .andExpect(method(HttpMethod.PUT))
                .andRespond(withSuccess("", MediaType.APPLICATION_JSON));
        assertEquals("scn_test", client("http://sim.local").putScenario("scn_test", payload).get("scenarioId"));
        server.verify();
    }

    @Test
    void putScenarioUnwrapsEnvelopeAndMapsErrors() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("scenarioId", "scn_test");
        server.expect(requestTo("http://sim.local/api/v1/scenarios/scn_test"))
                .andExpect(method(HttpMethod.PUT))
                .andRespond(withSuccess("{\"data\":{\"scenarioId\":\"scn_test\",\"name\":\"From envelope\",\"zones\":[]}}",
                        MediaType.APPLICATION_JSON));
        assertEquals("From envelope", client("http://sim.local").putScenario("scn_test", payload).get("name"));
        server.verify();
        server.reset();

        server.expect(requestTo("http://sim.local/api/v1/scenarios/gone"))
                .andExpect(method(HttpMethod.PUT))
                .andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThrows(SimNotFoundException.class, () -> client("http://sim.local").putScenario("gone", payload));
        server.verify();
        server.reset();

        server.expect(requestTo("http://sim.local/api/v1/scenarios/scn_test"))
                .andExpect(method(HttpMethod.PUT))
                .andRespond(withStatus(HttpStatus.UNPROCESSABLE_ENTITY));
        SimUnavailableException ex = assertThrows(SimUnavailableException.class,
                () -> client("http://sim.local").putScenario("scn_test", payload));
        assertTrue(ex.getMessage().contains("422"));
        server.verify();
    }
}
