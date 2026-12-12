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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Uses MySQL and disposable medicare_test. Never point this test at a valuable DB. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://localhost:3306/medicare_test?useSSL=false&serverTimezone=Asia/Ho_Chi_Minh&allowPublicKeyRetrieval=true",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "medicare.jwt.secret=medicare-sprint2-doctor-workflow-test-secret-DO-NOT-DEPLOY",
        "medicare.booking.checkin-minutes-before=1440"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class DoctorVisitWorkflowIntegrationTest {
    @Autowired private MockMvc mvc;
    @Autowired private JwtService jwt;
    @Autowired private UserRepository users;
    @Autowired private PatientRepository patients;
    @Autowired private DoctorRepository doctors;
    @Autowired private SpecialtyRepository specialties;
    @Autowired private SlotRepository slots;
    @Autowired private AppointmentRepository appointments;
    @Autowired private VisitRepository visits;
    @Autowired private QueueTicketRepository tickets;
    @Autowired private JdbcTemplate jdbc;

    private User user(Role role) {
        return users.saveAndFlush(User.builder()
                .email("clinical-" + UUID.randomUUID() + "@example.invalid")
                .fullName("Clinical " + role)
                .passwordHash("unused")
                .phone("0912345678")
                .status(UserStatus.ACTIVE).role(role).build());
    }

    private Doctor doctor() {
        Specialty speciality = specialties.saveAndFlush(Specialty.builder()
                .name("DoctorWorkflow-" + UUID.randomUUID().toString().substring(0, 8))
                .active(true).build());
        return doctors.saveAndFlush(Doctor.builder().user(user(Role.DOCTOR))
                .specialty(speciality).active(true).build());
    }

    private Appointment appointment(Doctor doctor, LocalTime time) {
        Patient patient = patients.saveAndFlush(Patient.builder()
                .user(user(Role.PATIENT)).build());
        Slot slot = slots.saveAndFlush(Slot.builder()
                .doctor(doctor).slotDate(LocalDate.now())
                .startTime(time).endTime(time.plusMinutes(20))
                .status(SlotStatus.BOOKED).build());
        return appointments.saveAndFlush(Appointment.builder()
                .doctor(doctor).patient(patient).slot(slot)
                .status(AppointmentStatus.CONFIRMED).reason("private medical reason")
                .bookedAt(Instant.now()).build());
    }

    private String auth(User user) { return "Bearer " + jwt.generateToken(user); }

    private String startUrl(Long visitId) {
        return "/api/v2/doctor/visits/" + visitId + "/start";
    }

    private String finishUrl(Long visitId) {
        return "/api/v2/doctor/visits/" + visitId + "/complete";
    }

    private void checkIn(Appointment appointment, User reception) throws Exception {
        mvc.perform(patch("/api/v2/reception/appointments/{id}/check-in", appointment.getId())
                        .header("Authorization", auth(reception)))
                .andExpect(status().isOk());
    }

    private record Scenario(Doctor doctor, Appointment appointment, Visit visit, QueueTicket ticket) { }

    private Scenario checkedIn(Doctor doctor, LocalTime time, User receptionist) throws Exception {
        Appointment appointment = appointment(doctor, time);
        checkIn(appointment, receptionist);
        Visit visit = visits.findByAppointmentId(appointment.getId()).orElseThrow();
        QueueTicket ticket = tickets.findByVisitId(visit.getId()).orElseThrow();
        return new Scenario(doctor, appointment, visit, ticket);
    }

    private Scenario called(Doctor doctor, LocalTime time, User receptionist) throws Exception {
        Scenario s = checkedIn(doctor, time, receptionist);
        mvc.perform(post("/api/v2/doctor/queue/call-next")
                        .header("Authorization", auth(doctor.getUser())))
                .andExpect(status().isOk());
        return s;
    }

    private void start(Scenario s) throws Exception {
        mvc.perform(patch(startUrl(s.visit().getId()))
                        .header("Authorization", auth(s.doctor().getUser())))
                .andExpect(status().isOk());
    }

    private void finish(Scenario s, String note) throws Exception {
        mvc.perform(patch(finishUrl(s.visit().getId()))
                        .header("Authorization", auth(s.doctor().getUser()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"doctorNote\":\"" + note + "\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void doctorStartsCalledVisitAndSynchronizesQueue() throws Exception {
        Doctor doctor = doctor();
        Scenario s = called(doctor, LocalTime.of(8, 0), user(Role.RECEPTIONIST));
        mvc.perform(patch(startUrl(s.visit().getId()))
                        .header("Authorization", auth(doctor.getUser())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.visitStatus").value("IN_PROGRESS"))
                .andExpect(jsonPath("$.queueStatus").value("SERVING"))
                .andExpect(jsonPath("$.appointmentStatus").value("ARRIVED"))
                .andExpect(jsonPath("$.startedAt").exists());
        assertEquals(VisitStatus.IN_PROGRESS, visits.findById(s.visit().getId()).orElseThrow().getStatus());
        assertEquals(QueueTicketStatus.SERVING, tickets.findById(s.ticket().getId()).orElseThrow().getStatus());
    }

    @Test
    void completingVisitUpdatesVisitQueueAppointmentHistoryAndNote() throws Exception {
        Doctor doctor = doctor();
        Scenario s = called(doctor, LocalTime.of(8, 20), user(Role.RECEPTIONIST));
        start(s);
        mvc.perform(patch(finishUrl(s.visit().getId()))
                        .header("Authorization", auth(doctor.getUser()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"doctorNote\":\"Exam finished\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.visitStatus").value("COMPLETED"))
                .andExpect(jsonPath("$.queueStatus").value("DONE"))
                .andExpect(jsonPath("$.appointmentStatus").value("COMPLETED"))
                .andExpect(jsonPath("$.doctorNote").value("Exam finished"));
        assertEquals("Exam finished", visits.findById(s.visit().getId()).orElseThrow().getDoctorNote());
        assertNotNull(visits.findById(s.visit().getId()).orElseThrow().getCompletedAt());
        assertEquals(AppointmentStatus.COMPLETED,
                appointments.findById(s.appointment().getId()).orElseThrow().getStatus());
        assertEquals("Exam finished",
                appointments.findById(s.appointment().getId()).orElseThrow().getDoctorNote());
        assertEquals(QueueTicketStatus.DONE, tickets.findById(s.ticket().getId()).orElseThrow().getStatus());
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM appointment_status_history
                WHERE appointment_id = ? AND to_status = 'COMPLETED'
                """, Long.class, s.appointment().getId());
        assertEquals(Long.valueOf(1L), count);
    }

    @Test
    void cannotStartWaitingVisitBeforeCallNext() throws Exception {
        Doctor doctor = doctor();
        Scenario s = checkedIn(doctor, LocalTime.of(9, 0), user(Role.RECEPTIONIST));
        mvc.perform(patch(startUrl(s.visit().getId()))
                        .header("Authorization", auth(doctor.getUser())))
                .andExpect(status().isConflict());
        assertEquals(VisitStatus.WAITING, visits.findById(s.visit().getId()).orElseThrow().getStatus());
    }

    @Test
    void cannotCompleteWithoutStartingConsultation() throws Exception {
        Doctor doctor = doctor();
        Scenario s = called(doctor, LocalTime.of(9, 20), user(Role.RECEPTIONIST));
        mvc.perform(patch(finishUrl(s.visit().getId()))
                        .header("Authorization", auth(doctor.getUser()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"doctorNote\":\"too early\"}"))
                .andExpect(status().isConflict());
        assertEquals(QueueTicketStatus.CALLED, tickets.findById(s.ticket().getId()).orElseThrow().getStatus());
    }

    @Test
    void doctorCannotOperateOnAnotherDoctorsVisit() throws Exception {
        Doctor owner = doctor();
        Doctor outsider = doctor();
        Scenario s = called(owner, LocalTime.of(9, 40), user(Role.RECEPTIONIST));
        mvc.perform(patch(startUrl(s.visit().getId()))
                        .header("Authorization", auth(outsider.getUser())))
                .andExpect(status().is4xxClientError());
        assertEquals(VisitStatus.WAITING, visits.findById(s.visit().getId()).orElseThrow().getStatus());
    }

    @Test
    void nonDoctorRolesCannotUseVisitWorkflow() throws Exception {
        Doctor doctor = doctor();
        Scenario s = called(doctor, LocalTime.of(10, 0), user(Role.RECEPTIONIST));
        for (Role role : new Role[]{Role.RECEPTIONIST, Role.PATIENT, Role.ADMIN}) {
            String bearer = auth(user(role));
            mvc.perform(patch(startUrl(s.visit().getId())).header("Authorization", bearer))
                    .andExpect(status().isForbidden());
            mvc.perform(patch(finishUrl(s.visit().getId()))
                            .header("Authorization", bearer)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"doctorNote\":\"note\"}"))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void duplicateStartReturnsConflictWithoutChangingStatus() throws Exception {
        Doctor doctor = doctor();
        Scenario s = called(doctor, LocalTime.of(10, 20), user(Role.RECEPTIONIST));
        start(s);
        mvc.perform(patch(startUrl(s.visit().getId()))
                        .header("Authorization", auth(doctor.getUser())))
                .andExpect(status().isConflict());
        assertEquals(VisitStatus.IN_PROGRESS, visits.findById(s.visit().getId()).orElseThrow().getStatus());
    }

    @Test
    void duplicateCompletionReturnsConflictWithoutSecondHistory() throws Exception {
        Doctor doctor = doctor();
        Scenario s = called(doctor, LocalTime.of(10, 40), user(Role.RECEPTIONIST));
        start(s);
        finish(s, "first completion");
        mvc.perform(patch(finishUrl(s.visit().getId()))
                        .header("Authorization", auth(doctor.getUser()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"doctorNote\":\"second completion\"}"))
                .andExpect(status().isConflict());
        assertEquals("first completion", visits.findById(s.visit().getId()).orElseThrow().getDoctorNote());
        Long count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM appointment_status_history
                WHERE appointment_id = ? AND to_status = 'COMPLETED'
                """, Long.class, s.appointment().getId());
        assertEquals(Long.valueOf(1L), count);
    }

    @Test
    void legacyDoctorAppointmentCompletionAlsoFinishesVisitAndQueue() throws Exception {
        Doctor doctor = doctor();
        Scenario s = called(doctor, LocalTime.of(11, 0), user(Role.RECEPTIONIST));
        start(s);
        mvc.perform(patch("/api/doctor/appointments/{id}/complete", s.appointment().getId())
                        .header("Authorization", auth(doctor.getUser()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"doctorNote\":\"legacy finished\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        assertEquals(QueueTicketStatus.DONE, tickets.findById(s.ticket().getId()).orElseThrow().getStatus());
        assertEquals(VisitStatus.COMPLETED, visits.findById(s.visit().getId()).orElseThrow().getStatus());
    }

    @Test
    void doctorCanCallNextPatientAfterCompletingPreviousOne() throws Exception {
        Doctor doctor = doctor();
        User receptionist = user(Role.RECEPTIONIST);
        Scenario first = called(doctor, LocalTime.of(11, 20), receptionist);
        Scenario next = checkedIn(doctor, LocalTime.of(11, 40), receptionist);
        start(first);
        mvc.perform(post("/api/v2/doctor/queue/call-next")
                        .header("Authorization", auth(doctor.getUser())))
                .andExpect(status().isConflict());
        finish(first, "done");
        mvc.perform(post("/api/v2/doctor/queue/call-next")
                        .header("Authorization", auth(doctor.getUser())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketId").value(next.ticket().getId()));
    }

    @Test
    void invalidDoctorNoteRollsBackVisitAndQueueState() throws Exception {
        Doctor doctor = doctor();
        Scenario s = called(doctor, LocalTime.of(12, 0), user(Role.RECEPTIONIST));
        start(s);
        mvc.perform(patch(finishUrl(s.visit().getId()))
                        .header("Authorization", auth(doctor.getUser()))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"doctorNote\":\"  \"}"))
                .andExpect(status().isBadRequest());
        assertEquals(VisitStatus.IN_PROGRESS, visits.findById(s.visit().getId()).orElseThrow().getStatus());
        assertEquals(QueueTicketStatus.SERVING, tickets.findById(s.ticket().getId()).orElseThrow().getStatus());
        assertEquals(AppointmentStatus.ARRIVED,
                appointments.findById(s.appointment().getId()).orElseThrow().getStatus());
    }

    @Test
    @Timeout(80)
    void concurrentCompletionsProduceOneSuccessAndOneConflict() throws Exception {
        Doctor doctor = doctor();
        Scenario s = called(doctor, LocalTime.of(12, 20), user(Role.RECEPTIONIST));
        start(s);
        String bearer = auth(doctor.getUser());
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);
        try {
            Callable<Integer> action = () -> {
                ready.countDown();
                if (!go.await(20, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out");
                return mvc.perform(patch(finishUrl(s.visit().getId()))
                                .header("Authorization", bearer)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"doctorNote\":\"concurrent note\"}"))
                        .andReturn().getResponse().getStatus();
            };
            Future<Integer> one = pool.submit(action);
            Future<Integer> two = pool.submit(action);
            assertTrue(ready.await(20, TimeUnit.SECONDS));
            go.countDown();
            assertEquals(Set.of(200, 409), Set.of(one.get(40, TimeUnit.SECONDS),
                    two.get(40, TimeUnit.SECONDS)));
            assertEquals(VisitStatus.COMPLETED, visits.findById(s.visit().getId()).orElseThrow().getStatus());
            Long count = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM appointment_status_history
                    WHERE appointment_id = ? AND to_status = 'COMPLETED'
                    """, Long.class, s.appointment().getId());
            assertEquals(Long.valueOf(1L), count);
        } finally {
            go.countDown();
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }
}
