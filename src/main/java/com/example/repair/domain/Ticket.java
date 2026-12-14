package com.example.repair.domain;

import java.time.Instant;
import java.util.Map;

public record Ticket(
        long id,
        String deviceName,
        String issueDescription,
        Priority priority,
        TicketStatus status,
        Instant createdAt,
        Instant dueAt,
        Long technicianId,
        String resolution
) {
    public enum Priority { URGENT, NORMAL }
    public enum TicketStatus { RECEIVED, IN_PROGRESS, READY, ISSUED }
    public enum ErrorCode { INVALID_REQUEST, TICKET_NOT_FOUND, TECHNICIAN_NOT_FOUND, INVALID_TRANSITION }

    public record Technician(long id, String name) {}
    public record WorkloadReport(Map<TicketStatus, Long> byStatus, long overdueCount) {}

    public static class AppException extends RuntimeException {
        private final ErrorCode code;

        public AppException(ErrorCode code, String message) {
            super(message);
            this.code = code;
        }

        public ErrorCode code() {
            return code;
        }
    }

    public boolean canTransitionTo(TicketStatus next) {
        return switch (status) {
            case RECEIVED -> next == TicketStatus.IN_PROGRESS;
            case IN_PROGRESS -> next == TicketStatus.READY;
            case READY -> next == TicketStatus.ISSUED;
            case ISSUED -> false;
        };
    }

    public boolean isOverdue(Instant now) {
        return (status == TicketStatus.RECEIVED || status == TicketStatus.IN_PROGRESS)
                && now.isAfter(dueAt);
    }
}