package com.example.medicare.integration;

import com.example.medicare.entity.Appointment;
import com.example.medicare.entity.Doctor;
import com.example.medicare.entity.Patient;
import com.example.medicare.entity.Slot;
import com.example.medicare.entity.Specialty;
import com.example.medicare.entity.User;
import com.example.medicare.enums.AppointmentStatus;
import com.example.medicare.enums.Role;
import com.example.medicare.enums.SlotStatus;
import com.example.medicare.enums.UserStatus;
import com.example.medicare.repository.AppointmentRepository;
import com.example.medicare.repository.DoctorRepository;
import com.example.medicare.repository.PatientRepository;
import com.example.medicare.repository.SlotRepository;
import com.example.medicare.repository.SpecialtyRepository;
import com.example.medicare.repository.UserRepository;
import com.example.medicare.security.JwtService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real MySQL integration tests. Disposable medicare_test is recreated with create-drop. */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:mysql://localhost:3306/medicare_test?useSSL=false&serverTimezone=Asia/Ho_Chi_Minh&allowPublicKeyRetrieval=true",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "medicare.jwt.secret=medicare-sprint2-test-only-secret-DO-NOT-DEPLOY"
})
@ActiveProfiles("test")
@AutoConfigureMockMvc
class ReceptionistDashboardIntegrationTest {
    @Autowired private MockMvc mvc;
    @Autowired private JwtService jwtService;
    @Autowired private UserRepository userRepository;
    @Autowired private PatientRepository patientRepository;
    @Autowired private DoctorRepository doctorRepository;
    @Autowired private SpecialtyRepository specialtyRepository;
    @Autowired private SlotRepository slotRepository;
    @Autowired private AppointmentRepository appointmentRepository;

    private static final AtomicInteger DAY_SEQUENCE = new AtomicInteger();

    private LocalDate uniqueDate() {
        return LocalDate.of(2030, 1, 1).plusDays(DAY_SEQUENCE.incrementAndGet());
    }

    private User user(Role role) {
        String suffix = UUID.randomUUID().toString().replace("-", "");
        return userRepository.saveAndFlush(User.builder()
                .email("reception-test-" + suffix + "@example.invalid")
                .passwordHash("not-a-login-password")
                .fullName("Test " + role)
                .phone("0901234567")
                .role(role)
                .status(UserStatus.ACTIVE)
                .build());
    }

    private User patient() {
        User u = user(Role.PATIENT);
        patientRepository.saveAndFlush(Patient.builder().user(u).build());
        return u;
    }

    private Doctor doctor() {
        User u = user(Role.DOCTOR);
        Specialty specialty = specialtyRepository.saveAndFlush(Specialty.builder()
                .name("Reception-" + UUID.randomUUID().toString().substring(0, 8))
                .active(true)
                .build());
        return doctorRepository.saveAndFlush(Doctor.builder()
                .user(u).specialty(specialty).active(true).build());
    }

    private Appointment appointment(Doctor doctor, User patientUser, LocalDate date,
                                    int hour, int minute, AppointmentStatus status) {
        LocalTime start = LocalTime.of(hour, minute);
        Slot slot = slotRepository.saveAndFlush(Slot.builder()
                .doctor(doctor).slotDate(date)
                .startTime(start).endTime(start.plusMinutes(30))
                .status(SlotStatus.BOOKED).build());
        Patient p = patientRepository.findByUserId(patientUser.getId()).orElseThrow();
        return appointmentRepository.saveAndFlush(Appointment.builder()
                .patient(p).doctor(doctor).slot(slot).status(status)
                .reason("PRIVATE REASON MUST NOT LEAK")
                .doctorNote("PRIVATE NOTE MUST NOT LEAK")
                .bookedAt(Instant.now()).build());
    }

    private String token(User user) {
        return "Bearer " + jwtService.generateToken(user);
    }

    @Test
    void receptionistCanViewDateAndOnlyMinimalIdentityFields() throws Exception {
        LocalDate date = uniqueDate();
        Doctor d = doctor();
        User patient = patient();
        Appointment a = appointment(d, patient, date, 9, 0, AppointmentStatus.CONFIRMED);
        User reception = user(Role.RECEPTIONIST);
        mvc.perform(get("/api/v2/reception/appointments")
                        .param("date", date.toString())
                        .header("Authorization", token(reception)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].appointmentId").value(a.getId()))
                .andExpect(jsonPath("$.content[0].patientName").value(patient.getFullName()))
                .andExpect(jsonPath("$.content[0].patientPhone").value("0901234567"))
                .andExpect(jsonPath("$.content[0].reason").doesNotExist())
                .andExpect(jsonPath("$.content[0].doctorNote").doesNotExist())
                .andExpect(jsonPath("$.content[0].patientEmail").doesNotExist());
    }

    @Test
    void receptionistCanFilterByAppointmentStatus() throws Exception {
        LocalDate date = uniqueDate();
        Doctor d = doctor();
        appointment(d, patient(), date, 9, 0, AppointmentStatus.PENDING);
        Appointment confirmed = appointment(d, patient(), date, 9, 30, AppointmentStatus.CONFIRMED);
        mvc.perform(get("/api/v2/reception/appointments")
                        .param("date", date.toString()).param("status", "CONFIRMED")
                        .header("Authorization", token(user(Role.RECEPTIONIST))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].appointmentId").value(confirmed.getId()));
    }

    @Test
    void receptionistCanFilterByDoctor() throws Exception {
        LocalDate date = uniqueDate();
        Doctor a = doctor();
        Doctor b = doctor();
        Appointment wanted = appointment(a, patient(), date, 10, 0, AppointmentStatus.CONFIRMED);
        appointment(b, patient(), date, 10, 0, AppointmentStatus.CONFIRMED);
        mvc.perform(get("/api/v2/reception/appointments")
                        .param("date", date.toString()).param("doctorId", a.getId().toString())
                        .header("Authorization", token(user(Role.RECEPTIONIST))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(1))
                .andExpect(jsonPath("$.content[0].appointmentId").value(wanted.getId()));
    }

    @Test
    void receptionistGetsStableTimeOrderAndPagination() throws Exception {
        LocalDate date = uniqueDate();
        Doctor d = doctor();
        appointment(d, patient(), date, 11, 0, AppointmentStatus.PENDING);
        Appointment early = appointment(d, patient(), date, 9, 0, AppointmentStatus.CONFIRMED);
        User receptionist = user(Role.RECEPTIONIST);
        mvc.perform(get("/api/v2/reception/appointments")
                        .param("date", date.toString()).param("page", "0").param("size", "1")
                        .header("Authorization", token(receptionist)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].appointmentId").value(early.getId()));
        mvc.perform(get("/api/v2/reception/appointments")
                        .param("date", date.toString()).param("page", "1").param("size", "1")
                        .header("Authorization", token(receptionist)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalElements").value(2))
                .andExpect(jsonPath("$.number").value(1));
    }

    @Test
    void detailIsAccessibleToReceptionistAndMissingIdReturns404() throws Exception {
        LocalDate date = uniqueDate();
        Appointment a = appointment(doctor(), patient(), date, 9, 0, AppointmentStatus.CONFIRMED);
        User reception = user(Role.RECEPTIONIST);
        mvc.perform(get("/api/v2/reception/appointments/{id}", a.getId())
                        .header("Authorization", token(reception)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.appointmentId").value(a.getId()))
                .andExpect(jsonPath("$.doctorNote").doesNotExist());
        mvc.perform(get("/api/v2/reception/appointments/{id}", Long.MAX_VALUE)
                        .header("Authorization", token(reception)))
                .andExpect(status().isNotFound());
    }

    @Test
    void patientDoctorAndAdminCannotReadReceptionEndpoints() throws Exception {
        LocalDate date = uniqueDate();
        Appointment a = appointment(doctor(), patient(), date, 9, 0, AppointmentStatus.CONFIRMED);
        for (Role role : new Role[] { Role.PATIENT, Role.DOCTOR, Role.ADMIN }) {
            User wrong = user(role);
            mvc.perform(get("/api/v2/reception/appointments")
                            .param("date", date.toString())
                            .header("Authorization", token(wrong)))
                    .andExpect(status().isForbidden());
            mvc.perform(get("/api/v2/reception/appointments/{id}", a.getId())
                            .header("Authorization", token(wrong)))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void unauthenticatedRequestsCannotReadReceptionData() throws Exception {
        LocalDate date = uniqueDate();
        mvc.perform(get("/api/v2/reception/appointments")
                        .param("date", date.toString()))
                .andExpect(status().is4xxClientError());
        mvc.perform(get("/api/v2/reception/appointments/{id}", 1L))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void receptionListRejectsUnsafePaginationAndMalformedFilters() throws Exception {
        LocalDate date = uniqueDate();
        User reception = user(Role.RECEPTIONIST);
        for (String size : new String[] {"0", "101", "-1"}) {
            mvc.perform(get("/api/v2/reception/appointments")
                            .param("date", date.toString()).param("size", size)
                            .header("Authorization", token(reception)))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(get("/api/v2/reception/appointments")
                        .param("date", date.toString()).param("page", "-1")
                        .header("Authorization", token(reception)))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v2/reception/appointments")
                        .param("date", date.toString()).param("doctorId", "-1")
                        .header("Authorization", token(reception)))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v2/reception/appointments")
                        .param("date", "invalid-date")
                        .header("Authorization", token(reception)))
                .andExpect(status().isBadRequest());
    }
}
