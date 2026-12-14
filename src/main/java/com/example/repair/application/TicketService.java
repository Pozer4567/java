package com.example.repair.application;

import com.example.repair.domain.Ticket;
import com.example.repair.domain.Ticket.*;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;

public class TicketService {

    public interface TicketRepository {
        long nextId();
        Ticket save(Ticket ticket);
        Optional<Ticket> findById(long id);
        List<Ticket> findAll();
        Ticket updateAtomically(long id, UnaryOperator<Ticket> updater);
    }

    public interface TechnicianRepository {
        void save(Technician technician);
        boolean existsById(long id);
    }

    private static final Comparator<Ticket> QUEUE_ORDER = Comparator
            .comparingInt((Ticket t) -> t.priority() == Priority.URGENT ? 0 : 1)
            .thenComparing(Ticket::createdAt)
            .thenComparingLong(Ticket::id);

    private final TicketRepository tickets;
    private final TechnicianRepository technicians;
    private final Clock clock;
    private final Duration normalSla;
    private final Duration urgentSla;

    public TicketService(
            TicketRepository tickets,
            TechnicianRepository technicians,
            Clock clock,
            Duration normalSla,
            Duration urgentSla
    ) {
        this.tickets = tickets;
        this.technicians = technicians;
        this.clock = clock;
        this.normalSla = normalSla;
        this.urgentSla = urgentSla;
    }

    public Ticket create(String deviceName, String issueDescription, Priority priority) {
        if (isBlank(deviceName) || isBlank(issueDescription)) {
            throw new AppException(ErrorCode.INVALID_REQUEST, "deviceName and issueDescription are required");
        }
        Priority actualPriority = priority == null ? Priority.NORMAL : priority;
        Instant now = clock.instant();
        Duration sla = actualPriority == Priority.URGENT ? urgentSla : normalSla;

        Ticket ticket = new Ticket(
                tickets.nextId(),
                deviceName.trim(),
                issueDescription.trim(),
                actualPriority,
                TicketStatus.RECEIVED,
                now,
                now.plus(sla),
                null,
                null
        );
        return tickets.save(ticket);
    }

    public Ticket getById(long id) {
        return tickets.findById(id)
                .orElseThrow(() -> new AppException(ErrorCode.TICKET_NOT_FOUND, "Ticket not found: " + id));
    }

    public List<Ticket> findAll(TicketStatus status, Priority priority) {
        return tickets.findAll().stream()
                .filter(t -> status == null || t.status() == status)
                .filter(t -> priority == null || t.priority() == priority)
                .sorted(QUEUE_ORDER)
                .toList();
    }

    public Ticket updateStatus(long id, TicketStatus targetStatus, Long technicianId, String resolution) {
        validateStatusRequest(targetStatus, technicianId, resolution);

        return tickets.updateAtomically(id, current -> {
            if (current == null) {
                throw new AppException(ErrorCode.TICKET_NOT_FOUND, "Ticket not found: " + id);
            }
            if (!current.canTransitionTo(targetStatus)) {
                throw new AppException(ErrorCode.INVALID_TRANSITION,
                        "Cannot transition from " + current.status() + " to " + targetStatus);
            }
            if (targetStatus == TicketStatus.IN_PROGRESS && !technicians.existsById(technicianId)) {
                throw new AppException(ErrorCode.TECHNICIAN_NOT_FOUND, "Technician not found: " + technicianId);
            }

            Long nextTech = targetStatus == TicketStatus.IN_PROGRESS ? technicianId : current.technicianId();
            String nextResolution = targetStatus == TicketStatus.READY ? resolution.trim() : current.resolution();

            return new Ticket(
                    current.id(), current.deviceName(), current.issueDescription(),
                    current.priority(), targetStatus, current.createdAt(),
                    current.dueAt(), nextTech, nextResolution
            );
        });
    }

    public WorkloadReport getWorkloadReport() {
        Instant now = clock.instant();
        List<Ticket> all = tickets.findAll();

        Map<TicketStatus, Long> counts = all.stream()
                .collect(Collectors.groupingBy(Ticket::status, Collectors.counting()));
        Map<TicketStatus, Long> byStatus = new EnumMap<>(TicketStatus.class);
        for (TicketStatus s : TicketStatus.values()) {
            byStatus.put(s, counts.getOrDefault(s, 0L));
        }
        long overdue = all.stream().filter(t -> t.isOverdue(now)).count();
        return new WorkloadReport(byStatus, overdue);
    }

    private void validateStatusRequest(TicketStatus target, Long technicianId, String resolution) {
        if (target == null) {
            throw new AppException(ErrorCode.INVALID_REQUEST, "status is required");
        }
        if (target == TicketStatus.IN_PROGRESS && technicianId == null) {
            throw new AppException(ErrorCode.INVALID_REQUEST, "technicianId is required for IN_PROGRESS");
        }
        if (target == TicketStatus.READY && isBlank(resolution)) {
            throw new AppException(ErrorCode.INVALID_REQUEST, "resolution is required for READY");
        }
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}