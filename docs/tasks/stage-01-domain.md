# 🎯 Aşama 1: Temel Altyapı ve Veri Katmanı (Task Blueprint)

## Context & Purpose
This task covers the foundational infrastructure setup, Docker containerization, database migrations, and core JPA entity mappings according to DDD principles.

---

## 1.1 Infrastructure Setup (Docker Compose)
- **Goal:** Create a `docker-compose.yml` in project root running:
    - PostgreSQL 16 (Port: 5432)
    - MongoDB 7 (Port: 27017)
    - Redis 7 (Port: 6379)
    - Apache Kafka & Zookeeper (Port: 9092)
- **WSL Rule:** Always use WSL 2 terminal commands (`docker compose up -d`, `docker compose ps`) to run and verify containers.

---

## 1.2 Database Migration (Flyway)
- **File:** `src/main/resources/db/migration/V1__init_schema.sql`
- **Schema to Create:**
    - `users` (id, email, password, role, is_verified, created_at, updated_at)
    - `venues` (id, name, city, address, created_at, updated_at)
    - `events` (id, organizer_id, venue_id, venue_name, venue_address, name, date, event_type [JSONB], is_verified, status, created_at, updated_at)
    - `seats` (id, event_id, seat_code, price, status, version, created_at, updated_at)
    - `tickets` (id, user_id, seat_id, event_id, purchase_price, qr_code_hash, payment_trans_id, status, created_at, updated_at)

---

## 1.3 Common Architecture
- **Package:** `com.eyyupcankat.ticketreservation.common.entity`
- **Class:** `BaseEntity` (abstract class)
    - Annotation: `@MappedSuperclass`
    - Fields: `id` (UUID, `@GeneratedValue`), `createdAt` (LocalDateTime), `updatedAt` (LocalDateTime)
    - Lifecycle Hooks: `@PrePersist` and `@PreUpdate`

---

## 1.4 Entities & Enums
- **User Module:**
    - Enum: `Role` (USER, ORGANIZER, ADMIN)
    - Entity: `User` (Extends `BaseEntity`, maps to `users` table)
- **Venue Module:**
    - Entity: `Venue` (Extends `BaseEntity`, maps to `venues` table)
    - Document: `MongoVenueSeatMap` (MongoDB `@Document` for 50k seat layout JSON)
- **Event Module:**
    - Enums: `EventStatus` (DRAFT, PUBLISHED, CANCELLED), `EventType` (CONCERT, MATCH, THEATER)
    - Entity: `Event` (Extends `BaseEntity`, handles JSONB for `event_type`)
- **Seat Module:**
    - Enum: `SeatStatus` (AVAILABLE, LOCKED, SOLD)
    - Entity: `Seat` (Extends `BaseEntity`, includes `@Version Long version` for Optimistic Locking)
- **Ticket Module:**
    - Enum: `TicketStatus` (PENDING, COMPLETED, REFUND_PENDING, REFUNDED, REFUND_FAILED)
    - Entity: `Ticket` (Extends `BaseEntity`, Unique constraint on `seat_id`)

---

## 1.5 Repository Layer
- Create standard `Spring Data JPA` interfaces for `User`, `Venue`, `Event`, `Seat`, and `Ticket`.
- Create `MongoVenueMapRepository` extending `MongoRepository` for MongoDB.