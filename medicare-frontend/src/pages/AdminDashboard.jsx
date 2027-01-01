import { useState, useEffect, useCallback } from 'react';
import axiosClient from '../api/axiosClient';

import AdminDepositLookup from '../components/AdminDepositLookup';
import { ClinicDialog, ClinicEmptyState, ClinicNotice, ConfirmDialog, PageSkeleton, StatusBadge } from '../components/ClinicUI';
import { toast } from '../utils/toast';

const PAGE_SIZE = 12;
const normalized = value => String(value ?? '').toLocaleLowerCase('vi').trim();

export default function AdminDashboard() {
    const [activeTab, setActiveTab] = useState('doctors'); // 'doctors' hoặc 'appointments'
    const [selectedDeposit, setSelectedDeposit] = useState(null);

    // State chung
    const [doctors, setDoctors] = useState([]);
    const [specialties, setSpecialties] = useState([]);
    const [appointments, setAppointments] = useState([]);
    const [stats, setStats] = useState({ totalDoctors: null, totalAppointments: null, totalSpecialties: null });
    const [doctorPage, setDoctorPage] = useState(0);
    const [appointmentPage, setAppointmentPage] = useState(0);
    const [appointmentPages, setAppointmentPages] = useState(0);
    const [search, setSearch] = useState('');
    const [status, setStatus] = useState('');
    const [loading, setLoading] = useState(true);
    const [error, setError] = useState('');

    // State cho Modal thêm bác sĩ
    const [isModalOpen, setIsModalOpen] = useState(false);
    const [formData, setFormData] = useState({
        email: '', password: '', fullName: '', phone: '', specialtyId: '', degree: '', description: ''
    });
    const [isSubmitting, setIsSubmitting] = useState(false);
    const [formError, setFormError] = useState('');
    const [pendingDoctor, setPendingDoctor] = useState(null);
    const [togglingDoctor, setTogglingDoctor] = useState(false);

    const fetchData = useCallback(async () => {
        // Gọi 3 API độc lập, cái nào lỗi thì bỏ qua cái đó
        const results = await Promise.allSettled([
            axiosClient.get('/admin/doctors', { timeout: 12000 }),
            axiosClient.get('/specialties', { timeout: 12000 }),
            axiosClient.get('/admin/appointments', { params: { page: appointmentPage, size: PAGE_SIZE }, timeout: 12000 })
        ]);

        setError(results.some((result) => result.status === 'rejected')
            ? 'Không thể tải một phần dữ liệu quản trị. Vui lòng thử lại.'
            : '');

        if (results[0].status === 'fulfilled') {
            setDoctors(results[0].value.data || []);
        }
        if (results[1].status === 'fulfilled') {
            setSpecialties(results[1].value.data || []);
        }
        if (results[2].status === 'fulfilled') {
            setAppointments(results[2].value.data?.content || []);
            setAppointmentPages(results[2].value.data?.totalPages ?? (results[2].value.data?.content?.length ? 1 : 0));
        } else {
            setAppointments([]);
            setAppointmentPages(0);
        }

        // Cập nhật thống kê
        setStats({
            totalDoctors: results[0].status === 'fulfilled' ? results[0].value.data?.length ?? null : null,
            totalAppointments: results[2].status === 'fulfilled' ? results[2].value.data?.totalElements ?? null : null,
            totalSpecialties: results[1].status === 'fulfilled' ? results[1].value.data?.length ?? null : null
        });

        setLoading(false);
    }, [appointmentPage]);

    useEffect(() => {
        Promise.resolve().then(fetchData);
    }, [fetchData]);

    const handleToggleDoctor = async (id) => {
        if (togglingDoctor) return;
        setPendingDoctor(null);
        setTogglingDoctor(true);
        try {
            await axiosClient.patch(`/admin/doctors/${id}/toggle`);
            toast.success('Đã cập nhật trạng thái bác sĩ.');
            await fetchData();
        } catch (err) {
            toast.error(err.response?.data?.message || 'Có lỗi xảy ra khi thay đổi trạng thái!');
        } finally {
            setTogglingDoctor(false);
        }
    };

    const handleAddDoctor = async (e) => {
        e.preventDefault();
        if (isSubmitting) return;
        if (!formData.fullName.trim()) { setFormError('Vui lòng nhập họ và tên.'); return; }
        setIsSubmitting(true);
        setFormError('');
        try {
            await axiosClient.post('/admin/doctors', {
                ...formData,
                specialtyId: Number(formData.specialtyId)
            });
            toast.success('Thêm bác sĩ thành công!');
            setIsModalOpen(false);
            setFormData({ email: '', password: '', fullName: '', phone: '', specialtyId: '', degree: '', description: '' });
            fetchData();
        } catch (err) {
            setFormError(err.response?.data?.message || 'Lỗi khi thêm bác sĩ!');
        } finally {
            setIsSubmitting(false);
        }
    };

    const query = normalized(search);
    const doctorResults = doctors.filter(doctor =>
        (!status || (doctor.active ? 'ACTIVE' : 'INACTIVE') === status) &&
        [doctor.fullName, doctor.email, doctor.phone, doctor.specialtyName].some(field => normalized(field).includes(query)));
    const appointmentResults = appointments.filter(appointment =>
        (!status || appointment.status === status) &&
        [appointment.patientName, appointment.doctorName, appointment.patientPhone, appointment.id, appointment.depositId]
            .some(field => normalized(field).includes(query)));
    const doctorPages = Math.ceil(doctorResults.length / PAGE_SIZE);
    const currentDoctorPage = Math.min(doctorPage, Math.max(0, doctorPages - 1));
    const changeTab = tab => { setActiveTab(tab); setSearch(''); setStatus(''); setDoctorPage(0); };
    const changeAppointmentPage = page => { setLoading(true); setAppointmentPage(page); };
    const page = activeTab === 'doctors' ? currentDoctorPage : appointmentPage;
    const pageCount = activeTab === 'doctors' ? doctorPages : appointmentPages;
    const changePage = activeTab === 'doctors' ? setDoctorPage : changeAppointmentPage;

    return (
        <div className="mc-premium-page mc-operations-page py-6 px-4 md:p-8">
            <div className="max-w-7xl mx-auto">

                {/* HEADER */}
                <div className="mc-premium-heading flex flex-col md:flex-row justify-between items-start md:items-end gap-4">
                    <div>
                        <h1 className="text-3xl font-extrabold text-gray-800">Bảng điều khiển Quản trị</h1>
                        <p className="text-gray-500 mt-2 text-lg">Quản lý toàn bộ hoạt động của phòng khám MediCare.</p>
                    </div>
                    <button
                        onClick={() => { setFormError(''); setIsModalOpen(true); }}
                        className="mc-button"
                    >
                        <svg className="w-5 h-5 mr-2" fill="none" stroke="currentColor" viewBox="0 0 24 24"><path strokeLinecap="round" strokeLinejoin="round" strokeWidth="2" d="M12 6v6m0 0v6m0-6h6m-6 0H6"></path></svg>
                        Thêm Bác sĩ mới
                    </button>
                </div>

                {error && <ClinicNotice tone="error">{error} <button type="button" className="underline font-semibold" onClick={fetchData}>Thử lại</button></ClinicNotice>}

                {/* STATS GRID */}
                <dl className="mc-admin-metrics">
                    <div><dt>Tổng số bác sĩ</dt><dd>{stats.totalDoctors ?? '—'}</dd></div>
                    <div><dt>Tổng lịch hẹn</dt><dd>{stats.totalAppointments ?? '—'}</dd></div>
                    <div><dt>Chuyên khoa</dt><dd>{stats.totalSpecialties ?? '—'}</dd></div>
                </dl>

                {/* TABS CHUYỂN ĐỔI */}
                <div className="mc-tabs" role="group" aria-label="Khu vực quản trị">
                    <button
                        onClick={() => changeTab('doctors')}
                        aria-pressed={activeTab === 'doctors'}
                    >
                        Quản lý Bác sĩ
                    </button>
                    <button
                        onClick={() => changeTab('appointments')}
                        aria-pressed={activeTab === 'appointments'}
                    >
                        Quản lý Lịch khám
                    </button>
                </div>

                <div className="mc-table-controls">
                    <label>{activeTab === 'doctors' ? 'Tìm bác sĩ' : 'Tìm lịch khám trên trang này'}
                        <input type="search" value={search} onChange={event => { setSearch(event.target.value); setDoctorPage(0); }}
                            placeholder={activeTab === 'doctors' ? 'Tên, email hoặc chuyên khoa' : 'Tên hoặc mã lịch / khoản cọc'} />
                    </label>
                    {(search || status) && <button type="button" className="mc-button mc-button--secondary" onClick={() => { setSearch(''); setStatus(''); setDoctorPage(0); }}>Xóa bộ lọc</button>}
                    <label>Trạng thái
                        <select value={status} onChange={event => { setStatus(event.target.value); setDoctorPage(0); }}>
                            <option value="">Tất cả trạng thái</option>
                            {activeTab === 'doctors' ? <><option value="ACTIVE">Hoạt động</option><option value="INACTIVE">Đã khóa</option></>
                                : <><option value="PENDING_PAYMENT">Chờ thanh toán</option><option value="PENDING">Chờ duyệt</option><option value="CONFIRMED">Đã duyệt</option><option value="ARRIVED">Đã đến</option><option value="COMPLETED">Hoàn thành</option><option value="CANCELLED">Đã hủy</option><option value="REJECTED">Bị từ chối</option><option value="EXPIRED">Hết hạn</option><option value="NO_SHOW">Vắng mặt</option></>}
                        </select>
                    </label>
                </div>
                {loading && <PageSkeleton compact label="Đang tải dữ liệu quản trị…" />}

                {/* HIỂN THỊ TAB BÁC SĨ */}
                {activeTab === 'doctors' && !loading && (
                    <div className="bg-white rounded-3xl shadow-sm border border-gray-100 overflow-hidden">
                        <div className="overflow-x-auto" tabIndex={0} role="region" aria-label="Danh sách bác sĩ">
                            <table className="mc-ops-table w-full text-left border-collapse">
                                <thead>
                                <tr className="bg-gray-50 text-gray-500 text-sm tracking-wider uppercase border-b border-gray-100">
                                    <th className="p-5 font-bold">Bác sĩ</th>
                                    <th className="p-5 font-bold">Liên hệ</th>
                                    <th className="p-5 font-bold">Chuyên khoa</th>
                                    <th className="p-5 font-bold">Trạng thái</th>
                                    <th className="p-5 font-bold text-right">Thao tác</th>
                                </tr>
                                </thead>
                                <tbody className="divide-y divide-gray-100">
                                {doctorResults.length === 0 && <tr><td colSpan="5"><ClinicEmptyState title="Không tìm thấy bác sĩ phù hợp." /></td></tr>}
                                {doctorResults.slice(currentDoctorPage * PAGE_SIZE, (currentDoctorPage + 1) * PAGE_SIZE).map((doc) => {
                                    const safeName = doc.fullName || 'Bác sĩ ẩn danh';
                                    return (
                                        <tr key={doc.id} className="hover:bg-gray-50 transition-colors">
                                            <td className="p-5">
                                                <div className="flex items-center space-x-3">
                                                    <div className={`w-10 h-10 rounded-full flex items-center justify-center font-bold text-lg text-white ${doc.active ? 'bg-gradient-to-br from-blue-500 to-cyan-400' : 'bg-gray-400'}`}>
                                                        {safeName.charAt(0).toUpperCase()}
                                                    </div>
                                                    <div>
                                                        <div className="font-bold text-gray-800">{safeName}</div>
                                                        <div className="text-xs text-gray-500">{doc.degree || 'Bác sĩ'}</div>
                                                    </div>
                                                </div>
                                            </td>
                                            <td className="p-5">
                                                <div className="text-gray-700 text-sm">{doc.email || 'N/A'}</div>
                                                <div className="text-gray-500 text-xs mt-1">{doc.phone || 'Chưa có SĐT'}</div>
                                            </td>
                                            <td className="p-5">
                        <span className="bg-blue-50 text-blue-700 font-semibold px-3 py-1 rounded-lg text-sm">
                          {doc.specialtyName || 'Chưa xếp khoa'}
                        </span>
                                            </td>
                                            <td className="p-5">
                                                <StatusBadge status={doc.active ? 'ACTIVE' : 'INACTIVE'} />
                                            </td>
                                            <td className="p-5 text-right">
                                                <button
                                                    disabled={togglingDoctor}
                                                    onClick={() => setPendingDoctor(doc)}
                                                    className={`px-4 py-2 rounded-xl text-sm font-bold transition-all shadow-sm flex items-center justify-end ml-auto ${
                                                        doc.active ? 'bg-red-50 text-red-600 hover:bg-red-100 border border-red-100' : 'bg-green-50 text-green-600 hover:bg-green-100 border border-green-100'
                                                    }`}
                                                >
                                                    {doc.active ? 'Khóa' : 'Mở khóa'}
                                                </button>
                                            </td>
                                        </tr>
                                    )})}
                                </tbody>
                            </table>
                        </div>
                    </div>
                )}

                {/* HIỂN THỊ TAB LỊCH KHÁM */}
                {activeTab === 'appointments' && <AdminDepositLookup key={selectedDeposit?.selection ?? 0} selectedDeposit={selectedDeposit} />}
                {activeTab === 'appointments' && !loading && (
                    <div className="bg-white rounded-3xl shadow-sm border border-gray-100 overflow-hidden">
                        <div className="overflow-x-auto" tabIndex={0} role="region" aria-label="Danh sách lịch khám">
                            <table className="mc-ops-table w-full text-left border-collapse">
                                <thead>
                                <tr className="bg-gray-50 text-gray-500 text-sm tracking-wider uppercase border-b border-gray-100">
                                    <th className="p-5 font-bold">Bệnh nhân</th>
                                    <th className="p-5 font-bold">Bác sĩ / Khoa</th>
                                    <th className="p-5 font-bold">Thời gian</th>
                                    <th className="p-5 font-bold">Trạng thái</th>
                                </tr>
                                </thead>
                                <tbody className="divide-y divide-gray-100">
                                {appointmentResults.length === 0 ? (
                                    <tr><td colSpan="4"><ClinicEmptyState title="Không tìm thấy lịch hẹn phù hợp trên trang này." /></td></tr>
                                ) : appointmentResults.map((appt) => (
                                    <tr key={appt.id} className="hover:bg-gray-50 transition-colors">
                                        <td className="p-5">
                                            <div className="font-bold text-gray-800">{appt.patientName}</div>
                                            <div className="text-sm text-gray-500">{appt.patientPhone}</div>
                                        </td>
                                        <td className="p-5">
                                            <div className="font-semibold text-gray-800">{appt.doctorName}</div>
                                            <div className="text-xs text-blue-600 font-medium">{appt.specialtyName}</div>
                                        </td>
                                        <td className="p-5">
                                            <div className="font-bold text-gray-800">{appt.startTime?.slice(0, 5) || '—'}</div>
                                            <div className="text-sm text-gray-500">{appt.slotDate?.split('-').reverse().join('/') || '—'}</div>
                                        </td>
                                        <td className="p-5">
                                            <StatusBadge status={appt.status} />
                                            {appt.depositId != null && <button className="block min-h-11 text-blue-700 underline"
                                                onClick={() => setSelectedDeposit(previous => ({ id: appt.depositId, selection: (previous?.selection ?? 0) + 1 }))}>Xem khoản cọc #{appt.depositId}</button>}
                                        </td>
                                    </tr>
                                ))}
                                </tbody>
                            </table>
                        </div>
                    </div>
                )}

                {pageCount > 1 && <nav aria-label="Phân trang quản trị" className="mt-4 flex flex-wrap justify-end items-center gap-3">
                    <button type="button" className="mc-button mc-button--secondary" disabled={page <= 0 || loading} onClick={() => changePage(page - 1)}>Trước</button>
                    <span className="text-sm">Trang {page + 1} / {pageCount}</span>
                    <button type="button" className="mc-button mc-button--secondary" disabled={page + 1 >= pageCount || loading} onClick={() => changePage(page + 1)}>Sau</button>
                </nav>}
            </div>

            {/* MODAL THÊM BÁC SĨ (Giữ nguyên) */}
            {isModalOpen && (
                <ClinicDialog title="Thêm Bác sĩ mới" onClose={() => setIsModalOpen(false)} busy={isSubmitting}>
                        {formError && <ClinicNotice tone="error">{formError}</ClinicNotice>}
                        <form onSubmit={handleAddDoctor} className="grid grid-cols-1 md:grid-cols-2 gap-4">
                            {[
                                ['fullName', 'Họ và tên', 'text', true, 'name'],
                                ['email', 'Email', 'email', true, 'email'],
                                ['password', 'Mật khẩu', 'password', true, 'new-password'],
                                ['phone', 'Số điện thoại', 'tel', false, 'tel'],
                            ].map(([key, label, type, required, autoComplete]) => (
                                <label className="mc-form-field" key={key}>{label}
                                    <input type={type} required={required} autoComplete={autoComplete}
                                        minLength={type === 'password' ? 8 : undefined} disabled={isSubmitting}
                                        value={formData[key]} onChange={event => setFormData({ ...formData, [key]: event.target.value })} />
                                </label>
                            ))}
                            <label className="mc-form-field">Chuyên khoa
                                <select required value={formData.specialtyId} disabled={isSubmitting}
                                    onChange={event => setFormData({ ...formData, specialtyId: event.target.value })}>
                                    <option value="">Chọn chuyên khoa</option>
                                    {specialties.map(specialty => <option key={specialty.id} value={specialty.id}>{specialty.name}</option>)}
                                </select>
                            </label>
                            <label className="mc-form-field">Học vị / Bằng cấp
                                <input value={formData.degree} disabled={isSubmitting} onChange={event => setFormData({ ...formData, degree: event.target.value })} />
                            </label>
                            <label className="mc-form-field md:col-span-2">Giới thiệu bản thân
                                <textarea rows={3} value={formData.description} disabled={isSubmitting}
                                    onChange={event => setFormData({ ...formData, description: event.target.value })} />
                            </label>
                            <div className="md:col-span-2 flex flex-wrap justify-end gap-3 pt-4 border-t border-gray-100">
                                <button type="button" disabled={isSubmitting} onClick={() => setIsModalOpen(false)} className="mc-button mc-button--secondary">Hủy bỏ</button>
                                <button type="submit" disabled={isSubmitting} className="mc-button">{isSubmitting ? 'Đang lưu…' : 'Lưu Bác sĩ'}</button>
                            </div>
                        </form>
                </ClinicDialog>
            )}
            {pendingDoctor && <ConfirmDialog title={pendingDoctor.active ? 'Khóa tài khoản bác sĩ' : 'Mở khóa tài khoản bác sĩ'}
                description={pendingDoctor.fullName || 'Xác nhận thay đổi trạng thái tài khoản này.'}
                confirmLabel={pendingDoctor.active ? 'Khóa tài khoản' : 'Mở khóa tài khoản'} danger={pendingDoctor.active}
                onClose={() => setPendingDoctor(null)} onConfirm={() => handleToggleDoctor(pendingDoctor.id)} />}
        </div>
    );
}
