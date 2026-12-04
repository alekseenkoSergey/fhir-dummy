package org.example.fhirdummy.client;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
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
    @ValueSource(booleans = {true, false})
    void translatesUpstreamNotFoundWithSubjectSpecificReason(boolean patientRequest) {
        var failure = httpFailure(404);
        when(response.body(JsonNode.class)).thenThrow(failure);

        var exception = assertThrows(ResponseStatusException.class, () -> fetch(patientRequest));

        assertEquals(HttpStatus.NOT_FOUND, exception.getStatusCode());
        assertEquals((patientRequest ? "Patient" : "Device connectivity data")
                + " not found in the data service", exception.getReason());
        assertSame(failure, exception.getCause());
    }

    @ParameterizedTest
    @CsvSource({"true,400", "false,400", "true,500", "false,503"})
    void translatesOtherHttpFailuresToBadGateway(boolean patientRequest, int status) {
        var failure = httpFailure(status);
        when(response.body(JsonNode.class)).thenThrow(failure);

        assertBadGateway(patientRequest, failure);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void translatesTransportFailureToBadGateway(boolean patientRequest) {
        var failure = new RestClientException("Connection failed");
        when(response.body(JsonNode.class)).thenThrow(failure);

        assertBadGateway(patientRequest, failure);
    }

    private JsonNode fetch(boolean patientRequest) {
        return patientRequest ? client.getPatient(42L, "clinic", "patient") : client.getDeviceConnectivity(42L, "clinic");
    }

    private RestClientResponseException httpFailure(int status) {
        return new RestClientResponseException("Upstream failure", status, "Error", null, null, null);
    }

    private void assertBadGateway(boolean patientRequest, RestClientException failure) {
        var exception = assertThrows(ResponseStatusException.class, () -> fetch(patientRequest));
        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
        assertEquals("Data service request failed", exception.getReason());
        assertSame(failure, exception.getCause());
    }
}
