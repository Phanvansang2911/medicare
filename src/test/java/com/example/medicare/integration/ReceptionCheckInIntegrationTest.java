package com.example.medicare.integration;

import com.example.medicare.entity.*;
import com.example.medicare.enums.*;
import com.example.medicare.repository.*;
import com.example.medicare.security.JwtService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real MySQL, disposable medicare_test schema. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://localhost:3306/medicare_test?useSSL=false&serverTimezone=Asia/Ho_Chi_Minh&allowPublicKeyRetrieval=true",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "medicare.jwt.secret=medicare-sprint2-clinical-test-secret-DO-NOT-DEPLOY",
        "medicare.booking.checkin-minutes-before=1440"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class ReceptionCheckInIntegrationTest {
    @Autowired private MockMvc mvc;
    @Autowired private JwtService jwtService;
    @Autowired private UserRepository users;
    @Autowired private PatientRepository patients;
    @Autowired private DoctorRepository doctors;
    @Autowired private SpecialtyRepository specialties;
    @Autowired private SlotRepository slots;
    @Autowired private AppointmentRepository appointments;
    @Autowired private AppointmentStatusHistoryRepository histories;
    @Autowired private VisitRepository visits;
    @Autowired private QueueTicketRepository tickets;
    @Autowired private JdbcTemplate jdbc;

    private User user(Role role) {
        return users.saveAndFlush(User.builder()
                .email("clinical-" + UUID.randomUUID() + "@example.invalid")
                .passwordHash("test-unused")
                .fullName("Test " + role)
                .phone("0901000000")
                .status(UserStatus.ACTIVE)
                .role(role)
                .build());
    }

    private Doctor doctor() {
        Specialty specialty = specialties.saveAndFlush(Specialty.builder()
                .name("Clinical-" + UUID.randomUUID().toString().substring(0, 8))
                .active(true)
                .build());
        return doctors.saveAndFlush(Doctor.builder()
                .user(user(Role.DOCTOR))
                .specialty(specialty)
                .active(true)
                .build());
    }

    private Appointment appointment(Doctor doctor, LocalDate date, LocalTime start,
                                    AppointmentStatus status) {
        User patientUser = user(Role.PATIENT);
        Patient patient = patients.saveAndFlush(Patient.builder().user(patientUser).build());
        Slot slot = slots.saveAndFlush(Slot.builder()
                .doctor(doctor).slotDate(date).startTime(start)
                .endTime(start.plusMinutes(20)).status(SlotStatus.BOOKED)
                .build());
        return appointments.saveAndFlush(Appointment.builder()
                .doctor(doctor).patient(patient).slot(slot)
                .status(status).reason("private reason")
                .bookedAt(Instant.now()).build());
    }

    private String token(User user) {
        return "Bearer " + jwtService.generateToken(user);
    }

    private String path(Appointment a) {
        return "/api/v2/reception/appointments/" + a.getId() + "/check-in";
    }

    @Test
    void receptionistCheckInAtomicallyCreatesVisitTicketAndHistory() throws Exception {
        Appointment a = appointment(doctor(), LocalDate.now(), LocalTime.of(10, 0), AppointmentStatus.CONFIRMED);
        User reception = user(Role.RECEPTIONIST);
        mvc.perform(patch(path(a)).header("Authorization", token(reception)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.appointmentId").value(a.getId()))
                .andExpect(jsonPath("$.appointmentStatus").value("ARRIVED"))
                .andExpect(jsonPath("$.queueNumber").value(1))
                .andExpect(jsonPath("$.visitId").isNumber())
                .andExpect(jsonPath("$.queueTicketId").isNumber());
        assertEquals(AppointmentStatus.ARRIVED, appointments.findById(a.getId()).orElseThrow().getStatus());
        Visit visit = visits.findByAppointmentId(a.getId()).orElseThrow();
        assertEquals(reception.getId(), visit.getCheckedInBy().getId());
        QueueTicket ticket = tickets.findByVisitId(visit.getId()).orElseThrow();
        assertEquals(1, ticket.getQueueNumber());
        assertEquals(QueueTicketStatus.WAITING, ticket.getStatus());
        assertTrue(histories.findByAppointmentIdOrderByChangedAtAsc(a.getId()).stream()
                .anyMatch(h -> h.getFromStatus() == AppointmentStatus.CONFIRMED &&
                        h.getToStatus() == AppointmentStatus.ARRIVED &&
                        h.getChangedBy().getId().equals(reception.getId())));
    }

    @Test
    void duplicateCheckInIsConflictAndDoesNotCreateAnotherVisit() throws Exception {
        Appointment a = appointment(doctor(), LocalDate.now(), LocalTime.of(10, 10), AppointmentStatus.CONFIRMED);
        String auth = token(user(Role.RECEPTIONIST));
        mvc.perform(patch(path(a)).header("Authorization", auth)).andExpect(status().isOk());
        mvc.perform(patch(path(a)).header("Authorization", auth)).andExpect(status().isConflict());
        assertEquals(1, visits.countByAppointmentId(a.getId()));
        assertEquals(1, histories.findByAppointmentIdOrderByChangedAtAsc(a.getId()).size());
    }

    @Test
    void pendingAppointmentCannotCheckIn() throws Exception {
        Appointment a = appointment(doctor(), LocalDate.now(), LocalTime.of(10, 0), AppointmentStatus.PENDING);
        mvc.perform(patch(path(a)).header("Authorization", token(user(Role.RECEPTIONIST))))
                .andExpect(status().isConflict());
        assertEquals(0, visits.countByAppointmentId(a.getId()));
        assertEquals(AppointmentStatus.PENDING, appointments.findById(a.getId()).orElseThrow().getStatus());
    }

    @Test
    void appointmentOnAnotherDateCannotCheckIn() throws Exception {
        Appointment a = appointment(doctor(), LocalDate.now().plusDays(1),
                LocalTime.of(10, 0), AppointmentStatus.CONFIRMED);
        mvc.perform(patch(path(a)).header("Authorization", token(user(Role.RECEPTIONIST))))
                .andExpect(status().isConflict());
        assertEquals(0, visits.countByAppointmentId(a.getId()));
    }

    @Test
    void missingAppointmentReturns404WithoutVisit() throws Exception {
        mvc.perform(patch("/api/v2/reception/appointments/{id}/check-in", Long.MAX_VALUE)
                        .header("Authorization", token(user(Role.RECEPTIONIST))))
                .andExpect(status().isNotFound());
    }

    @Test
    void otherRolesCannotUseReceptionCheckIn() throws Exception {
        Appointment a = appointment(doctor(), LocalDate.now(), LocalTime.of(10, 0), AppointmentStatus.CONFIRMED);
        for (Role role : new Role[]{Role.PATIENT, Role.DOCTOR, Role.ADMIN}) {
            mvc.perform(patch(path(a)).header("Authorization", token(user(role))))
                    .andExpect(status().isForbidden());
        }
        assertEquals(0, visits.countByAppointmentId(a.getId()));
    }

    @Test
    void unauthenticatedCannotCheckIn() throws Exception {
        Appointment a = appointment(doctor(), LocalDate.now(), LocalTime.of(10, 0), AppointmentStatus.CONFIRMED);
        mvc.perform(patch(path(a))).andExpect(status().is4xxClientError());
        assertEquals(0, visits.countByAppointmentId(a.getId()));
    }

    @Test
    @Timeout(80)
    void concurrentCheckInOfSameAppointmentCreatesExactlyOneVisit() throws Exception {
        Appointment a = appointment(doctor(), LocalDate.now(), LocalTime.of(10, 0), AppointmentStatus.CONFIRMED);
        String auth = token(user(Role.RECEPTIONIST));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Callable<Integer> job = () -> {
                ready.countDown();
                if (!start.await(20, TimeUnit.SECONDS)) throw new IllegalStateException("start timeout");
                return mvc.perform(patch(path(a)).header("Authorization", auth)).andReturn().getResponse().getStatus();
            };
            Future<Integer> f1 = pool.submit(job);
            Future<Integer> f2 = pool.submit(job);
            assertTrue(ready.await(15, TimeUnit.SECONDS));
            start.countDown();
            assertEquals(java.util.Set.of(200, 409), java.util.Set.of(f1.get(40, TimeUnit.SECONDS),
                    f2.get(40, TimeUnit.SECONDS)));
            assertEquals(1, visits.countByAppointmentId(a.getId()));
            assertEquals(1, histories.findByAppointmentIdOrderByChangedAtAsc(a.getId()).size());
        } finally {
            start.countDown();
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    @Test
    @Timeout(80)
    void concurrentDifferentAppointmentsGetDifferentQueueNumbers() throws Exception {
        Doctor d = doctor();
        Appointment first = appointment(d, LocalDate.now(), LocalTime.of(10, 0), AppointmentStatus.CONFIRMED);
        Appointment second = appointment(d, LocalDate.now(), LocalTime.of(10, 30), AppointmentStatus.CONFIRMED);
        String auth = token(user(Role.RECEPTIONIST));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Integer> f1 = pool.submit(() -> {
                ready.countDown();
                if (!start.await(20, TimeUnit.SECONDS)) throw new IllegalStateException("start timeout");
                return mvc.perform(patch(path(first)).header("Authorization", auth)).andReturn().getResponse().getStatus();
            });
            Future<Integer> f2 = pool.submit(() -> {
                ready.countDown();
                if (!start.await(20, TimeUnit.SECONDS)) throw new IllegalStateException("start timeout");
                return mvc.perform(patch(path(second)).header("Authorization", auth)).andReturn().getResponse().getStatus();
            });
            assertTrue(ready.await(15, TimeUnit.SECONDS));
            start.countDown();
            assertEquals(200, f1.get(40, TimeUnit.SECONDS));
            assertEquals(200, f2.get(40, TimeUnit.SECONDS));
            QueueTicket t1 = tickets.findByVisitId(visits.findByAppointmentId(first.getId()).orElseThrow().getId())
                    .orElseThrow();
            QueueTicket t2 = tickets.findByVisitId(visits.findByAppointmentId(second.getId()).orElseThrow().getId())
                    .orElseThrow();
            assertEquals(java.util.Set.of(1, 2), java.util.Set.of(t1.getQueueNumber(), t2.getQueueNumber()));
            Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM queue_tickets WHERE doctor_id = ? AND queue_date = ?",
                    Integer.class, d.getId(), LocalDate.now());
            assertEquals(2, count);
        } finally {
            start.countDown();
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    @Test
    void legacyDoctorCheckInAlsoCreatesVisitAndQueueTicket() throws Exception {
        Doctor d = doctor();
        Appointment a = appointment(d, LocalDate.now(), LocalTime.of(10, 0), AppointmentStatus.CONFIRMED);
        mvc.perform(patch("/api/doctor/appointments/{id}/check-in", a.getId())
                        .header("Authorization", token(d.getUser())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ARRIVED"));
        Visit visit = visits.findByAppointmentId(a.getId()).orElseThrow();
        QueueTicket ticket = tickets.findByVisitId(visit.getId()).orElseThrow();
        assertEquals(1, ticket.getQueueNumber());
        assertEquals(d.getUser().getId(), visit.getCheckedInBy().getId());
    }
}
