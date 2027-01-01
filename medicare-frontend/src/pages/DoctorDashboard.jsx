import { useState, useEffect, useCallback } from 'react';
import axiosClient from '../api/axiosClient';
import { ClinicEmptyState, ClinicNotice, ConfirmDialog, PageSkeleton, StatusBadge } from '../components/ClinicUI';
import { toast } from '../utils/toast';

export default function DoctorDashboard() {
    const [appointments, setAppointments] = useState([]);
    const [date, setDate] = useState(new Date().toISOString().split('T')[0]);
    const [loading, setLoading] = useState(true);
    const [error, setError] = useState('');
    const [actionPending, setActionPending] = useState(false);
    const [confirmation, setConfirmation] = useState(null);

    const fetchAppointments = useCallback((signal) => {
        return axiosClient.get('/doctor/appointments', { params: { date }, signal })
            .then(res => {
                if (signal?.aborted) return;
                setAppointments((res.data || []).filter(appointment => appointment.status !== 'PENDING_PAYMENT'));
                setError('');
            })
            .catch(() => { if (!signal?.aborted) setError('Không thể tải lịch hẹn. Vui lòng thử lại.'); })
            .finally(() => { if (!signal?.aborted) setLoading(false); });
    }, [date]);

    useEffect(() => {
        const controller = new AbortController();
        fetchAppointments(controller.signal);
        return () => controller.abort();
    }, [fetchAppointments]);

    const handleAction = async (id, action, payload = {}) => {
        if (actionPending) return;
        setConfirmation(null);
        setActionPending(true);
        try {
            await axiosClient.patch(`/doctor/appointments/${id}/${action}`, payload);
            toast.success('Đã cập nhật lịch hẹn.');
            setLoading(true);
            setError('');
            await fetchAppointments();
        } catch (err) {
            toast.error(err.response?.data?.message || 'Không thể cập nhật lịch hẹn.');
        } finally {
            setActionPending(false);
        }
    };

    const formatTime = (timeStr) => timeStr ? timeStr.substring(0, 5) : '';

    // Hàm kiểm tra xem đã quá giờ khám 15 phút chưa (để bật nút Vắng mặt)
    const canMarkNoShow = (slotDate, startTime) => {
        const slotDateTime = new Date(`${slotDate}T${startTime}`);
        const now = new Date();
        const diffInMinutes = (now - slotDateTime) / (1000 * 60);
        return diffInMinutes >= 15; // Cấu hình 15 phút giống Backend
    };

    return (
        <div className="mc-premium-page mc-operations-page max-w-7xl mx-auto mt-8 p-4 mb-16">

            {/* HEADER */}
            <div className="mc-premium-heading flex flex-col md:flex-row justify-between items-start md:items-center gap-4">
                <div>
                    <h1 className="text-3xl font-extrabold text-gray-800">Quản lý Lịch hẹn</h1>
                    <p className="text-gray-500 mt-2">Xem và xử lý danh sách bệnh nhân đặt khám của bạn.</p>
                </div>

                <div className="flex flex-wrap items-center gap-3">
                    <label htmlFor="doctor-appointment-date" className="text-sm font-bold text-gray-600 pl-2">Ngày xem</label>
                    <input
                        id="doctor-appointment-date"
                        type="date"
                        value={date}
                        disabled={actionPending}
                        onChange={(e) => { if (e.target.value) { setLoading(true); setError(''); setDate(e.target.value); } }}
                        className="border-none bg-white rounded-xl px-4 py-2 outline-none focus:ring-2 focus:ring-blue-500 font-semibold text-gray-800 shadow-sm cursor-pointer"
                    />
                </div>
            </div>

            {error && <ClinicNotice tone="error">{error} <button type="button" className="underline" onClick={() => { setLoading(true); setError(''); fetchAppointments(); }}>Thử lại</button></ClinicNotice>}

            {/* TABLE DANH SÁCH */}
            {loading ? (
                <PageSkeleton label="Đang tải lịch hẹn…" />
            ) : error ? null : appointments.length === 0 ? (
                <ClinicEmptyState title="Không có lịch hẹn trong ngày này." />
            ) : (
                <div className="bg-white rounded-3xl shadow-lg border border-gray-100 overflow-hidden">
                    <div className="overflow-x-auto" role="region" tabIndex={0} aria-label="Lịch hẹn bác sĩ">
                        <table className="mc-ops-table w-full text-left border-collapse">
                            <thead>
                            <tr className="bg-gray-50 border-b border-gray-100 text-gray-500 text-sm tracking-wider uppercase">
                                <th className="p-5 font-bold mc-table-time">Giờ khám</th>
                                <th className="p-5 font-bold">Bệnh nhân</th>
                                <th className="p-5 font-bold">Lý do khám</th>
                                <th className="p-5 font-bold">Trạng thái</th>
                                <th className="p-5 font-bold text-right">Thao tác</th>
                            </tr>
                            </thead>
                            <tbody className="divide-y divide-gray-100">
                            {appointments.map((appt) => (
                                <tr key={appt.id} className="hover:bg-blue-50/50 transition-colors group">

                                    {/* Cột giờ */}
                                    <td className="p-5 mc-table-time">
                                        <div className="font-extrabold text-blue-600 text-lg">
                                            {formatTime(appt.startTime)}
                                        </div>
                                        <div className="text-xs text-gray-400 font-medium">
                                            đến {formatTime(appt.endTime)}
                                        </div>
                                    </td>

                                    {/* Cột bệnh nhân */}
                                    <td className="p-5">
                                        <div className="flex items-center space-x-3">
                                            <div className="w-10 h-10 shrink-0 rounded-full bg-blue-100 text-blue-700 flex items-center justify-center font-bold text-lg">
                                                {appt.patientName ? appt.patientName.charAt(0).toUpperCase() : 'B'}
                                            </div>
                                            <div>
                                                <div className="font-bold text-gray-800">{appt.patientName}</div>
                                                <div className="text-sm text-gray-500 flex items-center mt-0.5">
                                                    <svg className="w-3.5 h-3.5 mr-1" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth="2" d="M3 5a2 2 0 012-2h3.28a1 1 0 01.948.684l1.498 4.493a1 1 0 01-.502 1.21l-2.257 1.13a11.042 11.042 0 005.516 5.516l1.13-2.257a1 1 0 011.21-.502l4.493 1.498a1 1 0 01.684.949V19a2 2 0 01-2 2h-1C9.716 21 3 14.284 3 6V5z"></path></svg>
                                                    {appt.patientPhone || 'Không có SĐT'}
                                                </div>
                                            </div>
                                        </div>
                                    </td>

                                    {/* Cột lý do */}
                                    <td className="p-5">
                                        <p className="text-gray-700 max-w-xs truncate" title={appt.reason}>
                                            {appt.reason}
                                        </p>
                                    </td>

                                    {/* Cột trạng thái */}
                                    <td className="p-5">
                                        <StatusBadge status={appt.status} />
                                    </td>

                                    {/* Cột thao tác */}
                                    <td className="p-5 text-right">
                                        {appt.status === 'PENDING' && (
                                            <div className="flex flex-wrap justify-end gap-2">
                                                <button
                                                    disabled={actionPending}
                                                    onClick={() => handleAction(appt.id, 'confirm')}
                                                    className="bg-blue-600 text-white px-4 py-2 rounded-xl text-sm font-bold shadow-md shadow-blue-200 hover:bg-blue-700 hover:-translate-y-0.5 transition-all flex items-center"
                                                >
                                                    <svg className="w-4 h-4 mr-1.5" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth="2" d="M5 13l4 4L19 7"></path></svg>
                                                    Xác nhận
                                                </button>
                                                <button
                                                    disabled={actionPending}
                                                    onClick={() => setConfirmation({ id: appt.id, action: 'reject', patient: appt.patientName })}
                                                    className="bg-white text-red-500 border border-red-200 px-4 py-2 rounded-xl text-sm font-bold hover:bg-red-50 hover:border-red-300 transition-all flex items-center"
                                                >
                                                    Từ chối
                                                </button>
                                            </div>
                                        )}

                                        {appt.status === 'CONFIRMED' && (
                                            <div className="flex flex-wrap justify-end gap-2">
                                                <button
                                                    disabled={actionPending}
                                                    onClick={() => handleAction(appt.id, 'check-in')}
                                                    className="bg-green-500 text-white px-4 py-2.5 rounded-xl text-sm font-bold shadow-md shadow-green-200 hover:bg-green-600 hover:-translate-y-0.5 transition-all flex items-center ml-auto"
                                                >
                                                    <svg className="w-5 h-5 mr-1.5" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth="2" d="M11 16l-4-4m0 0l4-4m-4 4h14m-5 4v1a3 3 0 01-3 3H6a3 3 0 01-3-3V7a3 3 0 013-3h7a3 3 0 013 3v1"></path></svg>
                                                    Đã đến
                                                </button>

                                                {/* NÚT VẮNG MẶT (Chỉ sáng lên khi quá 15 phút) */}
                                                <button
                                                    onClick={() => setConfirmation({ id: appt.id, action: 'no-show', patient: appt.patientName })}
                                                    disabled={actionPending || !canMarkNoShow(appt.slotDate, appt.startTime)}
                                                    className={`px-4 py-2.5 rounded-xl text-sm font-bold border transition-all flex items-center ${
                                                        canMarkNoShow(appt.slotDate, appt.startTime)
                                                            ? 'bg-orange-50 text-orange-600 border-orange-200 hover:bg-orange-100 hover:shadow-md'
                                                            : 'bg-gray-100 text-gray-400 border-gray-200 cursor-not-allowed opacity-60'
                                                    }`}
                                                    title={!canMarkNoShow(appt.slotDate, appt.startTime) ? "Chỉ được đánh dấu vắng mặt sau giờ khám 15 phút" : "Đánh dấu bệnh nhân vắng mặt"}
                                                >
                                                    <svg className="w-4 h-4 mr-1.5" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth="2" d="M12 8v4m0 4h.01M21 12a9 9 0 11-18 0 9 9 0 0118 0z"></path></svg>
                                                    Vắng
                                                </button>
                                            </div>
                                        )}

                                        {appt.status === 'ARRIVED' && (
                                            <a href="/doctor/queue" className="inline-block bg-cyan-700 hover:bg-cyan-800 text-white px-4 py-2 rounded-xl font-bold text-sm">
                                                Mở hàng đợi khám
                                            </a>
                                        )}
                                        {['COMPLETED', 'CANCELLED', 'REJECTED', 'NO_SHOW'].includes(appt.status) && (
                                            <span className="text-gray-400 text-sm font-medium italic flex items-center justify-end">
                          <svg className="w-4 h-4 mr-1" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth="2" d="M5 13l4 4L19 7"></path></svg>
                          Đã kết thúc
                        </span>
                                        )}
                                    </td>

                                </tr>
                            ))}
                            </tbody>
                        </table>
                    </div>
                </div>
            )}
            {confirmation && <ConfirmDialog
                title={confirmation.action === 'reject' ? 'Từ chối lịch hẹn' : 'Đánh dấu vắng mặt'}
                description={`Lịch hẹn của ${confirmation.patient}.`}
                reasonLabel={confirmation.action === 'reject' ? 'Lý do từ chối' : undefined}
                danger onClose={() => setConfirmation(null)}
                onConfirm={reason => handleAction(confirmation.id, confirmation.action, reason ? { reason } : {})} />}
        </div>
    );
}
