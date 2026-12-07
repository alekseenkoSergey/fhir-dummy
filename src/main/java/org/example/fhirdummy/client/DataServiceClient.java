package org.example.fhirdummy.client;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Fetches patient records and clinic device connectivity data from the configured data service.
 * It returns the responses as JSON and translates upstream failures into HTTP errors that the FHIR API can report.
 */
@Component
public class DataServiceClient {
    private static final JsonMapper ERROR_MAPPER = new JsonMapper();
    private final RestClient client;

    public DataServiceClient(RestClient.Builder builder, @Value("${fhir.data-service.base-url}") String baseUrl) {
        client = builder.baseUrl(baseUrl).build();
    }

    public JsonNode getPatient(Long threePAsId, String clinicId, String patientId) {
        return get("/connectivity/threepas/{threePAsId}/customer/{clinicId}/patients/{patientId}", threePAsId, clinicId, patientId);
    }

    public JsonNode getDeviceConnectivity(Long threePAsId, String clinicId) {
        return get("/connectivity/threepas/{threePAsId}/customer/{clinicId}/devices", threePAsId, clinicId);
    }

    private JsonNode get(String uri, Object... uriVariables) {
        try {
            return client.get()
                    .uri(uri, uriVariables)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException exception) {
            String message = exception.getResponseBodyAsString();
            try {
                JsonNode body = ERROR_MAPPER.readTree(message);
                JsonNode errorMessage = body == null ? null : body.get("message");
                if (errorMessage != null && errorMessage.isTextual()) {
                    message = errorMessage.asText();
                }
            } catch (JacksonException ignored) {
                // Keep the original response body if it is not valid JSON.
            }
            throw new ResponseStatusException(exception.getStatusCode(), message, exception);
        } catch (RestClientException exception) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Data service request failed", exception);
        }
    }
}
