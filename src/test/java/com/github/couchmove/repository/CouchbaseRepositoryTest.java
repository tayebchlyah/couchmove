package com.github.couchmove.repository;

import com.couchbase.client.core.error.CouchbaseException;
import com.couchbase.client.java.*;
import com.couchbase.client.java.manager.eventing.*;
import com.couchbase.client.java.manager.search.SearchIndex;
import com.couchbase.client.java.manager.search.SearchIndexManager;
import com.couchbase.client.java.query.QueryScanConsistency;
import com.github.couchmove.exception.CouchmoveException;
import com.github.couchmove.pojo.ChangeLog;
import com.github.couchmove.utils.FileUtils;
import org.apache.commons.io.IOUtils;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.nio.charset.Charset;
import java.time.temporal.ChronoUnit;

import static com.github.couchmove.utils.FileUtilsTest.SUCCESS_PATH;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CouchbaseRepositoryTest {

    @Test
    void should_read_eventing_function() throws Exception {
        String jsonContent = readEventingFunction();

        EventingFunction[] eventingFunctions = CouchbaseRepositoryImpl.getJsonMapper().readValue(jsonContent, EventingFunction[].class);
        assertThat(eventingFunctions)
                .hasSize(1)
                .allSatisfy(eventingFunction -> {
                    assertThat(eventingFunction.name()).isEqualTo("test");
                    assertThat(eventingFunction.code()).contains("function OnUpdate(doc, meta) {");
                    assertThat(eventingFunction.sourceKeyspace())
                            .satisfies(sourceKeyspace -> {
                                assertThat(sourceKeyspace.bucket()).isEqualTo("${bucket}");
                                assertThat(sourceKeyspace.collection()).isEqualTo("_default");
                                assertThat(sourceKeyspace.scope()).isEqualTo("_default");
                            });
                    assertThat(eventingFunction.metadataKeyspace())
                            .satisfies(metadataKeyspace -> {
                                assertThat(metadataKeyspace.bucket()).isEqualTo("eventing");
                                assertThat(metadataKeyspace.scope()).isEqualTo("_default");
                                assertThat(metadataKeyspace.collection()).isEqualTo("_default");
                            });
                    assertThat(eventingFunction.settings())
                            .satisfies(settings -> {
                                assertThat(settings.dcpStreamBoundary()).isEqualTo(EventingFunctionDcpBoundary.EVERYTHING);
                                assertThat(settings.deploymentStatus().isDeployed()).isFalse();
                                assertThat(settings.executionTimeout().get(ChronoUnit.SECONDS)).isEqualTo(60);
                                assertThat(settings.languageCompatibility()).isEqualTo(EventingFunctionLanguageCompatibility.VERSION_6_6_2);
                                assertThat(settings.logLevel()).isEqualTo(EventingFunctionLogLevel.INFO);
                                assertThat(settings.queryConsistency()).isEqualTo(QueryScanConsistency.NOT_BOUNDED);
                                assertThat(settings.numTimerPartitions()).isEqualTo(128);
                                assertThat(settings.processingStatus().isRunning()).isFalse();
                                assertThat(settings.timerContextSize()).isEqualTo(1024);
                                assertThat(settings.userPrefix()).isEqualTo("eventing");
                                assertThat(settings.workerCount()).isEqualTo(1);
                            });
                    assertThat(eventingFunction.enforceSchema()).isFalse();
                    assertThat(eventingFunction.version()).isEqualTo("evt-7.0.3-7031-ee");
                    assertThat(eventingFunction.bucketBindings())
                            .hasSize(1)
                            .allSatisfy(bucketBinding -> {
                                assertThat(bucketBinding.alias()).isEqualTo("destination");
                                assertThat(bucketBinding.keyspace())
                                        .satisfies(keyspace -> {
                                            assertThat(keyspace.bucket()).isEqualTo("${bucket}");
                                            assertThat(keyspace.scope()).isEqualTo("_default");
                                            assertThat(keyspace.scope()).isEqualTo("_default");
                                        });
                                assertThat(bucketBinding.access()).isEqualTo(EventingFunctionBucketAccess.READ_ONLY);
                            });
                });
    }

    @Test
    void should_retry_eventing_import_on_fresh_cluster() throws Exception {
        // Given a fresh cluster, transiently reporting mixed mode
        Cluster cluster = mock(Cluster.class);
        EventingFunctionManager eventingFunctions = mock(EventingFunctionManager.class);
        when(cluster.eventingFunctions()).thenReturn(eventingFunctions);
        doThrow(new CouchbaseException("ERR_MIXED_MODE")).doNothing()
                .when(eventingFunctions).upsertFunction(any(), any());

        // When we import an eventing function
        repository(cluster).importEventingFunctions("test", readEventingFunction());

        // Then it should be retried
        verify(eventingFunctions, times(2)).upsertFunction(any(), any());
    }

    @Test
    void should_not_retry_eventing_import_on_other_errors() throws Exception {
        // Given a cluster rejecting the function
        Cluster cluster = mock(Cluster.class);
        EventingFunctionManager eventingFunctions = mock(EventingFunctionManager.class);
        when(cluster.eventingFunctions()).thenReturn(eventingFunctions);
        doThrow(new CouchbaseException("ERR_HANDLER_COMPILATION")).when(eventingFunctions).upsertFunction(any(), any());

        String eventingFunction = readEventingFunction();

        // When we import an eventing function, then it should fail right away
        assertThrows(CouchmoveException.class, () -> repository(cluster).importEventingFunctions("test", eventingFunction));
        verify(eventingFunctions, times(1)).upsertFunction(any(), any());
    }

    @Test
    void should_update_existing_fts_index() throws Exception {
        assertThat(importFtsIndexOver("bucket").uuid()).isEqualTo("existing-uuid");
    }

    @Test
    void should_not_overwrite_fts_index_of_another_bucket() throws Exception {
        assertThat(importFtsIndexOver("other").uuid()).isNull();
    }

    private static SearchIndex importFtsIndexOver(String existingSourceName) throws Exception {
        // Given an index with the same name already on the cluster
        Cluster cluster = mock(Cluster.class);
        SearchIndexManager searchIndexes = mock(SearchIndexManager.class);
        when(cluster.searchIndexes()).thenReturn(searchIndexes);
        when(searchIndexes.getIndex("test")).thenReturn(new SearchIndex("existing-uuid", "test", "fulltext-index", null, null, existingSourceName, null, "couchbase", null));

        // When we import a definition without uuid
        String ftsIndex = IOUtils.toString(FileUtils.getPathFromResource("db/migration/test.fts").toUri(), Charset.defaultCharset());
        repository(cluster).importFtsIndex("test", ftsIndex);

        ArgumentCaptor<SearchIndex> captor = ArgumentCaptor.forClass(SearchIndex.class);
        verify(searchIndexes).upsertIndex(captor.capture(), any());
        return captor.getValue();
    }

    private static String readEventingFunction() throws Exception {
        return IOUtils.toString(FileUtils.getPathFromResource(SUCCESS_PATH + "V3__test.eventing").toUri(), Charset.defaultCharset());
    }

    @Test
    void should_keep_unknown_variables_and_default_values() {
        assertThat(repository(mock(Cluster.class)).injectParameters("${bucket} ${unknown} ${unknown:-value} ${bucket:-value}"))
                .isEqualTo("bucket ${unknown} ${unknown:-value} ${bucket:-value}");
    }

    private static CouchbaseRepositoryImpl<ChangeLog> repository(Cluster cluster) {
        Bucket bucket = mock(Bucket.class);
        Collection collection = mock(Collection.class);
        when(collection.bucketName()).thenReturn("bucket");
        when(bucket.defaultCollection()).thenReturn(collection);
        return new CouchbaseRepositoryImpl<>(cluster, bucket, ChangeLog.class);
    }
}
