package com.example.repair.adapter;

import com.example.repair.RepairApplication.RepairProperties;
import com.example.repair.application.TicketService;
import com.example.repair.domain.Ticket;
import com.example.repair.domain.Ticket.*;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestController
public class TicketController {

    public record CreateTicketRequest(String deviceName, String issueDescription, Priority priority) {}
    public record UpdateStatusRequest(TicketStatus status, Long technicianId, String resolution) {}
    public record TicketResponse(
            long id, String deviceName, String issueDescription, Priority priority,
            TicketStatus status, Instant createdAt, Instant dueAt, Long technicianId, String resolution
    ) {}

    @FunctionalInterface
    public interface AtomicMover {
        void move(Path source, Path target) throws IOException;
    }

    private final TicketService service;
    private final TicketMapper mapper;
    private final Path reportDir;

    public TicketController(TicketService service, TicketMapper mapper, RepairProperties properties) {
        this.service = service;
        this.mapper = mapper;
        this.reportDir = properties.reportDir();
    }

    @PostMapping("/tickets")
    public ResponseEntity<TicketResponse> create(@RequestBody CreateTicketRequest req) {
        Ticket created = service.create(req.deviceName(), req.issueDescription(), req.priority());
        return ResponseEntity.created(URI.create("/tickets/" + created.id()))
                .body(mapper.toResponse(created));
    }

    @GetMapping("/tickets/{id}")
    public TicketResponse getById(@PathVariable long id) {
        return mapper.toResponse(service.getById(id));
    }

    @GetMapping("/tickets")
    public List<TicketResponse> findAll(
            @RequestParam(required = false) TicketStatus status,
            @RequestParam(required = false) Priority priority
    ) {
        return service.findAll(status, priority).stream().map(mapper::toResponse).toList();
    }

    @PatchMapping("/tickets/{id}/status")
    public TicketResponse updateStatus(@PathVariable long id, @RequestBody UpdateStatusRequest req) {
        Ticket updated = service.updateStatus(id, req.status(), req.technicianId(), req.resolution());
        return mapper.toResponse(updated);
    }

    @GetMapping("/reports/workload")
    public WorkloadReport workloadReport() {
        return service.getWorkloadReport();
    }

    @PostMapping("/reports/workload/export")
    public Map<String, String> exportWorkload() throws IOException {
        Path file = exportCsv(reportDir, service.getWorkloadReport(), (src, dst) ->
                Files.move(src, dst, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING));
        return Map.of("filePath", file.toString());
    }

    public static Path exportCsv(Path dir, WorkloadReport report, AtomicMover mover) throws IOException {
        Files.createDirectories(dir);
        Path target = dir.resolve("workload-report.csv");
        Path temp = Files.createTempFile(dir, "workload-", ".tmp");

        StringBuilder csv = new StringBuilder("metric,value\n");
        for (TicketStatus s : TicketStatus.values()) {
            csv.append(s.name()).append(',').append(report.byStatus().getOrDefault(s, 0L)).append('\n');
        }
        csv.append("OVERDUE,").append(report.overdueCount()).append('\n');

        try {
            Files.writeString(temp, csv.toString(), StandardCharsets.UTF_8);
            mover.move(temp, target);
            return target;
        } catch (AtomicMoveNotSupportedException e) {
            Files.deleteIfExists(temp);
            throw new IOException("Atomic move is not supported by filesystem", e);
        } catch (IOException e) {
            Files.deleteIfExists(temp);
            throw e;
        }
    }

    @RestControllerAdvice
    public static class ErrorHandler {
        @ExceptionHandler(AppException.class)
        public ProblemDetail handleApp(AppException ex) {
            HttpStatus status = switch (ex.code()) {
                case INVALID_REQUEST -> HttpStatus.BAD_REQUEST;
                case TICKET_NOT_FOUND, TECHNICIAN_NOT_FOUND -> HttpStatus.NOT_FOUND;
                case INVALID_TRANSITION -> HttpStatus.CONFLICT;
            };
            return problem(status, ex.code(), ex.getMessage());
        }

        @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
        public ProblemDetail handleBadRequest(Exception ex) {
            return problem(HttpStatus.BAD_REQUEST, ErrorCode.INVALID_REQUEST, "Malformed request or invalid enum value");
        }

        private ProblemDetail problem(HttpStatus status, ErrorCode code, String detail) {
            ProblemDetail pd = ProblemDetail.forStatusAndDetail(status, detail);
            pd.setProperty("code", code.name());
            return pd;
        }
    }
}