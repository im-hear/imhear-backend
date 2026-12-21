package com.imhear.backend.domain.market.events;

/** Kafka coordinates identify a delivery independently of the provider's event ID. */
public record EventRecord(String topic, int partition, long offset, byte[] key, byte[] value) {}
