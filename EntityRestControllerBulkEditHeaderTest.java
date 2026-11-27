package com.db.rds.platform.xrds.user.bff.controllers;

// TODO: add imports for the controller, service, BulkEditResponse, BulkEditResult, DomainInfo, etc.

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Mirrors the Bruno request:
 *   POST /prds/productmapping/bulk-edit   (context path /prds-service is not part of MockMvc paths)
 *   Header: X-User-Name
 *   Body:   {"ids":["90001","90002"],"changes":{"dataOwner":{"delegateDataOwner":{"emailAddress":"abcd@db.com"}}}}
 *
 * Assumptions (adjust to your controller):
 *  - Controller calls service.bulkEdit(domainInfo, ids, changes, userId) with userId from the X-User-Name header.
 *  - Response JSON: requested, submitted, failed, results[{id, outcome, message}].
 *  - IllegalArgumentException is mapped to HTTP 400 by a @ControllerAdvice (or the controller).
 *  - BulkEditResponse.of(List<BulkEditResult>) and BulkEditResult.submitted/failed factories exist.
 */
@WebMvcTest(/* TODO: EntityRestController subclass for productmapping */)
@AutoConfigureMockMvc(addFilters = false)
class EntityRestControllerBulkEditHeaderTest {

    private static final String URL = "/prds/productmapping/bulk-edit";
    private static final String HEADER = "X-User-Name";
    private static final String USER = "user1";

    private static final String VALID_BODY = """
            {
              "ids": ["90001", "90002"],
              "changes": {
                "dataOwner": {
                  "delegateDataOwner": { "emailAddress": "abcd@db.com" }
                }
              }
            }
            """;

    private static final String WORKCASE_MSG =
            "Workcase is already open for entity and workcase ID: 4d650f32-8138-4701-99f6-0a3fbfc5748e";

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private EntityService<?> entityService; // TODO: use the concrete service type the controller injects

    // ---------------------------------------------------------------
    // Happy path / response shape
    // ---------------------------------------------------------------

    @Test
    void bulkEdit_partialSuccess_returns200WithPerIdOutcome() throws Exception {
        when(entityService.bulkEdit(any(), any(), any(), anyString())).thenReturn(
                BulkEditResponse.of(List.of(
                        BulkEditResult.failed("90001", WORKCASE_MSG),
                        BulkEditResult.submitted("90002"))));

        mockMvc.perform(post(URL)
                        .header(HEADER, USER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requested").value(2))
                .andExpect(jsonPath("$.submitted").value(1))
                .andExpect(jsonPath("$.failed").value(1))
                .andExpect(jsonPath("$.results.length()").value(2))
                .andExpect(jsonPath("$.results[0].id").value("90001"))
                .andExpect(jsonPath("$.results[0].outcome").value("FAILED"))
                .andExpect(jsonPath("$.results[0].message").value(WORKCASE_MSG))
                .andExpect(jsonPath("$.results[1].id").value("90002"))
                .andExpect(jsonPath("$.results[1].outcome").value("SUBMITTED"))
                .andExpect(jsonPath("$.results[1].message").value("Submitted for approval"));
    }

    @Test
    void bulkEdit_allSubmitted_returns200() throws Exception {
        when(entityService.bulkEdit(any(), any(), any(), anyString())).thenReturn(
                BulkEditResponse.of(List.of(
                        BulkEditResult.submitted("90001"),
                        BulkEditResult.submitted("90002"))));

        mockMvc.perform(post(URL).header(HEADER, USER)
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.submitted").value(2))
                .andExpect(jsonPath("$.failed").value(0));
    }

    @Test
    void bulkEdit_allFailed_stillReturns200_notAnHttpError() throws Exception {
        when(entityService.bulkEdit(any(), any(), any(), anyString())).thenReturn(
                BulkEditResponse.of(List.of(
                        BulkEditResult.failed("90001", WORKCASE_MSG),
                        BulkEditResult.failed("90002", "Record not found"))));

        mockMvc.perform(post(URL).header(HEADER, USER)
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.submitted").value(0))
                .andExpect(jsonPath("$.failed").value(2));
    }

    // ---------------------------------------------------------------
    // Header (X-User-Name) and body mapping passed to the service
    // ---------------------------------------------------------------

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void bulkEdit_headerAndBodyAreMappedToServiceArguments() throws Exception {
        when(entityService.bulkEdit(any(), any(), any(), anyString()))
                .thenReturn(BulkEditResponse.of(List.of(BulkEditResult.submitted("90001"))));

        mockMvc.perform(post(URL).header(HEADER, USER)
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isOk());

        ArgumentCaptor<List<String>> ids = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor delta = ArgumentCaptor.forClass(Object.class);
        ArgumentCaptor<String> user = ArgumentCaptor.forClass(String.class);
        verify(entityService).bulkEdit(any(), ids.capture(), (Entity) delta.capture(), user.capture());

        assertEquals(List.of("90001", "90002"), ids.getValue());
        assertEquals(USER, user.getValue());
        assertNotNull(delta.getValue());
        // TODO: adjust getters to your model, e.g.
        // assertEquals("abcd@db.com",
        //     ((ProductMapping) delta.getValue()).getDataOwner().getDelegateDataOwner().getEmailAddress());
    }

    @Test
    void bulkEdit_headerNameIsCaseInsensitive() throws Exception {
        when(entityService.bulkEdit(any(), any(), any(), anyString()))
                .thenReturn(BulkEditResponse.of(List.of(BulkEditResult.submitted("90001"))));

        mockMvc.perform(post(URL).header("x-user-name", USER)
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isOk());

        verify(entityService).bulkEdit(any(), any(), any(), eq(USER));
    }

    @Test
    void bulkEdit_headerValueIsPassedThroughUnchanged_serviceDoesTheTrim() throws Exception {
        when(entityService.bulkEdit(any(), any(), any(), anyString()))
                .thenReturn(BulkEditResponse.of(List.of(BulkEditResult.submitted("90001"))));

        mockMvc.perform(post(URL).header(HEADER, "  user1  ")
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isOk());

        // Spring/Tomcat may or may not strip header whitespace; the service trims either way.
        ArgumentCaptor<String> user = ArgumentCaptor.forClass(String.class);
        verify(entityService).bulkEdit(any(), any(), any(), user.capture());
        assertEquals("user1", user.getValue().trim());
    }

    // ---------------------------------------------------------------
    // Header validation
    // ---------------------------------------------------------------

    @Test
    void bulkEdit_missingUserHeader_returns400_serviceNotCalled() throws Exception {
        mockMvc.perform(post(URL)
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(entityService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "   "})
    void bulkEdit_blankUserHeader_returns400(String blank) throws Exception {
        // The real service rejects blank users with IllegalArgumentException (400 via advice).
        // If the controller validates the header itself, also add verifyNoInteractions(entityService).
        when(entityService.bulkEdit(any(), any(), any(), eq(blank)))
                .thenThrow(new IllegalArgumentException("User id is required."));

        mockMvc.perform(post(URL).header(HEADER, blank)
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().isBadRequest());
    }

    // ---------------------------------------------------------------
    // Request body validation
    // ---------------------------------------------------------------

    @Test
    void bulkEdit_missingBody_returns400() throws Exception {
        mockMvc.perform(post(URL).header(HEADER, USER)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(entityService);
    }

    @Test
    void bulkEdit_malformedJson_returns400() throws Exception {
        mockMvc.perform(post(URL).header(HEADER, USER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\": [\"90001\", "))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(entityService);
    }

    @Test
    void bulkEdit_idsOfWrongType_returns400() throws Exception {
        mockMvc.perform(post(URL).header(HEADER, USER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\": \"90001\", \"changes\": {}}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void bulkEdit_missingIds_returns400() throws Exception {
        when(entityService.bulkEdit(any(), any(), any(), anyString()))
                .thenThrow(new IllegalArgumentException("At least one id is required."));

        mockMvc.perform(post(URL).header(HEADER, USER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"changes\":{\"dataOwner\":{\"delegateDataOwner\":{\"emailAddress\":\"abcd@db.com\"}}}}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void bulkEdit_emptyIds_returns400() throws Exception {
        when(entityService.bulkEdit(any(), any(), any(), anyString()))
                .thenThrow(new IllegalArgumentException("At least one id is required."));

        mockMvc.perform(post(URL).header(HEADER, USER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\":[],\"changes\":{\"dataOwner\":{}}}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void bulkEdit_missingChanges_returns400() throws Exception {
        when(entityService.bulkEdit(any(), any(), any(), anyString()))
                .thenThrow(new IllegalArgumentException("At least one change is required"));

        mockMvc.perform(post(URL).header(HEADER, USER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\":[\"90001\"]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void bulkEdit_nullElementInIds_notRejectedByController_serviceReportsPerId() throws Exception {
        when(entityService.bulkEdit(any(), any(), any(), anyString())).thenReturn(
                BulkEditResponse.of(List.of(
                        BulkEditResult.submitted("90001"),
                        BulkEditResult.failed(null, "Unable to submit record for approval"))));

        mockMvc.perform(post(URL).header(HEADER, USER)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\":[\"90001\",null],\"changes\":{\"dataOwner\":{}}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.failed").value(1));
    }

    // ---------------------------------------------------------------
    // HTTP-level checks
    // ---------------------------------------------------------------

    @Test
    void bulkEdit_wrongContentType_returns415() throws Exception {
        mockMvc.perform(post(URL).header(HEADER, USER)
                        .contentType(MediaType.TEXT_PLAIN).content(VALID_BODY))
                .andExpect(status().isUnsupportedMediaType());

        verifyNoInteractions(entityService);
    }

    @Test
    void bulkEdit_getMethodNotAllowed_returns405() throws Exception {
        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(URL)
                        .header(HEADER, USER))
                .andExpect(status().isMethodNotAllowed());
    }

    // ---------------------------------------------------------------
    // Error mapping
    // ---------------------------------------------------------------

    @Test
    void bulkEdit_unexpectedServiceException_returns5xx_notSwallowed() throws Exception {
        when(entityService.bulkEdit(any(), any(), any(), anyString()))
                .thenThrow(new RuntimeException("boom"));

        mockMvc.perform(post(URL).header(HEADER, USER)
                        .contentType(MediaType.APPLICATION_JSON).content(VALID_BODY))
                .andExpect(status().is5xxServerError());
    }
}
