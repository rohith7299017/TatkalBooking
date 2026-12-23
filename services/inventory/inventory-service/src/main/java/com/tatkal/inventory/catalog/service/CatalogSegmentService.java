package com.tatkal.inventory.catalog.service;

/**
 * Service interface exposed by catalog to inventory so inventory can validate
 * trainRunId and stop segments without querying catalogue tables directly.
 */
public interface CatalogSegmentService {

    void validateRunSegment(Long trainRunId, int fromStopSeq, int toStopSeq);
}
