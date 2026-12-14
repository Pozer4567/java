package com.example.repair.adapter;

import com.example.repair.application.TicketService.TechnicianRepository;
import com.example.repair.application.TicketService.TicketRepository;
import com.example.repair.domain.Ticket;
import com.example.repair.domain.Ticket.Technician;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.UnaryOperator;
import org.springframework.stereotype.Repository;

public final class InMemoryRepositories {

    @Repository
    public static class InMemoryTicketRepository implements TicketRepository {
        private final ConcurrentHashMap<Long, Ticket> store = new ConcurrentHashMap<>();
        private final AtomicLong seq = new AtomicLong(0);

        @Override public long nextId() { return seq.incrementAndGet(); }
        @Override public Ticket save(Ticket ticket) { store.put(ticket.id(), ticket); return ticket; }
        @Override public Optional<Ticket> findById(long id) { return Optional.ofNullable(store.get(id)); }
        @Override public List<Ticket> findAll() { return List.copyOf(store.values()); }

        @Override
        public Ticket updateAtomically(long id, UnaryOperator<Ticket> updater) {
            return store.compute(id, (key, current) -> updater.apply(current));
        }
    }

    @Repository
    public static class InMemoryTechnicianRepository implements TechnicianRepository {
        private final ConcurrentHashMap<Long, Technician> store = new ConcurrentHashMap<>();

        @Override public void save(Technician technician) { store.put(technician.id(), technician); }
        @Override public boolean existsById(long id) { return store.containsKey(id); }
    }
}