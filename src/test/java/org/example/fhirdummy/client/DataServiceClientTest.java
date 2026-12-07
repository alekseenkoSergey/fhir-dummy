package org.example.fhirdummy.client;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DataServiceClientTest {
    private static final String BASE_URL = "https://data-service.example";
    @Mock private RestClient.Builder builder;
    @Mock private RestClient restClient;
    @Mock private RestClient.RequestHeadersUriSpec<?> request;
    @Mock private RestClient.ResponseSpec response;
    private DataServiceClient client;

    @BeforeEach
    void setUp() {
        when(builder.baseUrl(BASE_URL)).thenReturn(builder);
        when(builder.build()).thenReturn(restClient);
        client = new DataServiceClient(builder, BASE_URL);
        doReturn(request).when(restClient).get();
        doReturn(request).when(request).uri(anyString(), any(Object[].class));
        doReturn(request).when(request).accept(MediaType.APPLICATION_JSON);
        when(request.retrieve()).thenReturn(response);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void requestsJsonFromCorrectEndpointAndReturnsBody(boolean patientRequest) {
        var body = new JsonMapper().readTree(patientRequest ? "{\"merlinNetId\":\"patient\"}" : "[]");
        when(response.body(JsonNode.class)).thenReturn(body);

        assertSame(body, fetch(patientRequest));

        verify(builder).baseUrl(BASE_URL);
        verify(builder).build();
        if (patientRequest) {
            verify(request).uri("/connectivity/threepas/{threePAsId}/customer/{clinicId}/patients/{patientId}", 42L, "clinic", "patient");
        } else {
            verify(request).uri("/connectivity/threepas/{threePAsId}/customer/{clinicId}/devices", 42L, "clinic");
        }
        verify(request).accept(MediaType.APPLICATION_JSON);
        verify(response).body(JsonNode.class);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void returnsNullForEmptyResponseBody(boolean patientRequest) {
        when(response.body(JsonNode.class)).thenReturn(null);

        assertNull(fetch(patientRequest));
    }

    @ParameterizedTest
    @CsvSource({"true,400", "false,400", "true,401", "false,403", "true,404", "false,404",
            "true,429", "false,429", "true,500", "false,503", "true,599", "false,599"})
    void preservesUpstreamStatusAndMessage(boolean patientRequest, int status) {
        String body = "{\"message\":\"Upstream service error\"}";
        var failure = httpFailure(status, body, "Error");
        when(response.body(JsonNode.class)).thenThrow(failure);

        var exception = assertThrows(ResponseStatusException.class, () -> fetch(patientRequest));

        assertEquals(status, exception.getStatusCode().value());
        assertEquals("Upstream service error", exception.getReason());
        assertSame(failure, exception.getCause());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "\n\t", "{}", "null", "[]", "{\"message\":null}",
            "{\"message\":42}", "{\"message\":{}}", "{invalid json"})
    void preservesOriginalBodyWhenMessageIsUnavailable(String body) {
        var failure = httpFailure(404, body, "Not Found");
        when(response.body(JsonNode.class)).thenThrow(failure);

        var exception = assertThrows(ResponseStatusException.class, () -> fetch(true));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        assertEquals(body == null ? "" : body, exception.getReason());
        assertSame(failure, exception.getCause());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void preservesPlainTextErrorBody(boolean patientRequest) {
        var failure = httpFailure(400, "Invalid clinic ID", "Bad Request");
        when(response.body(JsonNode.class)).thenThrow(failure);

        var exception = assertThrows(ResponseStatusException.class, () -> fetch(patientRequest));

        assertEquals(HttpStatus.BAD_REQUEST, exception.getStatusCode());
        assertEquals("Invalid clinic ID", exception.getReason());
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void translatesTransportFailureToServiceUnavailable(boolean patientRequest) {
        var failure = new ResourceAccessException("Connection failed");
        when(response.body(JsonNode.class)).thenThrow(failure);

        assertServiceUnavailable(patientRequest, failure);
    }

    private JsonNode fetch(boolean patientRequest) {
        return patientRequest ? client.getPatient(42L, "clinic", "patient") : client.getDeviceConnectivity(42L, "clinic");
    }

    private RestClientResponseException httpFailure(int status, String body, String statusText) {
        return new RestClientResponseException("Upstream failure", status, statusText, null,
                body == null ? null : body.getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8);
    }

    private void assertServiceUnavailable(boolean patientRequest, RestClientException failure) {
        var exception = assertThrows(ResponseStatusException.class, () -> fetch(patientRequest));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
        assertEquals("Data service request failed", exception.getReason());
        assertSame(failure, exception.getCause());
    }
}
