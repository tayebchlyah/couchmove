package com.github.couchmove.utils;

import com.couchbase.client.java.Bucket;
import com.couchbase.client.java.Cluster;
import com.couchbase.client.java.manager.bucket.BucketSettings;
import com.couchbase.client.java.manager.bucket.StorageBackend;
import com.couchbase.client.java.query.QueryOptions;
import com.couchbase.client.java.query.QueryScanConsistency;
import lombok.Getter;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.testcontainers.couchbase.BucketDefinition;
import org.testcontainers.couchbase.CouchbaseContainer;
import org.testcontainers.utility.DockerImageName;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.time.Duration;

import static com.couchbase.client.java.manager.query.CreatePrimaryQueryIndexOptions.createPrimaryQueryIndexOptions;

public abstract class BaseIT {

    private static final String TEST_BUCKET = "test";

    private static final String EVENTING_BUCKET = "eventing";

    // Override with -PcouchbaseImage=<image> to test against another server version
    private static final String COUCHBASE_IMAGE = System.getProperty("couchbase.image", "couchbase:enterprise-8.0.5");

    @Getter(lazy = true)
    private static final CouchbaseContainer couchbaseContainer = initCouchbaseContainer(COUCHBASE_IMAGE);

    @Getter(lazy = true)
    private static final Cluster cluster = initCluster();

    @Getter(lazy = true)
    private static final Bucket bucket = initBucket();

    @AfterEach
    public void clear() {
        getCluster().query(String.format("DELETE FROM `%s`", getBucket().name()), QueryOptions.queryOptions().scanConsistency(QueryScanConsistency.REQUEST_PLUS));
    }

    private static CouchbaseContainer initCouchbaseContainer(String imageName) {
        CouchbaseContainer container = new CouchbaseContainer(DockerImageName.parse(imageName).asCompatibleSubstituteFor("couchbase/server"))
                .withBucket(new BucketDefinition(EVENTING_BUCKET).withPrimaryIndex(false))
                .withEventingService();
        container.start();
        return container;
    }

    /**
     * Created with the SDK as {@link BucketDefinition} can't set the storage backend :
     * Views require Couchstore, but Magma is the default since Couchbase 8.0
     */
    @NotNull
    private static Bucket initBucket() {
        getCluster().buckets().createBucket(BucketSettings.create(TEST_BUCKET)
                .ramQuotaMB(100)
                .numReplicas(0)
                .storageBackend(StorageBackend.COUCHSTORE));
        Bucket bucket = getCluster().bucket(TEST_BUCKET);
        bucket.waitUntilReady(Duration.ofMinutes(1));
        // Index creation is rejected while the index service is still rebalancing after the cluster init
        Mono.fromRunnable(() -> getCluster().queryIndexes().createPrimaryIndex(TEST_BUCKET, createPrimaryQueryIndexOptions().ignoreIfExists(true)))
                .retryWhen(Retry.backoff(5, Duration.ofSeconds(1)))
                .block();
        return bucket;
    }

    @NotNull
    private static Cluster initCluster() {
        return Cluster.connect(getCouchbaseContainer().getConnectionString(), getCouchbaseContainer().getUsername(), getCouchbaseContainer().getPassword());
    }
}
