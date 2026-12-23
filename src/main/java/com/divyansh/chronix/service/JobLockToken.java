package com.divyansh.chronix.service;

public record JobLockToken(
        Integer slotNumber,
        Long fencingToken
) {
}
