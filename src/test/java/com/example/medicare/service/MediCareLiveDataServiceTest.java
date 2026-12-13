package com.example.medicare.service;
import com.example.medicare.config.BookingProperties;
import com.example.medicare.dto.DoctorResponse;
import com.example.medicare.dto.SpecialtyResponse;
import com.example.medicare.entity.Slot;
import com.example.medicare.entity.User;
import com.example.medicare.enums.Role;
import com.example.medicare.enums.SlotStatus;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.AppointmentRepository;
import com.example.medicare.repository.PatientRepository;
import com.example.medicare.repository.SlotRepository;
import com.example.medicare.security.CurrentUserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class MediCareLiveDataServiceTest {
    private SpecialtyService specialties;
    private DoctorService doctors;
    private SlotRepository slots;
    private AppointmentRepository appointments;
    private PatientRepository patients;
    private CurrentUserService currentUser;
    private MediCareLiveDataService service;
    @BeforeEach
    void setup() {
        specialties = mock(SpecialtyService.class);
        doctors = mock(DoctorService.class);
        slots = mock(SlotRepository.class);
        appointments = mock(AppointmentRepository.class);
        patients = mock(PatientRepository.class);
        currentUser = mock(CurrentUserService.class);
        service = new MediCareLiveDataService(
                specialties,
                doctors,
                slots,
                appointments,
                patients,
                currentUser,
                new BookingProperties()
        );
    }
    private SpecialtyResponse cardiology() {
        return new SpecialtyResponse(
                1L, "Tim mạch", "", true
        );
    }
    private DoctorResponse doctor() {
        return new DoctorResponse(
                10L,
                100L,
                "Bác sĩ kiểm thử",
                "private@example.com",
                "0901234567",
                1L,
                "Tim mạch",
                "BS",
                "",
                true
        );
    }
    @Test
    void returnsActualSpecialties() {
        when(specialties.listAll()).thenReturn(
                List.of(cardiology())
        );
        var response = service.answer("Có những chuyên khoa nào?");
        assertEquals("LIVE_DATA", response.answerType());
        assertTrue(response.answer().contains("Tim mạch"));
        assertTrue(response.answer().contains("1 chuyên khoa"));
        verify(specialties).listAll();
    }
    @Test
    void handlesEmptySpecialties() {
        when(specialties.listAll()).thenReturn(List.of());
        var response = service.answer("Danh sách chuyên khoa");
        assertTrue(response.answer().contains("chưa có chuyên khoa"));
    }
    @Test
    void filtersDoctorsBySpecialty() {
        when(specialties.listAll()).thenReturn(
                List.of(cardiology())
        );
        when(doctors.search(1L, null)).thenReturn(
                List.of(doctor())
        );
        var response = service.answer(
                "Chuyên khoa Tim mạch có bác sĩ nào?"
        );
        assertTrue(response.answer().contains("Bác sĩ kiểm thử"));
        verify(doctors).search(1L, null);
    }
    @Test
    void doesNotExposeDoctorContactDetails() {
        when(specialties.listAll()).thenReturn(
                List.of(cardiology())
        );
        when(doctors.search(null, null)).thenReturn(
                List.of(doctor())
        );
        var response = service.answer("Danh sách bác sĩ");
        assertFalse(response.answer().contains("private@example.com"));
        assertFalse(response.answer().contains("0901234567"));
    }
    @Test
    void handlesPatientWithoutProfileWithoutCreatingOne() {
        User user = mock(User.class);
        when(user.getId()).thenReturn(9L);
        when(user.getRole()).thenReturn(Role.PATIENT);
        when(currentUser.getCurrentUser()).thenReturn(user);
        when(patients.findByUserId(9L)).thenReturn(Optional.empty());
        var response = service.answer("Tôi có lịch khám nào?");
        assertEquals("LIVE_DATA", response.answerType());
        verify(patients).findByUserId(9L);
        verifyNoMoreInteractions(patients);
        verifyNoInteractions(appointments);
        verify(currentUser, never()).getCurrentPatient();
    }
    @Test
    void rejectsNonPatientPersonalHistory() {
        User user = mock(User.class);
        when(user.getRole()).thenReturn(Role.DOCTOR);
        when(currentUser.getCurrentUser()).thenReturn(user);
        assertThrows(
                BusinessException.class,
                () -> service.answer("Tôi có lịch khám nào?")
        );
        verifyNoInteractions(patients, appointments);
    }
    @Test
    void asksForDateWhenMissing() {
        var response = service.answer("Bác sĩ nào còn lịch trống?");
        assertEquals("CLARIFICATION", response.answerType());
        verifyNoInteractions(slots);
    }
    @Test
    void returnsAvailableSlotsForTomorrow() {
        LocalDate tomorrow = LocalDate.now().plusDays(1);
        Slot slot = Slot.builder()
                .slotDate(tomorrow)
                .startTime(LocalTime.of(9, 0))
                .endTime(LocalTime.of(9, 30))
                .status(SlotStatus.AVAILABLE)
                .build();
        when(specialties.listAll()).thenReturn(
                List.of(cardiology())
        );
        when(doctors.search(null, null)).thenReturn(
                List.of(doctor())
        );
        when(slots.findByDoctorIdAndSlotDateAndStatusOrderByStartTimeAsc(
                10L, tomorrow, SlotStatus.AVAILABLE
        )).thenReturn(List.of(slot));
        var response = service.answer(
                "Bác sĩ nào còn lịch trống ngày mai?"
        );
        assertEquals("LIVE_DATA", response.answerType());
        assertTrue(response.answer().contains("09:00"));
        assertTrue(response.answer().contains("09:30"));
    }
    @Test
    void preservesSpecialtyForDoctorFollowUp() {
        when(specialties.listAll()).thenReturn(
                List.of(cardiology())
        );
        when(doctors.search(1L, null)).thenReturn(
                List.of(doctor())
        );
        var context =
                new com.example.medicare.dto.AiConversationContext(
                        1L, null, null, "SPECIALTIES"
                );
        var response = service.answer(
                "Có những bác sĩ nào?", context
        );
        assertEquals("LIVE_DATA", response.answerType());
        assertEquals(1L, response.context().specialtyId());
        assertEquals("DOCTORS", response.context().topic());
        verify(doctors).search(1L, null);
    }
    @Test
    void rejectsStaleSpecialtyContext() {
        when(specialties.listAll()).thenReturn(
                List.of(cardiology())
        );
        var context =
                new com.example.medicare.dto.AiConversationContext(
                        999L, null, null, "SPECIALTIES"
                );
        var response = service.answer(
                "Có những bác sĩ nào?", context
        );
        assertEquals("CLARIFICATION", response.answerType());
        verifyNoInteractions(doctors);
    }
    @Test
    void confirmsExistingSpecialtyFromDatabase() {
        when(specialties.listAll()).thenReturn(
                List.of(cardiology())
        );
        var response = service.answer(
                "MediCare có chuyên khoa Tim mạch không?",
                com.example.medicare.dto.AiConversationContext.empty()
        );
        assertEquals("LIVE_DATA", response.answerType());
        assertEquals(1L, response.context().specialtyId());
        assertEquals("SPECIALTIES", response.context().topic());
    }    @Test
    void understandsShortSpecialtyQuestion() {
        when(specialties.listAll())
                .thenReturn(List.of(cardiology()));
        var response = service.answer("Có những khoa nào?");
        assertEquals("LIVE_DATA", response.answerType());
        assertTrue(response.answer().contains("Tim mạch"));
    }
    @Test
    void understandsSpecialtyLookupCommand() {
        when(specialties.listAll())
                .thenReturn(List.of(cardiology()));
        var response = service.answer("Tra cứu chuyên khoa");
        assertEquals("LIVE_DATA", response.answerType());
        assertTrue(response.answer().contains("Tim mạch"));
    }
    @Test
    void understandsShortSpecialtyQuestionWithContext() {
        when(specialties.listAll())
                .thenReturn(List.of(cardiology()));
        var response = service.answer(
                "Có những khoa nào?",
                com.example.medicare.dto.AiConversationContext.empty()
        );
        assertEquals("LIVE_DATA", response.answerType());
        assertTrue(response.answer().contains("Tim mạch"));
    }
    @Test
    void understandsSpecialtyLookupCommandWithContext() {
        when(specialties.listAll())
                .thenReturn(List.of(cardiology()));
        var response = service.answer(
                "Tra cứu chuyên khoa",
                com.example.medicare.dto.AiConversationContext.empty()
        );
        assertEquals("LIVE_DATA", response.answerType());
        assertTrue(response.answer().contains("Tim mạch"));
    }    @Test
    void findsPediatricDoctorsUsingReversedSpecialtyName() {
        var pediatric = new SpecialtyResponse(
                2L, "Nhi khoa", "", true
        );
        var pediatricDoctor = new DoctorResponse(
                20L, 200L,
                "Bác sĩ Nhi kiểm thử",
                null, null,
                2L, "Nhi khoa",
                "BS", "", true
        );
        when(specialties.listAll())
                .thenReturn(List.of(pediatric));
        when(doctors.search(2L, null))
                .thenReturn(List.of(pediatricDoctor));
        var response = service.answer(
                "Bác sĩ khoa Nhi",
                com.example.medicare.dto.AiConversationContext.empty()
        );
        assertEquals("LIVE_DATA", response.answerType());
        assertTrue(response.answer().contains(
                "Bác sĩ Nhi kiểm thử"
        ));
        verify(doctors).search(2L, null);
        verify(doctors, never()).search(null, null);
    }
    @Test
    void doesNotReturnAllDoctorsForUnknownSpecialty() {
        when(specialties.listAll()).thenReturn(
                List.of(cardiology())
        );
        var response = service.answer(
                "Bác sĩ khoa Không gian vũ trụ",
                com.example.medicare.dto.AiConversationContext.empty()
        );
        assertEquals("CLARIFICATION", response.answerType());
        verifyNoInteractions(doctors);
    }
    @Test
    void handlesSpecialtyWithoutDoctors() {
        when(specialties.listAll()).thenReturn(
                List.of(new SpecialtyResponse(
                        4L, "Tai mũi họng", "", true
                ))
        );
        when(doctors.search(4L, null))
                .thenReturn(List.of());
        var response = service.answer(
                "Bác sĩ khoa Tai mũi họng",
                com.example.medicare.dto.AiConversationContext.empty()
        );
        assertEquals("LIVE_DATA", response.answerType());
        assertTrue(response.answer().contains(
                "không tìm thấy bác sĩ"
        ));
        verify(doctors).search(4L, null);
        verify(doctors, never()).search(null, null);
    }    @Test
    void standaloneInternalMedicineUsesCorrectSpecialty() {
        var internal = new SpecialtyResponse(
                1L, "Nội tổng quát", "", true
        );
        var doctor = new DoctorResponse(
                10L, 100L,
                "Bác sĩ Nội kiểm thử",
                null, null,
                1L, "Nội tổng quát",
                "BS", "", true
        );
        when(specialties.listAll())
                .thenReturn(List.of(internal));
        when(doctors.search(1L, null))
                .thenReturn(List.of(doctor));
        var response =
                service.answerStandaloneSpecialty("Nội");
        assertNotNull(response);
        assertEquals("LIVE_DATA", response.answerType());
        assertTrue(response.answer().contains(
                "Bác sĩ Nội kiểm thử"
        ));
        assertNotNull(response.context());
        assertEquals(1L, response.context().specialtyId());
        verify(doctors).search(1L, null);
        verify(doctors, never()).search(null, null);
    }}