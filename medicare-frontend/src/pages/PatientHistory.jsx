import { useState, useEffect, useRef } from 'react';
import { Link, useNavigate } from 'react-router-dom';
import axiosClient from '../api/axiosClient';
import DepositStatus from '../components/DepositStatus';
import { paymentPath } from '../utils/deposit';
import { CancellationDialog, ClinicDialog, ClinicEmptyState, ClinicNotice, PageSkeleton, StatusBadge } from '../components/ClinicUI';
import { toast } from '../utils/toast';

export default function PatientHistory() {
    const [appointments, setAppointments] = useState([]);
    const [loading, setLoading] = useState(true);
    const [error, setError] = useState('');
    const navigate = useNavigate();
    const [details, setDetails] = useState({});
    const [saving, setSaving] = useState(false);
    const [cancelId, setCancelId] = useState(null);
    const [actionError, setActionError] = useState('');
    const mutation = useRef(false);

    // State cho Modal đổi lịch
    const [isModalOpen, setIsModalOpen] = useState(false);
    const [currentAppt, setCurrentAppt] = useState(null);
    const [newDate, setNewDate] = useState('');
    const [newSlots, setNewSlots] = useState([]);
    const [selectedNewSlot, setSelectedNewSlot] = useState(null);
    const [modalLoading, setModalLoading] = useState(false);

    const fetchHistory = (signal) => {
        axiosClient.get('/appointments/me?page=0&size=50', { timeout: 12000, signal })
            .then(res => {
                if (signal?.aborted) return;
                setDetails({});
                setAppointments(res.data.content || []);
                setError('');
            })
            .catch(() => { if (!signal?.aborted) setError('Không thể tải lịch sử. Vui lòng thử lại sau.'); })
            .finally(() => { if (!signal?.aborted) setLoading(false); });
    };

    useEffect(() => {
        const controller = new AbortController();
        fetchHistory(controller.signal);
        return () => controller.abort();
    }, []);

    useEffect(() => {
        const controller = new AbortController();
        Promise.all(appointments.filter(appointment => appointment.deposit).map(async appointment => {
            try {
                const { data } = await axiosClient.get(`/appointments/${appointment.id}/deposit`, {
                    signal: controller.signal, timeout: 12000
                });
                return [appointment.id, data];
            } catch { return [appointment.id, null]; }
        })).then(entries => { if (!controller.signal.aborted) setDetails(Object.fromEntries(entries)); });
        return () => controller.abort();
    }, [appointments]);

    // Hàm kiểm tra xem có được phép Hủy/Đổi không (còn > 2 tiếng)
    const canModify = (appt) => {
        if (!['PENDING', 'CONFIRMED'].includes(appt.status)) return false;
        const slotDateTime = new Date(`${appt.slotDate}T${appt.startTime}`);
        const now = new Date();
        const diffInHours = (slotDateTime - now) / (1000 * 60 * 60);
        return diffInHours >= 2; // Trả về true nếu còn >= 2 tiếng
    };

    const handleCancel = async (reason) => {
        if (mutation.current || cancelId == null) return;
        mutation.current = true;
        setSaving(true);
        setActionError('');
        try {
            await axiosClient.patch(`/appointments/${cancelId}/cancel`, { reason }, { timeout: 12000 });
            setCancelId(null);
            toast.success('Đã hủy lịch thành công!');
            fetchHistory();
        } catch (err) {
            setActionError(err.response?.data?.message || 'Không thể hủy lịch này!');
        } finally {
            mutation.current = false;
            setSaving(false);
        }
    };

    // Mở Modal đổi lịch
    const openRescheduleModal = (appt) => {
        setActionError('');
        setCurrentAppt(appt);
        setNewDate(new Date().toISOString().split('T')[0]);
        setNewSlots([]);
        setSelectedNewSlot(null);
        setModalLoading(true);
        setIsModalOpen(true);
    };

    // Tải slot mới khi chọn ngày trong Modal
    useEffect(() => {
        if (isModalOpen && currentAppt && newDate) {
            axiosClient.get(`/doctors/${currentAppt.doctorId}/slots?date=${newDate}`)
                .then(res => setNewSlots(res.data))
                .catch(err => console.error(err))
                .finally(() => setModalLoading(false));
        }
    }, [isModalOpen, currentAppt, newDate]);

    // Xác nhận đổi lịch
    const handleReschedule = async () => {
        if (mutation.current) return;
        if (!selectedNewSlot) return;
        mutation.current = true;
        setSaving(true);
        setActionError('');
        try {
            await axiosClient.patch(`/appointments/${currentAppt.id}/reschedule`, {
                newSlotId: selectedNewSlot.id
            }, { timeout: 12000 });
            toast.success('Đổi lịch thành công! Vui lòng chờ bác sĩ xác nhận lại.');
            setIsModalOpen(false);
            fetchHistory();
        } catch (err) {
            setActionError(err.response?.data?.message || 'Lỗi khi đổi lịch!');
        } finally {
            mutation.current = false;
            setSaving(false);
        }
    };

    if (loading) return <PageSkeleton label="Đang tải lịch sử…" />;
    if (error) return <div className="mx-auto max-w-xl p-5"><ClinicNotice tone="error">{error} <button type="button" className="font-semibold underline" onClick={() => { setLoading(true); fetchHistory(); }}>Thử lại</button></ClinicNotice></div>;

    return (
        <div className="mc-premium-page mc-history-page max-w-5xl mx-auto mt-8 p-4 mb-16">

            {/* HEADER */}
            <div className="mc-premium-heading flex flex-wrap gap-4 justify-between items-center">
                <div>
                    <h1 className="text-3xl font-bold text-gray-800">Lịch sử khám bệnh</h1>
                    <p className="text-gray-500 mt-1">Quản lý các lịch hẹn và kết quả khám của bạn.</p>
                </div>
                <button onClick={() => navigate('/patient')} className="bg-blue-600 text-white px-6 py-3 rounded-xl font-bold shadow-lg shadow-blue-200 hover:bg-blue-700 transition-all transform hover:-translate-y-0.5">
                    + Đặt lịch mới
                </button>
            </div>

            {/* DANH SÁCH LỊCH HẸN */}
            {appointments.length === 0 ? (
                <ClinicEmptyState title="Bạn chưa có lịch hẹn nào." />
            ) : (
                <div className="space-y-5">
                    {appointments.map((appt) => {
                        const allowAction = canModify(appt);
                        const payment = details[appt.id];
                        const cancelAllowed = appt.deposit ? payment?.actions?.cancel : allowAction;
                        const rescheduleAllowed = appt.deposit ? payment?.actions?.reschedule : allowAction;

                        return (
                            <div key={appt.id} className="mc-history-card mc-panel flex flex-col md:flex-row flex-wrap gap-4 justify-between items-start">

                                <div className="mb-4 md:mb-0">
                                    <div className="flex items-center space-x-4 mb-2">
                                        <h3 className="text-xl font-bold text-gray-800">Bs. {appt.doctorName}</h3>
                                        <span className="text-sm font-semibold text-gray-500 bg-gray-100 px-3 py-1 rounded-full">{appt.specialtyName}</span>
                                        <StatusBadge status={appt.status} />
                                    </div>

                                    <div className="flex items-center text-gray-600 font-medium mt-3">
                                        <svg className="w-5 h-5 mr-2 text-blue-500" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth="2" d="M12 8v4l3 3m6-3a9 9 0 11-18 0 9 9 0 0118 0z"></path></svg>
                                        <span className="text-lg font-bold text-blue-600 mr-2">{appt.startTime.substring(0,5)} - {appt.endTime.substring(0,5)}</span>
                                        <span>Ngày {appt.slotDate.split('-').reverse().join('/')}</span>
                                    </div>

                                    <p className="text-gray-500 mt-2 text-sm"><span className="font-semibold text-gray-700">Lý do:</span> {appt.reason}</p>
                                    {appt.deposit && <div className="mc-history-deposit">
                                        <DepositStatus detail={payment || appt.deposit} />
                                        {appt.status === 'PENDING_PAYMENT' && appt.deposit.holdExpiresAt &&
                                            <p className="mt-1 text-sm">Hạn giữ chỗ {new Date(appt.deposit.holdExpiresAt).toLocaleString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh' })}</p>}
                                        <Link className="mt-2 inline-block font-semibold text-blue-700" to={paymentPath(appt.id)} state={{ appointment: appt }}>
                                            {appt.status === 'PENDING_PAYMENT' && payment?.actions?.cancel ? 'Tiếp tục thanh toán' : 'Chi tiết đặt cọc'}
                                        </Link>
                                    </div>}

                                    {appt.doctorNote && (
                                        <div className="mt-3 bg-green-50 border border-green-100 p-3 rounded-xl inline-block w-full">
                                            <p className="text-sm text-green-800"><strong className="font-bold">Kết quả khám:</strong> {appt.doctorNote}</p>
                                        </div>
                                    )}
                                </div>

                                {/* CÁC NÚT THAO TÁC */}
                                <div className="flex flex-col space-y-2 min-w-[150px]">
                                    {['PENDING', 'CONFIRMED'].includes(appt.status) && (
                                        <>
                                            <button
                                                onClick={() => openRescheduleModal(appt)}
                                                disabled={saving || !rescheduleAllowed}
                                                className={`px-4 py-2.5 rounded-xl font-bold transition-all flex items-center justify-center ${
                                                    rescheduleAllowed
                                                        ? 'bg-orange-50 text-orange-600 hover:bg-orange-100 border border-orange-200'
                                                        : 'bg-gray-100 text-gray-400 border border-gray-200 cursor-not-allowed'
                                                }`}
                                                title={!appt.deposit && !allowAction ? "Chỉ được đổi lịch trước 2 giờ" : ""}
                                            >
                                                <svg className="w-4 h-4 mr-2" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth="2" d="M8 7h12m0 0l-4-4m4 4l-4 4m0 6H4m0 0l4 4m-4-4l4-4"></path></svg>
                                                Đổi lịch
                                            </button>

                                            <button
                                                onClick={() => { setActionError(''); setCancelId(appt.id); }}
                                                disabled={saving || !cancelAllowed}
                                                className={`px-4 py-2.5 rounded-xl font-bold transition-all flex items-center justify-center ${
                                                    cancelAllowed
                                                        ? 'bg-red-50 text-red-600 hover:bg-red-100 border border-red-200'
                                                        : 'bg-gray-100 text-gray-400 border border-gray-200 cursor-not-allowed'
                                                }`}
                                                title={!appt.deposit && !allowAction ? "Chỉ được hủy lịch trước 2 giờ" : ""}
                                            >
                                                <svg className="w-4 h-4 mr-2" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth="2" d="M6 18L18 6M6 6l12 12"></path></svg>
                                                Hủy lịch
                                            </button>
                                        </>
                                    )}
                                </div>
                            </div>
                        );
                    })}
                </div>
            )}

            {cancelId != null && <CancellationDialog title="Hủy lịch khám"
                description={details[cancelId]?.depositStatus === 'PAID' ? 'Hủy hợp lệ sẽ tạo yêu cầu hoàn toàn bộ cọc.' : 'Sau khi hủy, khung giờ sẽ được giải phóng.'}
                busy={saving} error={actionError} onClose={() => setCancelId(null)} onConfirm={handleCancel} />}

            {isModalOpen && currentAppt && (
                <ClinicDialog title="Đổi lịch khám" onClose={() => { if (!saving) setIsModalOpen(false); }}>
                        <p>{currentAppt.doctorName} · {currentAppt.specialtyName}</p>
                        {actionError && <ClinicNotice tone="error">{actionError}</ClinicNotice>}
                        <div className="grid grid-cols-1 md:grid-cols-3 gap-5">

                            {/* Cột trái: Chọn ngày */}
                            <div className="md:col-span-1">
                                <label htmlFor="reschedule-date" className="block font-bold text-gray-800 mb-3">1. Chọn ngày mới</label>
                                <input
                                    id="reschedule-date"
                                    type="date"
                                    value={newDate}
                                    min={new Date().toISOString().split('T')[0]}
                                    onChange={(e) => {
                                    setModalLoading(true);
                                    setNewSlots([]);
                                    setSelectedNewSlot(null);
                                    setNewDate(e.target.value);
                                }}
                                    className="w-full px-3 py-2"
                                />
                                <div className="mt-3 p-3 rounded-xl bg-slate-50">
                                    <p className="text-sm text-slate-600">
                                        Chỉ có thể chọn các khung giờ còn trống.
                                    </p>
                                </div>
                            </div>

                            {/* Cột phải: Chọn giờ */}
                            <div className="md:col-span-2">
                                <p className="block font-bold text-gray-800 mb-3">2. Chọn giờ mới</p>
                                {modalLoading ? (
                                    <div className="flex items-center justify-center h-40 bg-gray-50 rounded-2xl border-2 border-dashed border-gray-300">
                                        <p className="text-blue-500 font-medium">Đang tìm lịch trống...</p>
                                    </div>
                                ) : newSlots.length === 0 ? (
                                    <div className="flex items-center justify-center h-40 bg-gray-50 rounded-2xl border-2 border-dashed border-gray-300">
                                        <p className="text-red-500 font-medium">Bác sĩ không có lịch làm việc trong ngày này.</p>
                                    </div>
                                ) : (
                                    <div className="grid grid-cols-3 sm:grid-cols-4 gap-3 max-h-60 overflow-y-auto pr-2">
                                        {newSlots.map(slot => {
                                            const isBooked = slot.status !== 'AVAILABLE';
                                            const isSelected = selectedNewSlot?.id === slot.id;

                                            return (
                                                <button
                                                    key={slot.id}
                                                    disabled={isBooked}
                                                    aria-pressed={isSelected}
                                                    onClick={() => setSelectedNewSlot(slot)}
                                                    className={`py-3 px-2 rounded-xl border-2 text-center font-bold text-lg transition-all relative ${
                                                        isBooked
                                                            ? 'bg-gray-100 text-gray-400 border-gray-200 cursor-not-allowed opacity-60'
                                                            : isSelected
                                                                ? 'bg-blue-600 text-white border-blue-600'
                                                                : 'bg-white text-gray-700 border-gray-300 hover:border-blue-400 hover:bg-blue-50'
                                                    }`}
                                                >
                                                    {slot.startTime.substring(0, 5)}

                                                    {/* Icon khóa cho các slot đã đặt */}
                                                    {isBooked && (
                                                        <div className="absolute top-1 right-1">
                                                            <svg className="w-4 h-4 text-gray-400" fill="currentColor" viewBox="0 0 20 20"><path fillRule="evenodd" d="M5 9V7a5 5 0 0110 0v2a2 2 0 012 2v5a2 2 0 01-2 2H5a2 2 0 01-2-2v-5a2 2 0 012-2zm8-2v2H7V7a3 3 0 016 0z" clipRule="evenodd" /></svg>
                                                        </div>
                                                    )}
                                                </button>
                                            );
                                        })}
                                    </div>
                                )}
                            </div>
                        </div>

                        {/* Footer Modal */}
                        <div className="pt-3 flex flex-wrap justify-end gap-3 border-t border-gray-200">
                            <button
                                onClick={() => setIsModalOpen(false)}
                                className="mc-button mc-button--secondary"
                                disabled={saving}
                            >
                                Hủy bỏ
                            </button>
                            <button
                                onClick={handleReschedule}
                            disabled={saving || !selectedNewSlot}
                                className="mc-button"
                            >
                                Xác nhận đổi
                                <svg className="w-5 h-5 ml-2" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth="2" d="M5 13l4 4L19 7"></path></svg>
                            </button>
                        </div>
                </ClinicDialog>
            )}

        </div>
    );
}
