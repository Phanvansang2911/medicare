package com.example.medicare.service;
import com.example.medicare.config.BookingProperties;
import com.example.medicare.dto.AiChatResponse;
import com.example.medicare.dto.AiConversationContext;
import com.example.medicare.dto.AppointmentResponse;
import com.example.medicare.dto.DoctorResponse;
import com.example.medicare.dto.SpecialtyResponse;
import com.example.medicare.enums.AppointmentStatus;
import com.example.medicare.enums.SlotStatus;
import com.example.medicare.enums.Role;
import com.example.medicare.exception.BusinessException;
import com.example.medicare.repository.AppointmentRepository;
import com.example.medicare.repository.PatientRepository;
import com.example.medicare.repository.SlotRepository;
import com.example.medicare.security.CurrentUserService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MediCareLiveDataService {
    private final SpecialtyService specialtyService;
    private final DoctorService doctorService;
    private final SlotRepository slotRepository;
    private final AppointmentRepository appointmentRepository;
    private final PatientRepository patientRepository;
    private final CurrentUserService currentUserService;
    private final BookingProperties bookingProperties;
    private static final int MAX_RESULTS = 20;
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter TIME =
            DateTimeFormatter.ofPattern("HH:mm");
    public AiChatResponse answer(
            String question,
            AiConversationContext context
    ) {
        String q = normalize(question);
        if (has(q, "cua toi", "toi co lich",
                "toi da dat", "lich kham cua minh",
                "toi co bao nhieu lich", "lich cua minh")) {
            return answer(question);
        }
        var specialties = specialtyService.listAll();
        SpecialtyResponse explicitSpecialty =
                findSpecialty(q, specialties);
        if (explicitSpecialty == null
                && AiSpecialtyResolver.hasExplicitSpecialty(q)) {
            return clarification("""
                    Không xác định được chuyên khoa bạn yêu cầu.
                    Vui lòng kiểm tra tên chuyên khoa
                    hoặc hỏi "Danh sách chuyên khoa".
                    """);
        }
        Long specialtyId = explicitSpecialty == null
                ? null : explicitSpecialty.id();
        boolean resetScope = has(q,
                "tat ca", "toan bo", "toan he thong");
        boolean followUp = has(q,
                "con lich khong",
                "con lich trong",
                "lich trong",
                "khung gio",
                "co lich kham khong",
                "khoa do", "khoa nay", "bac si do",
                "bac si nay", "thi sao", "tiep theo")
                || q.matches("(hom nay|ngay mai|ngay kia)")
                || q.matches("(co nhung bac si nao|co bac si nao)");
        if (context != null
                && specialtyId == null
                && followUp
                && !resetScope) {
            specialtyId = context.specialtyId();
        }
        final Long requestedSpecialtyId = specialtyId;
        var selected = specialties.stream()
                .filter(item -> item.id().equals(requestedSpecialtyId))
                .findFirst()
                .orElse(null);
        if (requestedSpecialtyId != null && selected == null) {
            return clarification(
                    "Chuyên khoa trước đó không còn khả dụng. "
                    + "Bạn muốn chọn chuyên khoa nào?"
            );
        }
        String topic;
        if (has(q, "lich trong", "con lich", "khung gio",
                "gio trong", "lich kham hom nay",
                "lich kham ngay mai")) {
            topic = "SLOTS";
        } else if (has(q, "bac si")) {
            topic = "DOCTORS";
        } else if (has(q, "chuyen khoa") || AiQuestionNormalizer.isSpecialtyLookup(question)) {
            topic = "SPECIALTIES";
        } else if (followUp && context != null) {
            topic = context.topic();
        } else {
            return answer(question);
        }
        if (topic == null) {
            return clarification(
                    "Bạn muốn xem chuyên khoa, bác sĩ hay lịch trống?"
            );
        }
        LocalDate date;
        try {
            date = AiDateResolver.resolve(
                    question, LocalDate.now()
            );
        } catch (java.time.DateTimeException ex) {
            return clarification(
                    "Ngày khám không hợp lệ. Bạn vui lòng nhập lại."
            );
        }
        if (date == null && followUp && context != null) {
            date = context.date();
        }
        if ("SPECIALTIES".equals(topic)) {
            if (selected != null) {
                return reply(
                    "MediCare hiện có chuyên khoa **"
                    + selected.name() + "** đang hoạt động."
                ).withContext(new AiConversationContext(
                    selected.id(), null, null, "SPECIALTIES"
                ));
            }
            return specialties().withContext(
                    new AiConversationContext(
                            null, null, null, "SPECIALTIES"
                    )
            );
        }
        String effectiveQuestion = question;
        if (selected != null) {
            effectiveQuestion += " " + selected.name();
        }
        if ("DOCTORS".equals(topic)) {
            return doctors(normalize(effectiveQuestion))
                    .withContext(new AiConversationContext(
                            specialtyId, null, null, "DOCTORS"
                    ));
        }
        if ("SLOTS".equals(topic)) {
            if (date == null) {
                return clarification(
                    "Bạn muốn xem lịch trống vào ngày nào?"
                ).withContext(new AiConversationContext(
                    specialtyId, null, null, "SLOTS"
                ));
            }
            return availableSlots(
                    normalize(effectiveQuestion), date
            ).withContext(new AiConversationContext(
                    specialtyId, null, date, "SLOTS"
            ));
        }
        return clarification("Bạn vui lòng nói rõ yêu cầu tra cứu.");
    }
    public AiChatResponse answerStandaloneSpecialty(
            String question
    ) {
        var selected = AiSpecialtyResolver.resolveStandalone(
                question,
                specialtyService.listAll()
        );
        if (selected == null) {
            return null;
        }
        return answer(
                "bac si " + selected.name(),
                com.example.medicare.dto.AiConversationContext.empty()
        );
    }    public AiChatResponse answer(String question) {
        String q = normalize(question);
        if (has(q, "cua toi", "toi co lich", "toi da dat",
                "lich hen cua toi", "lich kham cua minh")) {
            return myAppointments(q);
        }
        if (has(q, "lich trong", "con lich", "khung gio",
                "gio trong", "lich kham hom nay",
                "lich kham ngay mai")) {
            return availableSlots(q);
        }
        if (has(q, "bac si")) {
            return doctors(q);
        }
        if (has(q, "chuyen khoa") || AiQuestionNormalizer.isSpecialtyLookup(question)) {
            return specialties();
        }
        return clarification("""
                Bạn muốn tra cứu chuyên khoa, bác sĩ,
                khung giờ còn trống hay lịch hẹn của mình?
                """);
    }
    private AiChatResponse specialties() {
        List<SpecialtyResponse> items = specialtyService.listAll();
        if (items.isEmpty()) {
            return reply("Hiện chưa có chuyên khoa đang hoạt động.");
        }
        StringBuilder result = new StringBuilder()
                .append("**Các chuyên khoa đang hoạt động tại MediCare**\n\n")
                .append("Tổng cộng: **")
                .append(items.size())
                .append(" chuyên khoa**.\n\n");
        items.stream().limit(MAX_RESULTS).forEach(item ->
                result.append("- ").append(item.name()).append("\n")
        );
        appendLimit(result, items.size());
        return reply(result.toString());
    }
    private AiChatResponse doctors(String question) {
        List<SpecialtyResponse> specialties = specialtyService.listAll();
        SpecialtyResponse selected = findSpecialty(question, specialties);
        if (selected == null
                && AiSpecialtyResolver.hasExplicitSpecialty(question)) {
            return clarification("""
                    Không xác định được chuyên khoa phù hợp.
                    Bạn vui lòng nhập tên một chuyên khoa cụ thể
                    hoặc hỏi "Danh sách chuyên khoa".
                    """);
        }
        List<DoctorResponse> doctors = activeDoctors(specialties, selected);
        String title = selected == null
                ? "Bác sĩ đang hoạt động tại MediCare"
                : "Bác sĩ chuyên khoa " + selected.name();
        if (doctors.isEmpty()) {
            return reply("Hiện không tìm thấy bác sĩ đang hoạt động phù hợp.");
        }
        StringBuilder result = new StringBuilder()
                .append("**").append(title).append("**\n\n")
                .append("Tổng cộng: **")
                .append(doctors.size())
                .append(" bác sĩ**.\n\n");
        if (has(question, "bao nhieu bac si", "so luong bac si")) {
            return reply(result.toString());
        }
        doctors.stream().limit(MAX_RESULTS).forEach(doctor ->
                result.append("- ")
                        .append(doctor.fullName())
                        .append(" — ")
                        .append(doctor.specialtyName())
                        .append("\n")
        );
        appendLimit(result, doctors.size());
        result.append("\nBạn có thể chọn bác sĩ tại trang Đặt lịch khám.");
        return reply(result.toString());
    }
    private AiChatResponse availableSlots(String question) {
        try {
            LocalDate date = AiDateResolver.resolve(
                    question, LocalDate.now()
            );
            if (date == null) {
                return clarification(
                        "Bạn muốn xem lịch trống vào ngày nào?"
                );
            }
            return availableSlots(question, date);
        } catch (java.time.DateTimeException ex) {
            return clarification("Ngày khám không hợp lệ.");
        }
    }
    private AiChatResponse availableSlots(
            String question, LocalDate date
    ) {
        LocalDateTime now = LocalDateTime.now();
        if (date.isBefore(now.toLocalDate())) {
            return clarification(
                    "Không thể tra cứu lịch đặt khám trong quá khứ."
            );
        }        if (date.isAfter(now.toLocalDate()
                .plusDays(bookingProperties.getMaxAdvanceDays()))) {
            return reply("Ngày được chọn nằm ngoài thời hạn đặt lịch.");
        }
        LocalDateTime earliest =
                now.plusHours(bookingProperties.getMinAdvanceHours());
        List<SpecialtyResponse> specialties = specialtyService.listAll();
        SpecialtyResponse selected = findSpecialty(question, specialties);
        if (selected == null
                && AiSpecialtyResolver.hasExplicitSpecialty(question)) {
            return clarification("""
                    Không xác định được chuyên khoa phù hợp.
                    Bạn vui lòng nhập tên một chuyên khoa cụ thể
                    hoặc hỏi "Danh sách chuyên khoa".
                    """);
        }
        List<DoctorResponse> doctors = activeDoctors(specialties, selected);
        StringBuilder result = new StringBuilder()
                .append("**Khung giờ còn trống ngày ")
                .append(date.format(DATE))
                .append("**\n\n");
        if (selected != null) {
            result.append("Chuyên khoa: ")
                    .append(selected.name())
                    .append("\n\n");
        }
        int total = 0;
        for (DoctorResponse doctor : doctors) {
            var slots = slotRepository
                    .findByDoctorIdAndSlotDateAndStatusOrderByStartTimeAsc(
                            doctor.id(), date, SlotStatus.AVAILABLE
                    )
                    .stream()
                    .filter(slot -> !LocalDateTime.of(
                            slot.getSlotDate(),
                            slot.getStartTime()
                    ).isBefore(earliest))
                    .toList();
            for (var slot : slots) {
                if (total < MAX_RESULTS) {
                    result.append("- ")
                            .append(doctor.fullName())
                            .append(" (")
                            .append(doctor.specialtyName())
                            .append("): ")
                            .append(slot.getStartTime().format(TIME))
                            .append(" - ")
                            .append(slot.getEndTime().format(TIME))
                            .append("\n");
                }
                total++;
            }
        }
        if (total == 0) {
            return reply("Không tìm thấy khung giờ đáp ứng điều kiện đặt lịch ngày "
                    + date.format(DATE) + ".");
        }
        result.append("\nTổng cộng: **")
                .append(total)
                .append(" khung giờ còn trống**.\n");
        appendLimit(result, total);
        result.append("""
                Khung giờ có thể thay đổi khi người khác đặt lịch.
                Vui lòng xác nhận lại tại trang Đặt lịch khám.
                """);
        return reply(result.toString());
    }
    private AiChatResponse myAppointments(String question) {
        var user = currentUserService.getCurrentUser();
        if (user.getRole() != Role.PATIENT) {
            throw new BusinessException(
                    HttpStatus.FORBIDDEN,
                    "Chỉ bệnh nhân được xem lịch hẹn cá nhân."
            );
        }
        var patient = patientRepository.findByUserId(user.getId());
        if (patient.isEmpty()) {
            return reply("Bạn chưa có hồ sơ bệnh nhân hoặc lịch hẹn.");
        }
        Long patientId = patient.get().getId();
        int pending = appointmentRepository.countByPatientIdAndStatusIn(
                patientId, List.of(AppointmentStatus.PENDING)
        );
        int confirmed = appointmentRepository.countByPatientIdAndStatusIn(
                patientId, List.of(AppointmentStatus.CONFIRMED)
        );
        int arrived = appointmentRepository.countByPatientIdAndStatusIn(
                patientId, List.of(AppointmentStatus.ARRIVED)
        );
        var page = appointmentRepository.findByPatientIdOrderByBookedAtDesc(
                patientId,
                PageRequest.of(0, MAX_RESULTS)
        );
        if (page.isEmpty()) {
            return reply("Bạn chưa có lịch hẹn nào tại MediCare.");
        }
        StringBuilder result = new StringBuilder()
                .append("**Thông tin lịch hẹn của bạn**\n\n")
                .append("- Tổng số lịch hẹn: ").append(page.getTotalElements()).append("\n")
                .append("- Chờ xác nhận: ").append(pending).append("\n")
                .append("- Đã xác nhận: ").append(confirmed).append("\n")
                .append("- Đã check-in: ").append(arrived).append("\n\n");
        if (has(question, "bao nhieu", "so luong")) {
            return reply(result.toString());
        }
        result.append("**Các lịch được đặt gần đây:**\n\n");
        page.getContent().stream()
                .map(AppointmentResponse::from)
                .forEach(item -> result
                        .append("- Lịch #").append(item.id())
                        .append(": ").append(item.doctorName())
                        .append(" — ").append(item.specialtyName())
                        .append(" — ").append(item.slotDate().format(DATE))
                        .append(" lúc ").append(item.startTime().format(TIME))
                        .append(" — **").append(statusLabel(item.status()))
                        .append("**\n")
                );
        appendLimit(result, page.getTotalElements());
        result.append("\nBạn có thể xem chi tiết tại mục Lịch sử khám.");
        return reply(result.toString());
    }
    private List<DoctorResponse> activeDoctors(
            List<SpecialtyResponse> specialties,
            SpecialtyResponse selected
    ) {
        var activeIds = specialties.stream()
                .map(SpecialtyResponse::id)
                .toList();
        return doctorService.search(
                        selected == null ? null : selected.id(),
                        null
                )
                .stream()
                .filter(DoctorResponse::active)
                .filter(doctor -> activeIds.contains(doctor.specialtyId()))
                .toList();
    }
    private SpecialtyResponse findSpecialty(
            String question,
            List<SpecialtyResponse> specialties
    ) {
        return AiSpecialtyResolver.resolve(
                question, specialties
        );
    }
    private String statusLabel(String status) {
        return switch (status) {
            case "PENDING" -> "Chờ xác nhận";
            case "CONFIRMED" -> "Đã xác nhận";
            case "ARRIVED" -> "Đã check-in";
            case "COMPLETED" -> "Đã hoàn thành";
            case "REJECTED" -> "Đã từ chối";
            case "CANCELLED" -> "Đã hủy";
            case "NO_SHOW" -> "Không đến khám";
            case "EXPIRED" -> "Đã hết hạn";
            default -> status;
        };
    }
    private void appendLimit(StringBuilder result, long total) {
        if (total > MAX_RESULTS) {
            result.append("\nĐang hiển thị tối đa ")
                    .append(MAX_RESULTS)
                    .append(" kết quả.\n");
        }
    }
    private boolean has(String question, String... phrases) {
        String padded = " " + question + " ";
        for (String phrase : phrases) {
            if (padded.contains(" " + phrase + " ")) {
                return true;
            }
        }
        return false;
    }
    private String normalize(String value) {
        return Normalizer.normalize(
                        value.toLowerCase(Locale.ROOT),
                        Normalizer.Form.NFD
                )
                .replaceAll("\\p{M}+", "")
                .replace('\u0111', 'd')
                .replaceAll("[^a-z0-9\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }
    private AiChatResponse reply(String answer) {
        return new AiChatResponse(
                answer.strip(),
                List.of(),
                false,
                "LIVE_DATA"
        );
    }
    private AiChatResponse clarification(String answer) {
        return new AiChatResponse(
                answer.strip(),
                List.of(),
                false,
                "CLARIFICATION"
        );
    }
}