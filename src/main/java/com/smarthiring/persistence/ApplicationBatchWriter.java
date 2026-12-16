package com.smarthiring.persistence;

import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicInteger;

@Component
public class ApplicationBatchWriter {
    public static final int DEFAULT_BATCH_SIZE = 200;

    private final ApplicationPersistenceRepository repository;
    private final TransactionTemplate transaction;
    private final int batchSize;
    private final ConcurrentLinkedQueue<ApplicationWriteRecord> applicationQueue = new ConcurrentLinkedQueue<>();
    private final ConcurrentLinkedQueue<JobChangeRecord> changeQueue = new ConcurrentLinkedQueue<>();
    private final AtomicInteger pendingApplications = new AtomicInteger();
    private final AtomicInteger pendingChanges = new AtomicInteger();

    @Autowired
    public ApplicationBatchWriter(ApplicationPersistenceRepository repository, TransactionTemplate transaction) {
        this(repository, transaction, DEFAULT_BATCH_SIZE);
    }

    public ApplicationBatchWriter(
            ApplicationPersistenceRepository repository,
            TransactionTemplate transaction,
            int batchSize
    ) {
        if (batchSize <= 0) {
            throw new IllegalArgumentException("batchSize must be positive");
        }
        this.repository = repository;
        this.transaction = transaction;
        this.batchSize = batchSize;
    }

    public void enqueueApplication(ApplicationWriteRecord record) {
        if (record == null) {
            return;
        }
        applicationQueue.add(record);
        if (pendingApplications.incrementAndGet() >= batchSize) {
            flushApplications();
        }
    }

    public void enqueueChange(JobChangeRecord record) {
        if (record == null) {
            return;
        }
        changeQueue.add(record);
        if (pendingChanges.incrementAndGet() >= batchSize) {
            flushChanges();
        }
    }

    public synchronized int flushApplications() {
        List<ApplicationWriteRecord> drained = new ArrayList<>();
        ApplicationWriteRecord item;
        while ((item = applicationQueue.poll()) != null) {
            drained.add(item);
            pendingApplications.decrementAndGet();
        }
        if (drained.isEmpty()) {
            return 0;
        }
        List<ApplicationWriteRecord> coalesced = coalesceApplications(drained);
        Integer written = transaction.execute(status -> repository.upsertBatch(coalesced));
        return written == null ? 0 : written;
    }

    public synchronized int flushChanges() {
        List<JobChangeRecord> drained = new ArrayList<>();
        JobChangeRecord item;
        while ((item = changeQueue.poll()) != null) {
            drained.add(item);
            pendingChanges.decrementAndGet();
        }
        if (drained.isEmpty()) {
            return 0;
        }
        Integer written = transaction.execute(status -> repository.insertJobChangesBatch(drained));
        return written == null ? 0 : written;
    }

    public BatchFlushResult flushAll() {
        int apps = flushApplications();
        int changes = flushChanges();
        return new BatchFlushResult(apps, changes);
    }

    static List<ApplicationWriteRecord> coalesceApplications(List<ApplicationWriteRecord> raw) {
        Map<String, ApplicationWriteRecord> byId = new LinkedHashMap<>();
        for (ApplicationWriteRecord candidate : raw) {
            byId.merge(candidate.applicationId(), candidate, ApplicationBatchWriter::preferNewer);
        }
        return List.copyOf(byId.values());
    }

    private static ApplicationWriteRecord preferNewer(ApplicationWriteRecord existing, ApplicationWriteRecord incoming) {
        if ("SCORED".equals(incoming.processingStatus()) && !"SCORED".equals(existing.processingStatus())) {
            return incoming;
        }
        if ("SCORED".equals(existing.processingStatus()) && !"SCORED".equals(incoming.processingStatus())) {
            return existing;
        }
        if (incoming.effectiveVersion() >= existing.effectiveVersion()) {
            return incoming;
        }
        return existing;
    }

    @PreDestroy
    void shutdownFlush() {
        flushAll();
    }
}
