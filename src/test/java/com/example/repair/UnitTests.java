package com.example.repair;

import static org.assertj.core.api.Assertions.*;

import com.example.repair.adapter.InMemoryRepositories.InMemoryTechnicianRepository;
import com.example.repair.adapter.InMemoryRepositories.InMemoryTicketRepository;
import com.example.repair.adapter.TicketController;
import com.example.repair.application.TicketService;
import com.example.repair.domain.Ticket;
import com.example.repair.domain.Ticket.*;
import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UnitTests {
    private static final Instant START = Instant.parse("2026-01-01T10:00:00Z");

    private TicketService createService(Instant now) {
        var techs = new InMemoryTechnicianRepository();
        techs.save(new Technician(1L, "Tech 1"));
        techs.save(new Technician(2L, "Tech 2"));
        return new TicketService(
                new InMemoryTicketRepository(), techs,
                Clock.fixed(now, ZoneOffset.UTC),
                Duration.ofHours(48), Duration.ofHours(8)
        );
    }

    @Test
    void calculatesSlaAndOverdueBoundary() {
        var service = createService(START);
        Ticket normal = service.create("Phone", "Screen", null);
        Ticket urgent = service.create("Laptop", "Battery", Priority.URGENT);

        assertThat(normal.dueAt()).isEqualTo(START.plus(Duration.ofHours(48)));
        assertThat(urgent.dueAt()).isEqualTo(START.plus(Duration.ofHours(8)));
        assertThat(urgent.isOverdue(urgent.dueAt())).isFalse();
        assertThat(urgent.isOverdue(urgent.dueAt().plusSeconds(1))).isTrue();
    }

   @Test
    void fullLifecycleAndForbiddenTransition() {
        var service = createService(START);
        long id = service.create("PC", "Won't boot", Priority.NORMAL).id();

        assertThatThrownBy(() -> service.updateStatus(id, TicketStatus.READY, null, "Done"))
                .isInstanceOf(AppException.class)
                .extracting("code").isEqualTo(ErrorCode.INVALID_TRANSITION);

        service.updateStatus(id, TicketStatus.IN_PROGRESS, 1L, null);
        service.updateStatus(id, TicketStatus.READY, null, "Replaced PSU");
        Ticket t = service.updateStatus(id, TicketStatus.ISSUED, null, null);

        assertThat(t.status()).isEqualTo(TicketStatus.ISSUED);
        assertThat(t.technicianId()).isEqualTo(1L);
        assertThat(t.resolution()).isEqualTo("Replaced PSU");
    }

    @Test
    void filtersSortingAndReportWithZeros() {
        var service = createService(START);
        service.create("A", "Issue", Priority.NORMAL);
        Ticket urgent = service.create("B", "Issue", Priority.URGENT);

        assertThat(service.findAll(TicketStatus.RECEIVED, Priority.URGENT))
                .extracting(Ticket::id).containsExactly(urgent.id());

        WorkloadReport report = service.getWorkloadReport();
        assertThat(report.byStatus())
                .containsEntry(TicketStatus.RECEIVED, 2L)
                .containsEntry(TicketStatus.IN_PROGRESS, 0L)
                .containsEntry(TicketStatus.READY, 0L)
                .containsEntry(TicketStatus.ISSUED, 0L);
        assertThat(report.overdueCount()).isZero();
    }

    @Test
    void concurrentAssignmentAllowsExactlyOneWinner() throws Exception {
        var service = createService(START);
        long ticketId = service.create("Router", "No Wi-Fi", Priority.URGENT).id();

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);

        Future<Long> f1 = pool.submit(() -> tryAssign(service, ticketId, 1L, ready, start));
        Future<Long> f2 = pool.submit(() -> tryAssign(service, ticketId, 2L, ready, start));
        assertThat(ready.await(2, TimeUnit.SECONDS)).isTrue();
        start.countDown();

        List<Long> winners = List.of(f1.get(2, TimeUnit.SECONDS), f2.get(2, TimeUnit.SECONDS))
                .stream().filter(id -> id != -1L).toList();
        pool.shutdownNow();

        assertThat(winners).hasSize(1);
        assertThat(service.getById(ticketId).technicianId()).isEqualTo(winners.getFirst());
    }

    @Test
    void failedCsvUpdateKeepsPreviouslyPublishedReportIntact(@TempDir Path dir) throws Exception {
        var report1 = new WorkloadReport(Map.of(TicketStatus.RECEIVED, 1L), 0L);
        Path published = TicketController.exportCsv(dir, report1, (src, dst) ->
                Files.move(src, dst, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING));
        String original = Files.readString(published);

        var report2 = new WorkloadReport(Map.of(TicketStatus.RECEIVED, 99L), 5L);
        assertThatThrownBy(() -> TicketController.exportCsv(dir, report2, (src, dst) -> {
            throw new AtomicMoveNotSupportedException(src.toString(), dst.toString(), "simulated failure");
        })).isInstanceOf(IOException.class);

        assertThat(Files.readString(published)).isEqualTo(original);
    }

    private long tryAssign(TicketService service, long ticketId, long techId,
                           CountDownLatch ready, CountDownLatch start) throws InterruptedException {
        ready.countDown();
        start.await(2, TimeUnit.SECONDS);
        try {
            service.updateStatus(ticketId, TicketStatus.IN_PROGRESS, techId, null);
            return techId;
        } catch (AppException e) {
            assertThat(e.code()).isEqualTo(ErrorCode.INVALID_TRANSITION);
            return -1L;
        }
    }
}