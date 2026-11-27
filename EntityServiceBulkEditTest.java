package com.db.rds.platform.xrds.user.bff.services;

// TODO: add imports for Entity, ModelClass, DomainInfo, Identifier, BulkEditResult,
// BulkEditResponse, OrchestratorStepError from your project.

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Assumptions (adjust to your codebase):
 *  - getEntity(Identifier) and processEntityForSave(T, String) are visible to this test (protected/package-private).
 *  - BulkEditResult is a record (equals works) and BulkEditResponse exposes results().
 *  - Identifier has equals().
 *  - OrchestratorStepError has a (String) constructor.
 *  - The userId/domainInfo validation from the suggested code update is applied.
 */
class EntityServiceBulkEditTest {

    // Entity that supports merge
    abstract static class MergeableEntity extends Entity implements ModelClass<MergeableEntity> {}

    private static final String DOMAIN = "PRODUCT";
    private static final String USER = "user1";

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

    private MergeableEntity stubFound(String id) {
        MergeableEntity entity = mock(MergeableEntity.class);
        doReturn(entity).when(service).getEntity(new Identifier(DOMAIN, id));
        doNothing().when(service).processEntityForSave(any(), any());
        return entity;
    }

    // ---------------------------------------------------------------
    // Request validation
    // ---------------------------------------------------------------

    @Test
    void bulkEdit_nullDelta_throwsIllegalArgument() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.bulkEdit(domainInfo, List.of("1"), null, USER));
        assertEquals("At least one change is required", ex.getMessage());
        verify(service, never()).getEntity(any());
    }

    @Test
    void bulkEdit_nullIds_throwsIllegalArgument() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.bulkEdit(domainInfo, null, delta, USER));
        assertEquals("At least one id is required.", ex.getMessage());
    }

    @Test
    void bulkEdit_emptyIds_throwsIllegalArgument() {
        assertThrows(IllegalArgumentException.class,
                () -> service.bulkEdit(domainInfo, Collections.emptyList(), delta, USER));
        verify(service, never()).getEntity(any());
    }

    @Test
    void bulkEdit_nullDeltaAndNullIds_deltaValidatedFirst() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> service.bulkEdit(domainInfo, null, null, USER));
        assertEquals("At least one change is required", ex.getMessage());
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"", " ", "\t"})
    void bulkEdit_nullOrBlankUser_throwsIllegalArgument(String badUser) {
        assertThrows(IllegalArgumentException.class,
                () -> service.bulkEdit(domainInfo, List.of("1"), delta, badUser));
        verify(service, never()).getEntity(any());
    }

    @Test
    void bulkEdit_nullDomainInfo_throwsIllegalArgument() {
        assertThrows(IllegalArgumentException.class,
                () -> service.bulkEdit(null, List.of("1"), delta, USER));
    }

    // ---------------------------------------------------------------
    // Happy path
    // ---------------------------------------------------------------

    @Test
    void bulkEdit_singleId_submitted() {
        MergeableEntity entity = stubFound("1");

        BulkEditResponse response = service.bulkEdit(domainInfo, List.of("1"), delta, USER);

        assertEquals(1, response.submitted());
        assertEquals(0, response.failed());
        assertEquals(List.of(BulkEditResult.submitted("1")), response.results());
        verify(entity).merge(delta);
        verify(service).processEntityForSave(entity, USER);
    }

    @Test
    void bulkEdit_multipleIds_allSubmitted_orderPreserved() {
        stubFound("1");
        stubFound("2");
        stubFound("3");

        BulkEditResponse response = service.bulkEdit(domainInfo, List.of("1", "2", "3"), delta, USER);

        assertEquals(3, response.submitted());
        assertEquals(0, response.failed());
        assertEquals(
                List.of(BulkEditResult.submitted("1"), BulkEditResult.submitted("2"), BulkEditResult.submitted("3")),
                response.results());
    }

    @Test
    void bulkEdit_userIsTrimmedBeforeSave() {
        MergeableEntity entity = stubFound("1");

        service.bulkEdit(domainInfo, List.of("1"), delta, "  user1  ");

        verify(service).processEntityForSave(entity, "user1");
    }

    @Test
    void bulkEdit_usesDomainFromDomainInfoToLookupEntity() {
        stubFound("1");

        service.bulkEdit(domainInfo, List.of("1"), delta, USER);

        verify(service).getEntity(new Identifier(DOMAIN, "1"));
    }

    @Test
    void bulkEdit_sameDeltaAppliedToEveryEntity_andDeltaNotMutated() {
        MergeableEntity e1 = stubFound("1");
        MergeableEntity e2 = stubFound("2");

        service.bulkEdit(domainInfo, List.of("1", "2"), delta, USER);

        verify(e1).merge(delta);
        verify(e2).merge(delta);
        verifyNoMoreInteractions(delta);
    }

    // ---------------------------------------------------------------
    // Per-id failures
    // ---------------------------------------------------------------

    @Test
    void bulkEdit_entityNotFound_failedWithMessage() {
        doReturn(null).when(service).getEntity(new Identifier(DOMAIN, "1"));

        BulkEditResponse response = service.bulkEdit(domainInfo, List.of("1"), delta, USER);

        assertEquals(0, response.submitted());
        assertEquals(1, response.failed());
        assertEquals(List.of(BulkEditResult.failed("1", "Record not found")), response.results());
        verify(service, never()).processEntityForSave(any(), any());
    }

    @Test
    void bulkEdit_entityNotMergeable_failedAndNotSaved() {
        Entity nonMergeable = mock(Entity.class); // does not implement ModelClass
        doReturn(nonMergeable).when(service).getEntity(new Identifier(DOMAIN, "1"));

        BulkEditResponse response = service.bulkEdit(domainInfo, List.of("1"), delta, USER);

        assertEquals(List.of(BulkEditResult.failed("1", "Entity does not support merge operation")),
                response.results());
        verify(service, never()).processEntityForSave(any(), any());
    }

    @Test
    void bulkEdit_orchestratorStepError_messagePropagated() {
        stubFound("1");
        doThrow(new OrchestratorStepError("Pending approval exists"))
                .when(service).processEntityForSave(any(), any());

        BulkEditResponse response = service.bulkEdit(domainInfo, List.of("1"), delta, USER);

        assertEquals(List.of(BulkEditResult.failed("1", "Pending approval exists")), response.results());
        assertEquals(1, response.failed());
    }

    @Test
    void bulkEdit_orchestratorStepErrorThrownByGetEntity_messagePropagated() {
        doThrow(new OrchestratorStepError("Not allowed"))
                .when(service).getEntity(new Identifier(DOMAIN, "1"));

        BulkEditResponse response = service.bulkEdit(domainInfo, List.of("1"), delta, USER);

        assertEquals(List.of(BulkEditResult.failed("1", "Not allowed")), response.results());
    }

    @Test
    void bulkEdit_orchestratorStepErrorWithNullMessage_doesNotCrash() {
        stubFound("1");
        doThrow(new OrchestratorStepError((String) null))
                .when(service).processEntityForSave(any(), any());

        BulkEditResponse response = assertDoesNotThrow(
                () -> service.bulkEdit(domainInfo, List.of("1"), delta, USER));

        assertEquals(1, response.failed());
    }

    @Test
    void bulkEdit_unexpectedExceptionInSave_genericMessage_internalsNotLeaked() {
        stubFound("1");
        doThrow(new RuntimeException("DB password=secret"))
                .when(service).processEntityForSave(any(), any());

        BulkEditResponse response = service.bulkEdit(domainInfo, List.of("1"), delta, USER);

        assertEquals(List.of(BulkEditResult.failed("1", "Unable to submit record for approval")),
                response.results());
    }

    @Test
    void bulkEdit_getEntityThrowsRuntimeException_genericFailure() {
        doThrow(new RuntimeException("boom")).when(service).getEntity(new Identifier(DOMAIN, "1"));

        BulkEditResponse response = service.bulkEdit(domainInfo, List.of("1"), delta, USER);

        assertEquals(List.of(BulkEditResult.failed("1", "Unable to submit record for approval")),
                response.results());
    }

    @Test
    void bulkEdit_mergeThrows_genericFailure_andNotSaved() {
        MergeableEntity entity = stubFound("1");
        doThrow(new IllegalStateException("bad merge")).when(entity).merge(any());

        BulkEditResponse response = service.bulkEdit(domainInfo, List.of("1"), delta, USER);

        assertEquals(List.of(BulkEditResult.failed("1", "Unable to submit record for approval")),
                response.results());
        verify(service, never()).processEntityForSave(any(), any());
    }

    // ---------------------------------------------------------------
    // Mixed / partial failures
    // ---------------------------------------------------------------

    @Test
    void bulkEdit_mixedResults_oneFailureDoesNotStopOthers_countsCorrect() {
        stubFound("1");                                                    // ok
        doReturn(null).when(service).getEntity(new Identifier(DOMAIN, "2")); // not found
        MergeableEntity e3 = stubFound("3");                               // step error
        doThrow(new OrchestratorStepError("Rejected")).when(service).processEntityForSave(eq(e3), any());
        stubFound("4");                                                    // ok after failures
        doThrow(new RuntimeException("x")).when(service).getEntity(new Identifier(DOMAIN, "5")); // unexpected

        BulkEditResponse response = service.bulkEdit(domainInfo, List.of("1", "2", "3", "4", "5"), delta, USER);

        assertEquals(2, response.submitted());
        assertEquals(3, response.failed());
        assertEquals(List.of(
                BulkEditResult.submitted("1"),
                BulkEditResult.failed("2", "Record not found"),
                BulkEditResult.failed("3", "Rejected"),
                BulkEditResult.submitted("4"),
                BulkEditResult.failed("5", "Unable to submit record for approval")),
                response.results());
    }

    @Test
    void bulkEdit_allFail_returnsResponseNotException() {
        doReturn(null).when(service).getEntity(any());

        BulkEditResponse response = assertDoesNotThrow(
                () -> service.bulkEdit(domainInfo, List.of("1", "2"), delta, USER));

        assertEquals(0, response.submitted());
        assertEquals(2, response.failed());
    }

    // ---------------------------------------------------------------
    // Corner cases
    // ---------------------------------------------------------------

    @Test
    void bulkEdit_nullElementInIds_reportedAsFailure_otherIdsStillProcessed() {
        stubFound("1");
        // Identifier / getEntity may throw for a null id: must be caught per-id
        doThrow(new NullPointerException()).when(service).getEntity(new Identifier(DOMAIN, null));

        BulkEditResponse response = service.bulkEdit(domainInfo, Arrays.asList("1", null), delta, USER);

        assertEquals(1, response.submitted());
        assertEquals(1, response.failed());
    }

    @Test
    void bulkEdit_duplicateIds_documentCurrentBehaviour() {
        // Current behaviour: each occurrence is processed. If you add .distinct(), change expectations to 1.
        stubFound("1");

        BulkEditResponse response = service.bulkEdit(domainInfo, List.of("1", "1"), delta, USER);

        assertEquals(2, response.submitted());
    }

    @Test
    void bulkEdit_largeList_allProcessed() {
        List<String> ids = IntStream.range(0, 1000).mapToObj(String::valueOf).collect(Collectors.toList());
        ids.forEach(this::stubFound);

        BulkEditResponse response = service.bulkEdit(domainInfo, ids, delta, USER);

        assertEquals(1000, response.submitted());
        assertEquals(0, response.failed());
    }

    @Test
    void bulkEdit_idsListIsNotModified() {
        stubFound("1");
        List<String> ids = List.of("1"); // immutable: would blow up if the service tried to mutate it

        assertDoesNotThrow(() -> service.bulkEdit(domainInfo, ids, delta, USER));
    }
}
