package com.example.repair.adapter;

import com.example.repair.adapter.TicketController.TicketResponse;
import com.example.repair.domain.Ticket;
import org.springframework.stereotype.Component;

@Component
public class TicketMapper {
    public TicketResponse toResponse(Ticket t) {
        return new TicketResponse(
                t.id(), t.deviceName(), t.issueDescription(), t.priority(),
                t.status(), t.createdAt(), t.dueAt(), t.technicianId(), t.resolution()
        );
    }
}