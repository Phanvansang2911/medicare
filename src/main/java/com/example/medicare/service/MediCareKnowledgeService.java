package com.example.medicare.service;
import com.example.medicare.config.BookingProperties;
import com.example.medicare.dto.AiChatResponse;
import com.example.medicare.dto.AiIntent;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.util.List;
@Service
@RequiredArgsConstructor
public class MediCareKnowledgeService {
    private final BookingProperties props;
    public AiChatResponse answer(AiIntent intent) {
        return switch (intent) {
            case GREETING -> reply("""
                    Xin chào! Tôi là trợ lý AI MediCare.
                    Tôi có thể hỗ trợ bạn sử dụng hệ thống,
                    hướng dẫn đặt lịch khám và tra cứu kiến thức sức khỏe.
                    Bạn muốn tôi giúp gì hôm nay?
                    """, "GREETING");
            case THANKS -> reply("""
                    Rất vui được hỗ trợ bạn!
                    Nếu cần tìm hiểu thêm về MediCare hoặc kiến thức
                    sức khỏe, bạn cứ đặt câu hỏi nhé.
                    """, "GREETING");
            case ABOUT_ASSISTANT, SYSTEM_OVERVIEW -> reply("""
                    Tôi là trợ lý AI của hệ thống MediCare.
                    Tôi có thể hỗ trợ bạn:
                    - Tìm hiểu cách đặt, đổi và hủy lịch khám.
                    - Giải thích quy định đặt lịch.
                    - Hướng dẫn xem lịch sử và trạng thái lịch hẹn.
                    - Tra cứu kiến thức y khoa từ tài liệu tham khảo.
                    - Xem chuyên khoa và bác sĩ đang hoạt động.
                    - Tra cứu các khung giờ khám còn trống.
                    - Xem lịch hẹn của tài khoản đang đăng nhập.
                    - Tiếp tục tra cứu theo ngữ cảnh cuộc trò chuyện.
                    Tôi không tự đặt lịch thay bạn, không chẩn đoán
                    bệnh và không thay thế tư vấn của bác sĩ.
                    Bạn muốn tìm hiểu chức năng nào?
                    """, "SYSTEM_GUIDE");
            case BOOKING_GUIDE -> reply("""
                    **Hướng dẫn đặt lịch khám**
                    1. Đăng nhập tài khoản bệnh nhân.
                    2. Mở trang Đặt lịch khám.
                    3. Chọn chuyên khoa.
                    4. Chọn bác sĩ và ngày khám.
                    5. Chọn khung giờ còn trống.
                    6. Nhập lý do khám và xác nhận đặt lịch.
                    Lịch mới sẽ ở trạng thái PENDING
                    (Chờ bác sĩ xác nhận).
                    Bạn cần đặt trước ít nhất %d giờ.
                    Theo dõi lịch hẹn tại mục Lịch sử khám.
                    """.formatted(
                    props.getMinAdvanceHours()
            ), "SYSTEM_GUIDE");
            case BOOKING_RULES -> reply("""
                    **Quy định đặt lịch của MediCare**
                    - Đặt trước ít nhất %d giờ.
                    - Đặt trước tối đa %d ngày.
                    - Tối đa %d lịch đang hoạt động.
                    - Bác sĩ phải đang nhận lịch.
                    - Khung giờ phải còn trống.
                    - Không được đặt trùng giờ khám.
                    Các giới hạn này được lấy từ cấu hình
                    hiện tại của hệ thống MediCare.
                    """.formatted(
                    props.getMinAdvanceHours(),
                    props.getMaxAdvanceDays(),
                    props.getMaxActiveAppointments()
            ), "SYSTEM_GUIDE");
            case CANCEL_GUIDE -> reply("""
                    **Hướng dẫn hủy lịch khám**
                    Truy cập mục Lịch sử khám,
                    chọn lịch hẹn và thực hiện thao tác hủy.
                    - Lịch PENDING có thể hủy.
                    - Lịch CONFIRMED chỉ được hủy khi còn hơn
                      %d giờ trước giờ khám.
                    - Các trạng thái khác không được hủy
                      theo quy trình dành cho bệnh nhân.
                    Bạn chỉ được hủy lịch của chính mình.
                    """.formatted(
                    props.getCancelMinHours()
            ), "SYSTEM_GUIDE");
            case RESCHEDULE_GUIDE -> reply("""
                    **Hướng dẫn đổi lịch khám**
                    1. Mở mục Lịch sử khám.
                    2. Chọn lịch cần thay đổi.
                    3. Chọn khung giờ mới còn trống.
                    4. Xác nhận đổi lịch.
                    Điều kiện:
                    - Lịch đang PENDING hoặc CONFIRMED.
                    - Còn hơn %d giờ trước giờ khám hiện tại.
                    - Khung giờ mới khác khung giờ cũ.
                    - Khung giờ mới đáp ứng quy định đặt lịch.
                    - Không được trùng lịch khác.
                    Sau khi đổi, lịch trở về PENDING
                    và cần được bác sĩ xác nhận lại.
                    """.formatted(
                    props.getCancelMinHours()
            ), "SYSTEM_GUIDE");
            case APPOINTMENT_HISTORY -> reply("""
                    Bạn có thể xem lịch sử khám bằng cách:
                    1. Đăng nhập MediCare.
                    2. Truy cập mục Lịch sử khám.
                    3. Kiểm tra thông tin và trạng thái lịch hẹn.
                    Các thao tác đổi hoặc hủy phụ thuộc vào
                    trạng thái và thời hạn của từng lịch.
                    """, "SYSTEM_GUIDE");
            case APPOINTMENT_STATUS -> reply("""
                    **Các trạng thái lịch hẹn thường gặp**
                    - PENDING: Chờ bác sĩ xác nhận.
                    - CONFIRMED: Đã xác nhận lịch.
                    - ARRIVED: Bệnh nhân đã check-in.
                    - CANCELLED: Lịch đã bị hủy.
                    - REJECTED: Lịch bị từ chối.
                    - COMPLETED: Đã hoàn thành khám.
                    - EXPIRED: Lịch đã hết hạn xác nhận.
                    - NO_SHOW: Bệnh nhân không đến khám.
                    Kiểm tra trạng thái lịch cụ thể
                    tại mục Lịch sử khám.
                    """, "SYSTEM_GUIDE");
            case LIVE_DATA -> reply("""
                    Câu hỏi của bạn cần dữ liệu thực tế từ MediCare.
                    Hiện tôi chưa thể truy vấn trực tiếp dữ liệu này.
                    Bạn có thể kiểm tra chuyên khoa, bác sĩ và
                    khung giờ tại trang Đặt lịch khám,
                    hoặc xem lịch của mình tại mục Lịch sử khám.
                    Tôi sẽ không tự suy đoán dữ liệu lịch hẹn.
                    """, "CLARIFICATION");
            default -> reply("""
                    Bạn có thể nói rõ hơn câu hỏi không?
                    Tôi có thể hỗ trợ về đặt lịch,
                    hủy lịch, đổi lịch hoặc kiến thức sức khỏe.
                    """, "CLARIFICATION");
        };
    }
    private AiChatResponse reply(
            String answer,
            String type
    ) {
        return new AiChatResponse(
                answer.strip(),
                List.of(),
                false,
                type
        );
    }
}