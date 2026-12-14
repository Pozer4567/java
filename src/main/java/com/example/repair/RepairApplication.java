package com.example.repair;

import com.example.repair.application.TicketService;
import com.example.repair.application.TicketService.TechnicianRepository;
import com.example.repair.application.TicketService.TicketRepository;
import com.example.repair.domain.Ticket;
import com.example.repair.domain.Ticket.*;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
@EnableConfigurationProperties(RepairApplication.RepairProperties.class)
public class RepairApplication {

    public static void main(String[] args) {
        SpringApplication.run(RepairApplication.class, args);
    }

    @ConfigurationProperties(prefix = "repair")
    public record RepairProperties(Sla sla, Path reportDir) {
        public RepairProperties {
            if (sla == null || sla.normal() == null || sla.urgent() == null) {
                throw new IllegalArgumentException("Both repair.sla.normal and repair.sla.urgent must be set");
            }
            if (!sla.normal().isPositive() || !sla.urgent().isPositive()) {
                throw new IllegalArgumentException("SLA durations must be positive");
            }
            if (sla.urgent().compareTo(sla.normal()) >= 0) {
                throw new IllegalArgumentException("repair.sla.urgent must be strictly less than repair.sla.normal");
            }
            if (reportDir == null) {
                reportDir = Path.of("./reports");
            }
        }

        public record Sla(Duration normal, Duration urgent) {}
    }

    @Bean
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    public TicketService ticketService(
            TicketRepository tickets,
            TechnicianRepository technicians,
            Clock clock,
            RepairProperties properties
    ) {
        return new TicketService(
                tickets, technicians, clock,
                properties.sla().normal(), properties.sla().urgent()
        );
    }

    @Bean
    public ApplicationRunner demoData(TechnicianRepository technicians, TicketService service) {
        return args -> {
            technicians.save(new Technician(1L, "Alexey Ivanov"));
            technicians.save(new Technician(2L, "Maria Petrova"));

            service.create("MacBook Pro 14", "Battery drains in 1 hour", Priority.URGENT);

            Ticket t2 = service.create("iPhone 15", "Cracked screen", Priority.NORMAL);
            service.updateStatus(t2.id(), TicketStatus.IN_PROGRESS, 1L, null);

            Ticket t3 = service.create("ThinkPad X1", "Fan makes loud noise", Priority.URGENT);
            service.updateStatus(t3.id(), TicketStatus.IN_PROGRESS, 2L, null);
            service.updateStatus(t3.id(), TicketStatus.READY, null, "Replaced cooling fan");
        };
    }
}