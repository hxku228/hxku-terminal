package com.hxku_terminal.tracking;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

record TrackedWallet(UUID id, String walletAddress, String label, boolean notificationsEnabled, Instant createdAt) {
    record Page(List<TrackedWallet> content, int page, int size, long totalElements, long totalPages) {}
}
