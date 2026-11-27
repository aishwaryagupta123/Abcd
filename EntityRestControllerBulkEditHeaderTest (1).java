package com.db.rds.platform.xrds.user.bff.controllers;

// TODO: add imports for the controller, EntityService, BulkEditResponse, BulkEditResult

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Plain unit test: no Spring context, no @MockBean/@MockitoBean.
 * Request: POST /prds/productmapping/bulk-edit with header X-User-Name.
 */
class EntityRestControllerBulkEditHeaderTest {

    private static final String URL = "/prds/productmapping/bulk-edit";
    private static final String HEADER = "X-User-Name";

    private static final String BODY =
            "{\"ids\":[\"90001\",\"90002\"],"
          + "\"changes\":{\"dataOwner\":{\"delegateDataOwner\":{\"emailAddress\":\"abcd@db.com\"}}}}";

    private static final String WORKCASE_MSG =
            "Workcase is already open for entity and workcase ID: 4d650f32-8138-4701-99f6-0a3fbfc5748e";

    private EntityService<?> service;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        service = mock(EntityService.class);
        // TODO: build your controller with the mocked service, e.g.
        // EntityRestController controller = new EntityRestController(service);
        Object controller = null;
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                // TODO: if you have a @ControllerAdvice, add: .setControllerAdvice(new YourAdvice())
                .build();
    }

    @Test
    void partialSuccess_returns200_withResults() throws Exception {
        when(service.bulkEdit(any(), any(), any(), anyString())).thenReturn(BulkEditResponse.of(List.of(
                BulkEditResult.failed("90001", WORKCASE_MSG),
                BulkEditResult.submitted("90002"))));

        mockMvc.perform(post(URL).header(HEADER, "user1")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requested").value(2))
                .andExpect(jsonPath("$.submitted").value(1))
                .andExpect(jsonPath("$.failed").value(1))
                .andExpect(jsonPath("$.results[0].id").value("90001"))
                .andExpect(jsonPath("$.results[0].outcome").value("FAILED"))
                .andExpect(jsonPath("$.results[0].message").value(WORKCASE_MSG))
                .andExpect(jsonPath("$.results[1].id").value("90002"))
                .andExpect(jsonPath("$.results[1].outcome").value("SUBMITTED"));
    }

    @Test
    void userHeader_isPassedToService() throws Exception {
        when(service.bulkEdit(any(), any(), any(), anyString())).thenReturn(
                BulkEditResponse.of(List.of(BulkEditResult.submitted("90001"))));

        mockMvc.perform(post(URL).header(HEADER, "user1")
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk());

        verify(service).bulkEdit(any(), eq(List.of("90001", "90002")), any(), eq("user1"));
    }

    @Test
    void missingUserHeader_returns400_serviceNotCalled() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void malformedJson_returns400() throws Exception {
        mockMvc.perform(post(URL).header(HEADER, "user1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ids\": ["))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(service);
    }

    @Test
    void missingBody_returns400() throws Exception {
        mockMvc.perform(post(URL).header(HEADER, "user1").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());
    }

    @Test
    void wrongContentType_returns415() throws Exception {
        mockMvc.perform(post(URL).header(HEADER, "user1")
                        .contentType(MediaType.TEXT_PLAIN).content(BODY))
                .andExpect(status().isUnsupportedMediaType());
    }

    // Needs your @ControllerAdvice registered in setUp (setControllerAdvice).
    @Test
    void serviceIllegalArgument_returns400() throws Exception {
        when(service.bulkEdit(any(), any(), any(), anyString()))
                .thenThrow(new IllegalArgumentException("At least one id is required."));

        mockMvc.perform(post(URL).header(HEADER, "user1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ids\":[],\"changes\":{\"dataOwner\":{}}}"))
                .andExpect(status().isBadRequest());
    }
}
