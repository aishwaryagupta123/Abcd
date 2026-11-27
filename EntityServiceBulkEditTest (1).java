package com.db.rds.platform.xrds.user.bff.services;

// TODO: add imports for Entity, ModelClass, DomainInfo, Identifier,
// BulkEditResult, BulkEditResponse, OrchestratorStepError

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class EntityServiceBulkEditTest {

    abstract static class MergeableEntity extends Entity implements ModelClass<MergeableEntity> {}

    private static final String DOMAIN = "productmapping";
    private static final String USER = "user1";
    private static final String WORKCASE_MSG =
            "Workcase is already open for entity and workcase ID: 4d650f32-8138-4701-99f6-0a3fbfc5748e";

    private EntityService<MergeableEntity> service;
    private DomainInfo<MergeableEntity> domainInfo;
    private MergeableEntity delta;

    @SuppressWarnings("unchecked")
    @BeforeEach
    void setUp() {
        service = mock(EntityService.class, CALLS_REAL_METHODS);
        domainInfo = mock(DomainInfo.class);
        when(domainInfo.getDomain()).thenReturn(DOMAIN);
        delta = mock(MergeableEntity.class);
    }

    /** Entity exists and save succeeds. */
    private MergeableEntity found(String id) {
        MergeableEntity entity = mock(MergeableEntity.class);
        doReturn(entity).when(service).getEntity(new Identifier(DOMAIN, id));
        doReturn(null).when(service).processEntityForSave(any(), any());
        return entity;
    }

    // If your BulkEditResponse accessor is not results(), change it here only.
    private List<BulkEditResult> resultsOf(BulkEditResponse response) {
        return response.results();
    }

    // ---------- request validation ----------

    @Test
    void nullDelta_throws() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.bulkEdit(domainInfo, List.of("90001"), null, USER));
        assertEquals("At least one change is required", ex.getMessage());
    }

    @Test
    void nullIds_throws() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.bulkEdit(domainInfo, null, delta, USER));
        assertEquals("At least one id is required.", ex.getMessage());
    }

    @Test
    void emptyIds_throws() {
        assertThrows(IllegalArgumentException.class,
                () -> service.bulkEdit(domainInfo, List.of(), delta, USER));
    }

    @Test
    void nullDeltaAndNullIds_deltaCheckedFirst() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.bulkEdit(domainInfo, null, null, USER));
        assertEquals("At least one change is required", ex.getMessage());
    }

    // These 3 need the null/blank checks from the suggested code update.
    @Test
    void nullUser_throws() {
        assertThrows(IllegalArgumentException.class,
                () -> service.bulkEdit(domainInfo, List.of("90001"), delta, null));
    }

    @Test
    void blankUser_throws() {
        assertThrows(IllegalArgumentException.class,
                () -> service.bulkEdit(domainInfo, List.of("90001"), delta, "   "));
    }

    @Test
    void nullDomainInfo_throws() {
        assertThrows(IllegalArgumentException.class,
                () -> service.bulkEdit(null, List.of("90001"), delta, USER));
    }

    // ---------- success ----------

    @Test
    void singleId_submitted() {
        MergeableEntity entity = found("90001");

        BulkEditResponse response = service.bulkEdit(domainInfo, List.of("90001"), delta, USER);

        assertEquals(1, response.submitted());
        assertEquals(0, response.failed());
        assertEquals(List.of(BulkEditResult.submitted("90001")), resultsOf(response));
        verify(entity).merge(delta);
        verify(service).processEntityForSave(entity, USER);
    }

    @Test
    void multipleIds_allSubmitted_orderKept() {
        found("90001");
        found("90002");

        BulkEditResponse response = service.bulkEdit(domainInfo, List.of("90001", "90002"), delta, USER);

        assertEquals(2, response.submitted());
        assertEquals(List.of(BulkEditResult.submitted("90001"), BulkEditResult.submitted("90002")),
                resultsOf(response));
    }

    @Test
    void userIsTrimmedBeforeSave() {
        MergeableEntity entity = found("90001");

        service.bulkEdit(domainInfo, List.of("90001"), delta, "  user1  ");

        verify(service).processEntityForSave(entity, "user1");
    }

    // ---------- per-id failures ----------

    @Test
    void entityNotFound_failed() {
        doReturn(null).when(service).getEntity(new Identifier(DOMAIN, "90001"));

        BulkEditResponse response = service.bulkEdit(domainInfo, List.of("90001"), delta, USER);

        assertEquals(List.of(BulkEditResult.failed("90001", "Record not found")), resultsOf(response));
        verify(service, never()).processEntityForSave(any(), any());
    }

    @Test
    void entityNotMergeable_failed_notSaved() {
        Entity plain = mock(Entity.class);
        doReturn(plain).when(service).getEntity(new Identifier(DOMAIN, "90001"));

        BulkEditResponse response = service.bulkEdit(domainInfo, List.of("90001"), delta, USER);

        assertEquals(List.of(BulkEditResult.failed("90001", "Entity does not support merge operation")),
                resultsOf(response));
        verify(service, never()).processEntityForSave(any(), any());
    }

    @Test
    void orchestratorError_messageReturned() {
        found("90001");
        doThrow(new OrchestratorStepError(WORKCASE_MSG)).when(service).processEntityForSave(any(), any());

        BulkEditResponse response = service.bulkEdit(domainInfo, List.of("90001"), delta, USER);

        assertEquals(List.of(BulkEditResult.failed("90001", WORKCASE_MSG)), resultsOf(response));
    }

    @Test
    void unexpectedError_inSave_genericMessage() {
        found("90001");
        doThrow(new RuntimeException("secret internal detail")).when(service).processEntityForSave(any(), any());

        BulkEditResponse response = service.bulkEdit(domainInfo, List.of("90001"), delta, USER);

        assertEquals(List.of(BulkEditResult.failed("90001", "Unable to submit record for approval")),
                resultsOf(response));
    }

    @Test
    void unexpectedError_inGetEntity_genericMessage() {
        doThrow(new RuntimeException("db down")).when(service).getEntity(new Identifier(DOMAIN, "90001"));

        BulkEditResponse response = service.bulkEdit(domainInfo, List.of("90001"), delta, USER);

        assertEquals(List.of(BulkEditResult.failed("90001", "Unable to submit record for approval")),
                resultsOf(response));
    }

    @Test
    void unexpectedError_inMerge_genericMessage_notSaved() {
        MergeableEntity entity = found("90001");
        doThrow(new IllegalStateException("bad merge")).when(entity).merge(any());

        BulkEditResponse response = service.bulkEdit(domainInfo, List.of("90001"), delta, USER);

        assertEquals(List.of(BulkEditResult.failed("90001", "Unable to submit record for approval")),
                resultsOf(response));
        verify(service, never()).processEntityForSave(any(), any());
    }

    // ---------- mixed / corner cases ----------

    @Test
    void oneFailsOneSucceeds_sameAsPostmanScenario() {
        MergeableEntity first = found("90001");
        found("90002");
        doThrow(new OrchestratorStepError(WORKCASE_MSG)).when(service).processEntityForSave(eq(first), any());

        BulkEditResponse response = service.bulkEdit(domainInfo, List.of("90001", "90002"), delta, USER);

        assertEquals(1, response.submitted());
        assertEquals(1, response.failed());
        assertEquals(List.of(BulkEditResult.failed("90001", WORKCASE_MSG), BulkEditResult.submitted("90002")),
                resultsOf(response));
    }

    @Test
    void allFail_returnsResponse_doesNotThrow() {
        doReturn(null).when(service).getEntity(any());

        BulkEditResponse response = assertDoesNotThrow(
                () -> service.bulkEdit(domainInfo, List.of("90001", "90002"), delta, USER));

        assertEquals(0, response.submitted());
        assertEquals(2, response.failed());
    }

    @Test
    void nullIdInList_doesNotStopOtherIds() {
        found("90001");
        doThrow(new NullPointerException()).when(service).getEntity(new Identifier(DOMAIN, null));

        BulkEditResponse response = service.bulkEdit(domainInfo, Arrays.asList("90001", null), delta, USER);

        assertEquals(1, response.submitted());
        assertEquals(1, response.failed());
    }

    @Test
    void duplicateIds_currentlyProcessedTwice() {
        found("90001");

        BulkEditResponse response = service.bulkEdit(domainInfo, List.of("90001", "90001"), delta, USER);

        assertEquals(2, response.submitted());
    }
}
