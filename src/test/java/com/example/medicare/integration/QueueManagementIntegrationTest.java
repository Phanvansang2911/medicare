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
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** MySQL-only integration tests. Run exclusively against disposable medicare_test. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://localhost:3306/medicare_test?useSSL=false&serverTimezone=Asia/Ho_Chi_Minh&allowPublicKeyRetrieval=true",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "medicare.jwt.secret=medicare-sprint2-queue-test-secret-DO-NOT-DEPLOY",
        "medicare.booking.checkin-minutes-before=1440"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class QueueManagementIntegrationTest {
    @Autowired private MockMvc mvc;
    @Autowired private JwtService jwtService;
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
                .email("queue-" + UUID.randomUUID() + "@example.invalid")
                .passwordHash("unused")
                .fullName("Queue " + role)
                .phone("0901234567")
                .status(UserStatus.ACTIVE)
                .role(role)
                .build());
    }

    private Doctor doctor() {
        Specialty specialty = specialties.saveAndFlush(Specialty.builder()
                .name("Queue-" + UUID.randomUUID().toString().substring(0, 8))
                .active(true).build());
        return doctors.saveAndFlush(Doctor.builder()
                .user(user(Role.DOCTOR))
                .specialty(specialty)
                .active(true).build());
    }

    private Appointment appointment(Doctor doctor, LocalTime start) {
        User patientUser = user(Role.PATIENT);
        Patient patient = patients.saveAndFlush(Patient.builder().user(patientUser).build());
        Slot slot = slots.saveAndFlush(Slot.builder()
                .doctor(doctor).slotDate(LocalDate.now()).startTime(start)
                .endTime(start.plusMinutes(20)).status(SlotStatus.BOOKED).build());
        return appointments.saveAndFlush(Appointment.builder()
                .doctor(doctor).patient(patient).slot(slot)
                .status(AppointmentStatus.CONFIRMED).reason("secret consultation reason")
                .bookedAt(Instant.now()).build());
    }

    private String token(User user) {
        return "Bearer " + jwtService.generateToken(user);
    }

    private QueueTicket checkIn(Appointment appointment, User receptionist) throws Exception {
        mvc.perform(patch("/api/v2/reception/appointments/{id}/check-in", appointment.getId())
                        .header("Authorization", token(receptionist)))
                .andExpect(status().isOk());
        Visit visit = visits.findByAppointmentId(appointment.getId()).orElseThrow();
        return tickets.findByVisitId(visit.getId()).orElseThrow();
    }

    private String receptionPath(Doctor doctor) {
        return "/api/v2/reception/queue?doctorId=" + doctor.getId() + "&date=" + LocalDate.now();
    }

    private String doctorPath() {
        return "/api/v2/doctor/queue?date=" + LocalDate.now();
    }

    private static final String CALL = "/api/v2/doctor/queue/call-next";

    @Test
    void receptionistSeesOrderedQueueOnlyForSelectedDoctor() throws Exception {
        Doctor firstDoctor = doctor();
        Doctor secondDoctor = doctor();
        User receptionist = user(Role.RECEPTIONIST);
        QueueTicket first = checkIn(appointment(firstDoctor, LocalTime.of(8, 0)), receptionist);
        QueueTicket second = checkIn(appointment(firstDoctor, LocalTime.of(8, 30)), receptionist);
        checkIn(appointment(secondDoctor, LocalTime.of(9, 0)), receptionist);
        mvc.perform(get(receptionPath(firstDoctor)).header("Authorization", token(receptionist)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].ticketId").value(first.getId()))
                .andExpect(jsonPath("$.content[1].ticketId").value(second.getId()))
                .andExpect(jsonPath("$.content[0].queueNumber").value(1))
                .andExpect(jsonPath("$.content[1].queueNumber").value(2))
                .andExpect(jsonPath("$.content[0].queueStatus").value("WAITING"))
                .andExpect(jsonPath("$.content[0].visitStatus").value("WAITING"));
    }

    @Test
    void doctorSeesOnlyOwnQueueAndNoPrivateMedicalReasons() throws Exception {
        Doctor owner = doctor();
        Doctor another = doctor();
        User receptionist = user(Role.RECEPTIONIST);
        checkIn(appointment(owner, LocalTime.of(8, 0)), receptionist);
        checkIn(appointment(another, LocalTime.of(8, 30)), receptionist);
        var result = mvc.perform(get(doctorPath()).header("Authorization", token(owner.getUser())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].doctorId").value(owner.getId()))
                .andExpect(jsonPath("$.content[0].patientName").isString())
                .andReturn();
        assertFalse(result.getResponse().getContentAsString().contains("secret consultation reason"));
    }

    @Test
    void doctorCallsEarliestWaitingTicketAndVisitRemainsWaiting() throws Exception {
        Doctor doctor = doctor();
        User receptionist = user(Role.RECEPTIONIST);
        QueueTicket first = checkIn(appointment(doctor, LocalTime.of(8, 0)), receptionist);
        checkIn(appointment(doctor, LocalTime.of(8, 30)), receptionist);
        mvc.perform(post(CALL).header("Authorization", token(doctor.getUser())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ticketId").value(first.getId()))
                .andExpect(jsonPath("$.queueNumber").value(1))
                .andExpect(jsonPath("$.queueStatus").value("CALLED"))
                .andExpect(jsonPath("$.visitStatus").value("WAITING"));
        assertEquals(QueueTicketStatus.CALLED, tickets.findById(first.getId()).orElseThrow().getStatus());
        assertEquals(VisitStatus.WAITING, visits.findById(first.getVisit().getId()).orElseThrow().getStatus());
    }

    @Test
    void doctorCannotCallAnotherPatientWhileCalledTicketIsActive() throws Exception {
        Doctor doctor = doctor();
        User receptionist = user(Role.RECEPTIONIST);
        QueueTicket first = checkIn(appointment(doctor, LocalTime.of(8, 0)), receptionist);
        QueueTicket second = checkIn(appointment(doctor, LocalTime.of(8, 30)), receptionist);
        String auth = token(doctor.getUser());
        mvc.perform(post(CALL).header("Authorization", auth)).andExpect(status().isOk());
        mvc.perform(post(CALL).header("Authorization", auth)).andExpect(status().isConflict());
        assertEquals(QueueTicketStatus.CALLED, tickets.findById(first.getId()).orElseThrow().getStatus());
        assertEquals(QueueTicketStatus.WAITING, tickets.findById(second.getId()).orElseThrow().getStatus());
    }

    @Test
    void doctorWithoutQueueCannotCallNext() throws Exception {
        Doctor doctor = doctor();
        mvc.perform(post(CALL).header("Authorization", token(doctor.getUser())))
                .andExpect(status().isConflict());
    }

    @Test
    void doctorCannotCallTicketBelongingToAnotherDoctor() throws Exception {
        Doctor owner = doctor();
        Doctor outsider = doctor();
        User receptionist = user(Role.RECEPTIONIST);
        QueueTicket ticket = checkIn(appointment(owner, LocalTime.of(8, 0)), receptionist);
        mvc.perform(post(CALL).header("Authorization", token(outsider.getUser())))
                .andExpect(status().isConflict());
        assertEquals(QueueTicketStatus.WAITING, tickets.findById(ticket.getId()).orElseThrow().getStatus());
    }

    @Test
    void receptionAndDoctorQueueEndpointsEnforceRoles() throws Exception {
        Doctor doctor = doctor();
        for (Role role : new Role[]{Role.PATIENT, Role.DOCTOR, Role.ADMIN}) {
            mvc.perform(get(receptionPath(doctor)).header("Authorization", token(user(role))))
                    .andExpect(status().isForbidden());
        }
        for (Role role : new Role[]{Role.PATIENT, Role.RECEPTIONIST, Role.ADMIN}) {
            String auth = token(user(role));
            mvc.perform(get(doctorPath()).header("Authorization", auth))
                    .andExpect(status().isForbidden());
            mvc.perform(post(CALL).header("Authorization", auth))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void anonymousCannotAccessQueueEndpoints() throws Exception {
        Doctor doctor = doctor();
        mvc.perform(get(receptionPath(doctor))).andExpect(status().is4xxClientError());
        mvc.perform(get(doctorPath())).andExpect(status().is4xxClientError());
        mvc.perform(post(CALL)).andExpect(status().is4xxClientError());
    }

    @Test
    void paginationAndInvalidFiltersReturnHttp400() throws Exception {
        User receptionist = user(Role.RECEPTIONIST);
        Doctor doctor = doctor();
        String auth = token(receptionist);
        mvc.perform(get(receptionPath(doctor) + "&size=101").header("Authorization", auth))
                .andExpect(status().isBadRequest());
        mvc.perform(get(receptionPath(doctor) + "&page=-1").header("Authorization", auth))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v2/reception/queue?doctorId=0&date=" + LocalDate.now())
                        .header("Authorization", auth))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v2/reception/queue?doctorId=" + doctor.getId() + "&date=invalid")
                        .header("Authorization", auth))
                .andExpect(status().isBadRequest());
        mvc.perform(get(receptionPath(doctor) + "&status=INVALID")
                        .header("Authorization", auth))
                .andExpect(status().isBadRequest());
    }

    @Test
    void receptionistCanFilterCalledTickets() throws Exception {
        Doctor doctor = doctor();
        User receptionist = user(Role.RECEPTIONIST);
        checkIn(appointment(doctor, LocalTime.of(8, 0)), receptionist);
        checkIn(appointment(doctor, LocalTime.of(8, 30)), receptionist);
        mvc.perform(post(CALL).header("Authorization", token(doctor.getUser())))
                .andExpect(status().isOk());
        mvc.perform(get(receptionPath(doctor) + "&status=CALLED")
                        .header("Authorization", token(receptionist)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].queueNumber").value(1));
    }

    @Test
    void differentDoctorsCanIndependentlyCallTheirPatients() throws Exception {
        Doctor first = doctor();
        Doctor second = doctor();
        User receptionist = user(Role.RECEPTIONIST);
        QueueTicket t1 = checkIn(appointment(first, LocalTime.of(8, 0)), receptionist);
        QueueTicket t2 = checkIn(appointment(second, LocalTime.of(8, 0)), receptionist);
        mvc.perform(post(CALL).header("Authorization", token(first.getUser())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ticketId").value(t1.getId()));
        mvc.perform(post(CALL).header("Authorization", token(second.getUser())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ticketId").value(t2.getId()));
    }

    @Test
    @Timeout(80)
    void concurrentCallsForSameDoctorSelectExactlyOneTicket() throws Exception {
        Doctor doctor = doctor();
        User receptionist = user(Role.RECEPTIONIST);
        QueueTicket first = checkIn(appointment(doctor, LocalTime.of(8, 0)), receptionist);
        QueueTicket second = checkIn(appointment(doctor, LocalTime.of(8, 30)), receptionist);
        String auth = token(doctor.getUser());
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Callable<Integer> task = () -> {
                ready.countDown();
                if (!start.await(20, TimeUnit.SECONDS)) throw new IllegalStateException("Start timed out");
                return mvc.perform(post(CALL).header("Authorization", auth))
                        .andReturn().getResponse().getStatus();
            };
            Future<Integer> a = pool.submit(task);
            Future<Integer> b = pool.submit(task);
            assertTrue(ready.await(15, TimeUnit.SECONDS));
            start.countDown();
            assertEquals(Set.of(200, 409), Set.of(a.get(40, TimeUnit.SECONDS),
                    b.get(40, TimeUnit.SECONDS)));
            assertEquals(QueueTicketStatus.CALLED, tickets.findById(first.getId()).orElseThrow().getStatus());
            assertEquals(QueueTicketStatus.WAITING, tickets.findById(second.getId()).orElseThrow().getStatus());
            Integer count = jdbc.queryForObject("""
                    SELECT COUNT(*) FROM queue_tickets
                    WHERE doctor_id = ? AND queue_date = ? AND status = 'CALLED'
                    """, Integer.class, doctor.getId(), LocalDate.now());
            assertEquals(Integer.valueOf(1), count);
        } finally {
            start.countDown();
            pool.shutdownNow();
            pool.awaitTermination(10, TimeUnit.SECONDS);
        }
    }
}
